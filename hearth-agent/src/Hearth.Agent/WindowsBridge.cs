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
            var playing = playback.PlaybackStatus == GlobalSystemMediaTransportControlsSessionPlaybackStatus.Playing;
            // The timeline is where playback was at LastUpdatedTime, not now: browsers such as Chrome, Edge and Brave
            // only refresh it on play, pause and seek. So while playing, add the time since.
            var pos = tl.Position;
            if (playing && tl.LastUpdatedTime > DateTimeOffset.MinValue)
            {
                var since = DateTimeOffset.Now - tl.LastUpdatedTime;
                if (since > TimeSpan.Zero) pos += since;
            }
            if (pos > tl.EndTime) pos = tl.EndTime;
            if (pos < TimeSpan.Zero) pos = TimeSpan.Zero;
            // Naming the cover by the track is enough for the tablet to know when to fetch it again.
            var art = props.Thumbnail == null ? null
                : Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(System.Text.Encoding.UTF8.GetBytes($"{s.SourceAppUserModelId}|{props.Title}|{props.Artist}|{props.AlbumTitle}")))[..16];
            return new MediaDto(props.Title, string.IsNullOrWhiteSpace(props.Artist) ? null : props.Artist, app,
                playing, dur != null ? (int)pos.TotalSeconds : null, dur, art);
        }
        catch { return null; }
    }

    /** Covers bigger than this are not sent: a tablet card has no use for them. */
    private const int MaxArtBytes = 4 * 1024 * 1024;

    public byte[]? MediaArt()
    {
        try
        {
            var s = _media?.GetCurrentSession();
            if (s == null) return null;
            var props = s.TryGetMediaPropertiesAsync().AsTask().GetAwaiter().GetResult();
            if (props?.Thumbnail == null) return null;
            using var stream = props.Thumbnail.OpenReadAsync().AsTask().GetAwaiter().GetResult();
            if (stream.Size == 0 || stream.Size > MaxArtBytes) return null;
            using var ms = new MemoryStream();
            stream.AsStreamForRead().CopyTo(ms);
            return ms.ToArray();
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

    private readonly Lock _foregroundLock = new();
    private (uint Pid, string? Path, ForegroundDto? App) _foreground;

    public ForegroundDto? Foreground()
    {
        GetWindowThreadProcessId(GetForegroundWindow(), out var pid);
        lock (_foregroundLock)
        {
            if (pid != 0 && pid == _foreground.Pid) return _foreground.App;
            var path = pid == 0 ? null : PathOf(pid);
            ForegroundDto? app = null;
            if (path != null)
            {
                string? name = null;
                try { name = FileVersionInfo.GetVersionInfo(path).FileDescription; } catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
                app = new ForegroundDto(string.IsNullOrWhiteSpace(name) ? Path.GetFileNameWithoutExtension(path) : name, Path.GetFileName(path), IsOutOfReach(pid));
            }
            _foreground = (pid, path, app);
            return app;
        }
    }

    public byte[]? ForegroundIcon(string process)
    {
        string? path;
        Foreground();
        lock (_foregroundLock) path = _foreground.App?.Process.Equals(process, StringComparison.OrdinalIgnoreCase) == true ? _foreground.Path : null;
        if (path == null) return null;
        try
        {
            using var icon = Icon.ExtractIcon(path, 0, 128);
            if (icon == null) return null;
            using var bmp = icon.ToBitmap();
            using var ms = new MemoryStream();
            bmp.Save(ms, ImageFormat.Png);
            return ms.ToArray();
        }
        catch (Exception e) { _log($"Icon of {process}: {e.Message}"); return null; }
    }

    private static string? PathOf(uint pid)
    {
        var p = OpenProcess(0x1000 /* PROCESS_QUERY_LIMITED_INFORMATION */, false, pid);
        if (p == 0) return null;
        try
        {
            var path = new System.Text.StringBuilder(1024);
            var len = path.Capacity;
            return QueryFullProcessImageName(p, 0, path, ref len) ? path.ToString() : null;
        }
        finally { CloseHandle(p); }
    }

    /** Windows drops keys sent to a program with more rights than the sender, and doesn't say so. Such a program can't be ended by it either. */
    private static bool IsOutOfReach(uint pid)
    {
        var p = OpenProcess(1 /* PROCESS_TERMINATE */, false, pid);
        if (p != 0) CloseHandle(p);
        return p == 0;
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

    public void SendKeys(string combo, int times = 1, SpotDto? at = null)
    {
        if (at != null) lock (_dragLock) { if (_held != null) return; if (Place(at) is { } p) { Borrow(); Send(MouseTo(p.X, p.Y)); Thread.Sleep(15); } }
        var once = new List<INPUT>();
        foreach (var press in KeyCombo.Parse(combo))
        {
            // With Ctrl, Alt or Win held, typing programs keep out by themselves, and tools such as PowerToys should still hear it.
            var info = press.IsPlainTyping ? PastTyping : 0;
            once.AddRange(press.Keys.Select(v => Key(v, false, KeyCombo.IsExtended(v), info)));
            if (press.Wheel is { } w) once.Add(Mouse(w is "wheelleft" or "wheelright" ? MOUSEEVENTF_HWHEEL : MOUSEEVENTF_WHEEL, data: w is "wheelup" or "wheelright" ? 120 : -120));
            once.AddRange(Enumerable.Reverse(press.Keys).Select(v => Key(v, true, KeyCombo.IsExtended(v), info)));
        }
        SendPastTyping([.. Enumerable.Repeat(once, times).SelectMany(x => x)]);
    }

    // ---------- Dragging for the tablet ----------

    private sealed record Held(SpotDto Spot, IReadOnlyList<ushort> Keys, uint Down, uint Up, bool Regrip);
    private readonly Lock _dragLock = new();
    private Held? _held;
    private float _dragX, _dragY;
    /** Where the mouse was before the tablet took it. */
    private POINT? _home;
    private System.Threading.Timer? _homeTimer;

    /** The app's main window, also when one of its own small windows is in front. */
    private static RECT? FrontWindow()
    {
        var h = GetAncestor(GetForegroundWindow(), 3 /* GA_ROOTOWNER */);
        return h != 0 && GetWindowRect(h, out var r) && r.Right > r.Left && r.Bottom > r.Top ? r : null;
    }

    private static POINT? Place(SpotDto at) => FrontWindow() is { } r
        ? new POINT { X = r.Left + (int)(at.X * (r.Right - r.Left - 1)), Y = r.Top + (int)(at.Y * (r.Bottom - r.Top - 1)) } : null;

    public string? FrontSize() => FrontWindow() is { } r ? $"{r.Right - r.Left}x{r.Bottom - r.Top}" : null;

    public PointerDto? Pointer()
    {
        if (Foreground() is not { } app || FrontWindow() is not { } r || !GetCursorPos(out var p)) return null;
        if (p.X < r.Left || p.X >= r.Right || p.Y < r.Top || p.Y >= r.Bottom) return null;
        return new PointerDto(app.Process, (p.X - r.Left) / (float)(r.Right - r.Left), (p.Y - r.Top) / (float)(r.Bottom - r.Top));
    }

    /** Remembers the mouse's place, and takes it back there shortly after the last use. Programs look at where it is a little after the click. */
    private void Borrow()
    {
        if (_home == null && GetCursorPos(out var p)) _home = p;
        _homeTimer ??= new System.Threading.Timer(_ => { lock (_dragLock) { if (_held != null || _home is not { } to) return; _home = null; SetCursorPos(to.X, to.Y); } });
        _homeTimer.Change(300, Timeout.Infinite);
    }

    public void Hold(SpotDto spot, string? keys, string button, bool regrip)
    {
        lock (_dragLock)
        {
            Release();
            if (Place(spot) is not { } p) return;
            var (down, up) = button switch
            {
                "right" => (MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP),
                "middle" => (MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP),
                _ => (MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP),
            };
            Borrow();
            _held = new Held(spot, keys == null ? [] : KeyCombo.Parse(keys)[0].Keys, down, up, regrip);
            (_dragX, _dragY) = (p.X, p.Y);
            Send(MouseTo(p.X, p.Y));
            Thread.Sleep(15);
            if (_held.Keys.Count > 0)
            {
                // The program changes its tool first. A button that came sooner would draw on the picture.
                SendPastTyping([.. _held.Keys.Select(k => Key(k, false, KeyCombo.IsExtended(k), PastTyping))]);
                Thread.Sleep(60);
            }
            Send(Mouse(down));
        }
    }

    public void DragBy(float dx, float dy)
    {
        lock (_dragLock)
        {
            if (_held == null || FrontWindow() is not { } r) return;
            (_dragX, _dragY) = (_dragX + dx, _dragY + dy);
            int mx = (r.Right - r.Left) / 8, my = (r.Bottom - r.Top) / 8;
            if (_held.Regrip && (_dragX < r.Left + mx || _dragX > r.Right - mx || _dragY < r.Top + my || _dragY > r.Bottom - my) && Place(_held.Spot) is { } p)
            {
                Send(Mouse(_held.Up)); Thread.Sleep(15);
                (_dragX, _dragY) = (p.X, p.Y);
                Send(MouseTo(p.X, p.Y), Mouse(_held.Down)); Thread.Sleep(15);
                return;
            }
            Send(MouseTo((int)_dragX, (int)_dragY));
        }
    }

    public void DragTo(SpotDto spot)
    {
        lock (_dragLock)
        {
            if (_held == null || Place(spot) is not { } p) return;
            (_dragX, _dragY) = (p.X, p.Y);
            Send(MouseTo(p.X, p.Y));
        }
    }

    public void Release()
    {
        lock (_dragLock)
        {
            if (_held is not { } h) return;
            _held = null;
            Send(Mouse(h.Up));
            if (h.Keys.Count > 0) { Thread.Sleep(15); SendPastTyping([.. h.Keys.Reverse().Select(k => Key(k, true, KeyCombo.IsExtended(k), PastTyping))]); }
            Borrow();
        }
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
