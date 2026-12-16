using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.Net.NetworkInformation;
using System.Text.Json;
using Hearth.Agent.Core;
using LibreHardwareMonitor.Hardware;
using Windows.Media.Control;
using static Hearth.Agent.Native;

namespace Hearth.Agent;

/** The real Windows side of the agent. Every method is safe to call from any thread. */
internal sealed class WindowsBridge : IOsBridge, IDisposable
{
    private readonly Action<string> _log;
    private readonly AppCatalog _apps;
    private readonly Lock _hwLock = new();
    private Computer? _computer;
    private ulong _lastIdle, _lastTotal;
    private long _lastRx, _lastTx;
    private DateTime _lastNetAt = DateTime.UtcNow;
    private GlobalSystemMediaTransportControlsSessionManager? _media;

    public WindowsBridge(Action<string> log)
    {
        _log = log;
        _apps = new AppCatalog(log);
        try
        {
            _computer = new Computer { IsCpuEnabled = true, IsGpuEnabled = true, IsStorageEnabled = false, IsMemoryEnabled = false };
            _computer.Open();
        }
        catch (Exception e) { _log($"Sensors unavailable: {e.Message}"); _computer = null; }
        _ = Task.Run(async () =>
        {
            try { _media = await GlobalSystemMediaTransportControlsSessionManager.RequestAsync(); }
            catch (Exception e) { _log($"Media controls unavailable: {e.Message}"); }
        });
    }

    public string Hostname => Environment.MachineName;
    public string OsName => Environment.OSVersion.VersionString;

    // ---------- Stats ----------

    public StatsDto ReadStats()
    {
        float? cpuTemp = null, gpu = null, gpuTemp = null, cpuLoad = null;
        lock (_hwLock)
        {
            if (_computer != null)
            {
                try
                {
                    foreach (var hw in _computer.Hardware)
                    {
                        hw.Update();
                        foreach (var s in hw.Sensors)
                        {
                            if (s.Value is not { } v) continue;
                            if (hw.HardwareType == HardwareType.Cpu)
                            {
                                if (s.SensorType == SensorType.Load && s.Name == "CPU Total") cpuLoad = v;
                                if (s.SensorType == SensorType.Temperature && (s.Name.Contains("Package") || s.Name.Contains("Tctl") || s.Name.Contains("Core (Max)"))) cpuTemp ??= v;
                            }
                            else if (hw.HardwareType is HardwareType.GpuNvidia or HardwareType.GpuAmd or HardwareType.GpuIntel)
                            {
                                if (s.SensorType == SensorType.Load && s.Name == "GPU Core") gpu = Math.Max(gpu ?? 0, v);
                                if (s.SensorType == SensorType.Temperature && s.Name == "GPU Core") gpuTemp = Math.Max(gpuTemp ?? 0, v);
                            }
                        }
                    }
                }
                catch (Exception e) { _log($"Sensors: {e.Message}"); }
            }
            cpuLoad ??= CpuFromSystemTimes();
        }
        var mem = new MEMORYSTATUSEX { dwLength = (uint)System.Runtime.InteropServices.Marshal.SizeOf<MEMORYSTATUSEX>() };
        GlobalMemoryStatusEx(ref mem);
        const float gb = 1024f * 1024f * 1024f;
        float? disk = null;
        try
        {
            var d = new DriveInfo(Path.GetPathRoot(Environment.SystemDirectory)!);
            disk = 100f * (d.TotalSize - d.AvailableFreeSpace) / d.TotalSize;
        }
        catch { }
        var (down, up) = NetRates();
        return new StatsDto(cpuLoad ?? 0, cpuTemp, gpu, gpuTemp, (mem.ullTotalPhys - mem.ullAvailPhys) / gb, mem.ullTotalPhys / gb, disk, down, up, Environment.TickCount64 / 1000, Disks());
    }

