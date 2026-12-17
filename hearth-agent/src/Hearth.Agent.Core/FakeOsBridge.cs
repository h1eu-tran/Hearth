namespace Hearth.Agent.Core;

/** In-memory bridge for tests and for running the agent on a non-Windows machine. Records every call. */
public sealed class FakeOsBridge : IOsBridge
{
    public readonly List<string> Calls = [];
    private int _volume = 40;
    private bool _muted;
    private bool _playing = true;

    public string Hostname => "FAKE-PC";
    public string OsName => "Fake OS";

    public StatsDto ReadStats() => new(23.5f, 51f, 12f, 44f, 9.2f, 32f, 61f, 1200f, 300f, 3600, DriveDto.Sum(ReadDrives()));
    public IReadOnlyList<DriveDto> ReadDrives() => [new("C", 500, 200, "ssd"), new("D", 1000, 250.04, "hdd")];
    public readonly List<AudioDeviceDto> Outputs = [new("spk", "Speakers"), new("hp", "Headphones")];
    private string _output = "spk";
    public AudioDto ReadAudio() => new(_volume, _muted, Outputs.First(d => d.Id == _output).Name, _output, Outputs);
    public bool UseAudioDevice(string id)
    {
        if (Outputs.All(d => d.Id != id)) return false;
        _output = id;
        Calls.Add($"output {id}");
        return true;
    }
    public void SetAudio(int? volume, bool? muted)
    {
        if (volume is { } v) _volume = Math.Clamp(v, 0, 100);
        if (muted is { } m) _muted = m;
        Calls.Add($"audio {volume} {muted}");
    }
    public MediaDto? ReadMedia() => new("Lo-fi beats", "Hearth", "Spotify", _playing, 30, 180);
    public byte[]? MediaArt() => null;
    public Task MediaAsync(string cmd) { if (cmd == "play_pause") _playing = !_playing; Calls.Add($"media {cmd}"); return Task.CompletedTask; }
    public ForegroundDto? Front { get; set; } = new("Visual Studio Code", "Code.exe");
    public ForegroundDto? Foreground() => Front;
    public byte[]? ForegroundIcon(string process) => string.Equals(Front?.Process, process, StringComparison.OrdinalIgnoreCase) ? [0x89, 0x50, 0x4E, 0x47] : null;
    public void Power(string action, int delaySec) => Calls.Add($"power {action} {delaySec}");
    public void CancelShutdown() => Calls.Add("cancel shutdown");
    public void OpenLink(Uri link) => Calls.Add($"link {link.AbsoluteUri}");
    public void Launch(LaunchItem item) => Calls.Add($"launch {item.Id}");
    public readonly List<PcApp> Installed = [new("a1", "Notepad", "Microsoft.Notepad!App"), new("a2", "Zalo", "com.vng.zalo", @"C:\Zalo\Zalo.exe")];
    public readonly HashSet<string> Open = ["a2"];
    /** Can't be ended, so it stays. */
    public bool Stubborn { get; set; }
    public IReadOnlyList<PcApp> Apps() => Installed;
    public IReadOnlyList<PcApp> RunningApps() { lock (Open) return [.. Installed.Where(a => Open.Contains(a.Id))]; }
    public PcApp? FindApp(string? id, string? name) => PcApps.Find(Installed, id, name);
    public void OpenApp(PcApp app) { lock (Open) Open.Add(app.Id); Calls.Add($"open {app.Name}"); }
    public Task<CloseResultDto> CloseAppAsync(PcApp app)
    {
        Calls.Add($"close {app.Name}");
        lock (Open)
        {
            if (!Open.Contains(app.Id)) return Task.FromResult(new CloseResultDto(0, 0));
            if (!Stubborn) Open.Remove(app.Id);
            return Task.FromResult(new CloseResultDto(1, Stubborn ? 1 : 0));
        }
    }
    public void TypeText(string text) => Calls.Add($"text {text}");
    public void SendKeys(string combo, int times = 1, SpotDto? at = null) { KeyCombo.Parse(combo); Calls.Add($"keys {combo}" + (times == 1 ? "" : $" x{times}") + (at == null ? "" : $" at {at.X},{at.Y}")); }
    public string? FrontSize() => Front == null ? null : "1920x1080";
    public PointerDto? Pointer() => Front == null ? null : new(Front.Process, 0.25f, 0.75f);
    public void Hold(SpotDto spot, string? keys, string button, bool regrip) => Calls.Add($"hold {keys}+{button} at {spot.X},{spot.Y}");
    public void DragBy(float dx, float dy) => Calls.Add($"drag {dx},{dy}");
    public void DragTo(SpotDto spot) => Calls.Add($"drag to {spot.X},{spot.Y}");
    public void Release() => Calls.Add("release");
    public void MouseMove(float dx, float dy) => Calls.Add($"mouse {dx} {dy}");
    public void Click(string button, bool doubleClick) => Calls.Add($"click {button} {doubleClick}");
    public void Scroll(float dy) => Calls.Add($"scroll {dy}");
    public byte[] Screenshot(int width, int quality) => [0xFF, 0xD8, 0xFF, 0xD9];
    public Task<TailscaleDto> TailscaleAsync() => Task.FromResult(new TailscaleDto(true, [new PeerDto("fake-pc", "100.64.0.2", "windows", true, true)]));
}
