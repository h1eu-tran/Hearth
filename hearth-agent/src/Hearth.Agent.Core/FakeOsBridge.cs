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

    public StatsDto ReadStats() => new(23.5f, 51f, 12f, 44f, 9.2f, 32f, 61f, 1200f, 300f, 3600);
    public IReadOnlyList<DriveDto> ReadDrives() => [new("C", 500, 200), new("D", 1000, 250.04)];
    public AudioDto ReadAudio() => new(_volume, _muted, "Speakers");
    public void SetAudio(int? volume, bool? muted)
    {
        if (volume is { } v) _volume = Math.Clamp(v, 0, 100);
        if (muted is { } m) _muted = m;
        Calls.Add($"audio {volume} {muted}");
    }
    public MediaDto? ReadMedia() => new("Lo-fi beats", "Hearth", "Spotify", _playing, 30, 180);
    public Task MediaAsync(string cmd) { if (cmd == "play_pause") _playing = !_playing; Calls.Add($"media {cmd}"); return Task.CompletedTask; }
    public string? ForegroundApp() => "Visual Studio Code";
    public void Power(string action, int delaySec) => Calls.Add($"power {action} {delaySec}");
    public void CancelShutdown() => Calls.Add("cancel shutdown");
    public void Launch(LaunchItem item) => Calls.Add($"launch {item.Id}");
    public void TypeText(string text) => Calls.Add($"text {text}");
    public void SendKeys(string combo) => Calls.Add($"keys {combo}");
    public void MouseMove(float dx, float dy) => Calls.Add($"mouse {dx} {dy}");
    public void Click(string button, bool doubleClick) => Calls.Add($"click {button} {doubleClick}");
    public void Scroll(float dy) => Calls.Add($"scroll {dy}");
    public byte[] Screenshot(int width, int quality) => [0xFF, 0xD8, 0xFF, 0xD9];
    public Task<TailscaleDto> TailscaleAsync() => Task.FromResult(new TailscaleDto(true, [new PeerDto("fake-pc", "100.64.0.2", "windows", true, true)]));
}