    public IReadOnlyList<DriveDto> ReadDrives()
    {
        const double gb = 1024d * 1024 * 1024;
        var list = new List<DriveDto>();
        foreach (var d in DriveInfo.GetDrives())
        {
            try { if (d.DriveType == DriveType.Fixed && d.IsReady) list.Add(new DriveDto(d.Name[..1].ToUpperInvariant(), d.TotalSize / gb, d.AvailableFreeSpace / gb, KindOf(d.Name[..1]))); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
        }
        return list;
    }

    private readonly Lock _diskLock = new();
    private IReadOnlyList<DiskDto> _disks = [];
    private long _disksAt = long.MinValue;

    /** Stats are read every few seconds, and how full a disk is changes slowly. */
    private IReadOnlyList<DiskDto> Disks()
    {
        lock (_diskLock)
        {
            if (_disksAt != long.MinValue && Environment.TickCount64 - _disksAt < 30_000) return _disks;
            try { _disks = DriveDto.Sum(ReadDrives()); }
            catch (Exception e) { _log($"Disks: {e.Message}"); }
            _disksAt = Environment.TickCount64;
            return _disks;
        }
    }

    /** Asks the disk behind a drive letter. Opening it without any access rights needs no administrator. */
    private static string? KindOf(string letter)
    {
        using var disk = CreateFile($@"\\.\{letter}:", 0, 3 /* share read and write */, 0, 3 /* OPEN_EXISTING */, 0, 0);
        if (disk.IsInvalid) return null;
        var answer = new byte[1024];
        bool Ask(int property) => DeviceIoControl(disk, 0x2D1400 /* IOCTL_STORAGE_QUERY_PROPERTY */, [property, 0, 0], 12, answer, answer.Length, out _, 0);
        if (!Ask(0 /* StorageDeviceProperty */)) return "virtual";
        var bus = BitConverter.ToInt32(answer, 28);
        if (bus is 14 or 15) return "virtual"; // BusTypeVirtual, BusTypeFileBackedVirtual
        if (bus == 17) return "ssd"; // BusTypeNvme
        // Only a disk that turns loses time moving its head.
        return Ask(7 /* StorageDeviceSeekPenaltyProperty */) ? answer[8] != 0 ? "hdd" : "ssd" : null;
    }

    private float CpuFromSystemTimes()
    {
        GetSystemTimes(out var idle, out var kernel, out var user);
        var total = kernel.Value + user.Value;
        var dIdle = idle.Value - _lastIdle;
        var dTotal = total - _lastTotal;
        _lastIdle = idle.Value; _lastTotal = total;
        return dTotal == 0 ? 0 : 100f * (1 - (float)dIdle / dTotal);
    }

    private (float down, float up) NetRates()
    {
        long rx = 0, tx = 0;
        foreach (var n in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (n.OperationalStatus != OperationalStatus.Up || n.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
            try { var s = n.GetIPStatistics(); rx += s.BytesReceived; tx += s.BytesSent; } catch { }
        }
        var now = DateTime.UtcNow;
        var sec = Math.Max(0.5, (now - _lastNetAt).TotalSeconds);
        var result = _lastRx == 0 ? (0f, 0f) : ((float)((rx - _lastRx) * 8 / 1000.0 / sec), (float)((tx - _lastTx) * 8 / 1000.0 / sec));
        _lastRx = rx; _lastTx = tx; _lastNetAt = now;
        return (Math.Max(0, result.Item1), Math.Max(0, result.Item2));
    }

    // ---------- Audio and media ----------

    public AudioDto ReadAudio()
    {
        try
        {
            return Sta(() =>
            {
                var (v, m) = CoreAudio.Read();
                var (id, name) = CoreAudio.Current();
                return new AudioDto(v, m, name, id, [.. CoreAudio.Devices().Select(d => new AudioDeviceDto(d.Id, d.Name))]);
            });
        }
        catch (Exception e) { _log($"Audio: {e.Message}"); return new AudioDto(0, false, null); }
    }

    public void SetAudio(int? volume, bool? muted) => Sta(() => { CoreAudio.Set(volume, muted); return 0; });

    public bool UseAudioDevice(string id) => Sta(() =>
    {
        // Only one that is there now: Windows takes any text and would then have no sound.
        if (CoreAudio.Devices().All(d => d.Id != id)) return false;
        CoreAudio.Use(id);
        return true;
    });

    /** Core Audio COM objects are happiest on an STA thread. */
    private static T Sta<T>(Func<T> f)
    {
        T result = default!;
        Exception? error = null;
        var t = new Thread(() => { try { result = f(); } catch (Exception e) { error = e; } });
        t.SetApartmentState(ApartmentState.STA);
        t.Start();
        t.Join();
        if (error != null) throw error;
        return result;
    }

    public MediaDto? ReadMedia()
    {
        try
        {
            var s = _media?.GetCurrentSession();
            if (s == null) return null;
            var props = s.TryGetMediaPropertiesAsync().AsTask().GetAwaiter().GetResult();
            if (props == null || string.IsNullOrWhiteSpace(props.Title)) return null;
            var playback = s.GetPlaybackInfo();
            var tl = s.GetTimelineProperties();
            var app = s.SourceAppUserModelId;
            app = app.Contains('!') ? app[..app.IndexOf('!')] : app;
            app = Path.GetFileNameWithoutExtension(app.Split('_')[0]);
            int? dur = tl.EndTime > TimeSpan.Zero ? (int)tl.EndTime.TotalSeconds : null;
            return new MediaDto(props.Title, string.IsNullOrWhiteSpace(props.Artist) ? null : props.Artist, app,
                playback.PlaybackStatus == GlobalSystemMediaTransportControlsSessionPlaybackStatus.Playing,
                dur != null ? (int)tl.Position.TotalSeconds : null, dur);
        }
        catch { return null; }
    }

    public async Task MediaAsync(string cmd)
    {
        var s = _media?.GetCurrentSession();
        if (s != null)
        {
            var ok = cmd switch
            {
                "play_pause" => await s.TryTogglePlayPauseAsync(),
                "next" => await s.TrySkipNextAsync(),
                "prev" => await s.TrySkipPreviousAsync(),
                "stop" => await s.TryStopAsync(),
                _ => false,
            };
            if (ok) return;
        }
        // No media session: press the media keys instead.
        ushort vk = cmd switch { "next" => 0xB0, "prev" => 0xB1, "stop" => 0xB2, _ => 0xB3 };
        Send(Key(vk, false, true), Key(vk, true, true));
    }

    public string? ForegroundApp()
    {
        try
        {
            GetWindowThreadProcessId(GetForegroundWindow(), out var pid);
            if (pid == 0) return null;
            using var p = Process.GetProcessById((int)pid);
            var desc = p.MainModule?.FileVersionInfo.FileDescription;
            return string.IsNullOrWhiteSpace(desc) ? p.ProcessName : desc;
        }
        catch { return null; }
    }

    // ---------- Power ----------

    public void Power(string action, int delaySec)
    {
        void Shutdown(string args) => Process.Start(new ProcessStartInfo("shutdown.exe", args) { CreateNoWindow = true, UseShellExecute = false });
        switch (action)
        {
            case "shutdown": Shutdown($"/s /t {delaySec} /c \"Hearth: tắt máy theo yêu cầu từ xa\""); break;
            case "restart": Shutdown($"/r /t {delaySec} /c \"Hearth: khởi động lại theo yêu cầu từ xa\""); break;
            case "logoff": ExitWindowsEx(0, 0); break;
            case "lock": LockWorkStation(); break;
            case "sleep": After(delaySec, () => SetSuspendState(false, false, false)); break;
            case "hibernate": After(delaySec, () => SetSuspendState(true, false, false)); break;
            // Posted, because waiting for an answer from every window would hang on one that is stuck.
            case "monitor_off": PostMessage(new IntPtr(0xFFFF), 0x0112 /* WM_SYSCOMMAND */, new IntPtr(0xF170) /* SC_MONITORPOWER */, new IntPtr(2)); break;
        }
    }

    /** Waits for it, because a new shutdown is refused while the old one still stands. */
    public void CancelShutdown()
    {
        using var p = Process.Start(new ProcessStartInfo("shutdown.exe", "/a") { CreateNoWindow = true, UseShellExecute = false });
        p?.WaitForExit(3000);
    }

    private static void After(int sec, Action a) => _ = Task.Run(async () => { await Task.Delay(TimeSpan.FromSeconds(Math.Max(1, sec))); a(); });

    // ---------- Launch and input ----------

    public void Launch(LaunchItem item)
    {
        var psi = new ProcessStartInfo(item.Target) { UseShellExecute = true };
        if (!string.IsNullOrWhiteSpace(item.Args)) psi.Arguments = item.Args;
        Process.Start(psi);
    }

    public void OpenLink(Uri link) => Process.Start(new ProcessStartInfo(link.AbsoluteUri) { UseShellExecute = true })?.Dispose();

    public IReadOnlyList<PcApp> Apps() => _apps.Apps();
    public IReadOnlyList<PcApp> RunningApps() => _apps.Running();
    public PcApp? FindApp(string? id, string? name) => _apps.Find(id, name);
    public void OpenApp(PcApp app) => AppCatalog.Open(app);
    public Task<CloseResultDto> CloseAppAsync(PcApp app) => _apps.CloseAsync(app);

    public void TypeText(string text)
    {
        var inputs = new List<INPUT>();
        foreach (var c in text.Replace("\r\n", "\n"))
        {
            if (c == '\n') { inputs.Add(Key(0x0D, false)); inputs.Add(Key(0x0D, true)); }
            else { inputs.Add(Unicode(c, false)); inputs.Add(Unicode(c, true)); }
        }
        Send([.. inputs]);
    }

    private static readonly Dictionary<string, ushort> Keys = new(StringComparer.OrdinalIgnoreCase)
    {
        ["ctrl"] = 0x11, ["control"] = 0x11, ["shift"] = 0x10, ["alt"] = 0x12, ["win"] = 0x5B, ["esc"] = 0x1B, ["escape"] = 0x1B,
        ["enter"] = 0x0D, ["tab"] = 0x09, ["space"] = 0x20, ["backspace"] = 0x08, ["delete"] = 0x2E, ["del"] = 0x2E,
        ["up"] = 0x26, ["down"] = 0x28, ["left"] = 0x25, ["right"] = 0x27, ["home"] = 0x24, ["end"] = 0x23,
        ["pageup"] = 0x21, ["pagedown"] = 0x22, ["printscreen"] = 0x2C,
        ["volumeup"] = 0xAF, ["volumedown"] = 0xAE, ["mute"] = 0xAD,
    };

    private static readonly HashSet<ushort> Extended = [0x5B, 0x2E, 0x26, 0x28, 0x25, 0x27, 0x24, 0x23, 0x21, 0x22, 0xAF, 0xAE, 0xAD];

    /** A combo such as "Ctrl+Shift+Esc", "Win+D" or "F5". */
    public void SendKeys(string combo)
    {
        var vks = new List<ushort>();
        foreach (var raw in combo.Split('+', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries))
        {
            if (Keys.TryGetValue(raw, out var vk)) vks.Add(vk);
            else if (raw.Length == 1 && char.IsLetterOrDigit(raw[0])) vks.Add(char.ToUpperInvariant(raw[0]));
            else if ((raw.StartsWith('F') || raw.StartsWith('f')) && int.TryParse(raw[1..], out var f) && f is >= 1 and <= 24) vks.Add((ushort)(0x6F + f));
            else throw new ArgumentException($"Không biết phím '{raw}'");
        }
        var inputs = vks.Select(v => Key(v, false, Extended.Contains(v))).Concat(Enumerable.Reverse(vks).Select(v => Key(v, true, Extended.Contains(v)))).ToArray();
        Send(inputs);
    }

    public void MouseMove(float dx, float dy) => Send(Mouse(MOUSEEVENTF_MOVE, (int)Math.Round(dx), (int)Math.Round(dy)));

    public void Click(string button, bool doubleClick)
    {
        var (down, up) = button switch
        {
            "right" => (MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP),
            "middle" => (MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP),
            _ => (MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP),
        };
        Send(Mouse(down), Mouse(up));
        if (doubleClick) Send(Mouse(down), Mouse(up));
    }

    public void Scroll(float dy) => Send(Mouse(MOUSEEVENTF_WHEEL, data: (int)Math.Round(-dy * 40)));

    // ---------- Screen ----------

    public byte[] Screenshot(int width, int quality)
    {
        var b = Screen.PrimaryScreen!.Bounds;
        using var full = new Bitmap(b.Width, b.Height, PixelFormat.Format24bppRgb);
        using (var g = Graphics.FromImage(full)) g.CopyFromScreen(b.Location, Point.Empty, b.Size);
        var h = (int)Math.Round(b.Height * (width / (double)b.Width));
        using var small = new Bitmap(full, new Size(width, h));
        using var ms = new MemoryStream();
        var enc = ImageCodecInfo.GetImageEncoders().First(e => e.FormatID == ImageFormat.Jpeg.Guid);
        using var ps = new EncoderParameters(1);
        ps.Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, (long)quality);
        small.Save(ms, enc, ps);
        return ms.ToArray();
    }

    // ---------- Tailscale ----------

    public async Task<TailscaleDto> TailscaleAsync()
    {
        var exe = new[] { @"C:\Program Files\Tailscale\tailscale.exe", "tailscale.exe" }.FirstOrDefault(p => !p.Contains('\\') || File.Exists(p)) ?? "tailscale.exe";
        try
        {
            var psi = new ProcessStartInfo(exe, "status --json") { RedirectStandardOutput = true, UseShellExecute = false, CreateNoWindow = true };
            using var p = Process.Start(psi)!;
            var json = await p.StandardOutput.ReadToEndAsync();
            await p.WaitForExitAsync();
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            var peers = new List<PeerDto>();
            PeerDto Peer(JsonElement e, bool self) => new(
                e.TryGetProperty("HostName", out var hn) ? hn.GetString() ?? "?" : "?",
                e.TryGetProperty("TailscaleIPs", out var ips) && ips.GetArrayLength() > 0 ? ips[0].GetString() ?? "" : "",
                e.TryGetProperty("OS", out var os) ? os.GetString() : null,
                self || (e.TryGetProperty("Online", out var on) && on.ValueKind == JsonValueKind.True),
                self,
                e.TryGetProperty("LastSeen", out var ls) ? ls.GetString() : null);
            if (root.TryGetProperty("Self", out var me)) peers.Add(Peer(me, true));
            if (root.TryGetProperty("Peer", out var map)) foreach (var kv in map.EnumerateObject()) peers.Add(Peer(kv.Value, false));
            var running = root.TryGetProperty("BackendState", out var st) && st.GetString() == "Running";
            return new TailscaleDto(running, peers);
        }
        catch (Exception e)
        {
            _log($"Tailscale: {e.Message}");
            return new TailscaleDto(false, []);
        }
    }

    public void Dispose()
    {
        lock (_hwLock) { _computer?.Close(); _computer = null; }
    }
}
