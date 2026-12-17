namespace Hearth.Agent.Core;

/** Everything the agent needs from the operating system. Windows implements it for real; tests use [FakeOsBridge]. */
public interface IOsBridge
{
    string Hostname { get; }
    string OsName { get; }

    StatsDto ReadStats();
    /** Every built-in drive, with its size in GB. */
    IReadOnlyList<DriveDto> ReadDrives();
    AudioDto ReadAudio();
    void SetAudio(int? volume, bool? muted);
    /** Sends all sound to this device. False when it isn't there. */
    bool UseAudioDevice(string id);
    MediaDto? ReadMedia();
    /** The cover picture of what is playing, as the player gave it (JPEG or PNG). Null when there is none. */
    byte[]? MediaArt();
    Task MediaAsync(string cmd);
    /** The program whose window is in front. Null when there is none, or Windows hides it. */
    ForegroundDto? Foreground();
    /** Its icon as a PNG, but only while [process] is still in front. */
    byte[]? ForegroundIcon(string process);

    /** Runs a power action. [delaySec] gives the user time to cancel on the PC. */
    void Power(string action, int delaySec);

    /** Takes back a shutdown that Windows is still counting down to. */
    void CancelShutdown();

    void Launch(LaunchItem item);

    /** Every app in the Start menu. */
    IReadOnlyList<PcApp> Apps();
    /** The apps that have a window open. */
    IReadOnlyList<PcApp> RunningApps();
    /** An app by its id, or by name when its id changed with an update. Null when there is none. */
    PcApp? FindApp(string? id, string? name);
    void OpenApp(PcApp app);
    /** Ends every process of the app and waits a moment for them to be gone. One the agent can't end, such as one run as administrator, stays open. */
    Task<CloseResultDto> CloseAppAsync(PcApp app);

    /** Opens a web address in the default browser. Always one that passed [WebLink.Parse]. */
    void OpenLink(Uri link);

    void TypeText(string text);
    /** See [KeyCombo] for what can be sent. */
    void SendKeys(string combo, int times = 1, SpotDto? at = null);
    /** Such as "1920x1080". Places the tablet knows in a window are only right for the size they were set at. */
    string? FrontSize();
    /** Where the mouse is in the window in front. Null when it is outside it. */
    PointerDto? Pointer();
    /**
     * Puts the mouse at a spot and holds [button] down there, with [keys] held too, until [Release]. The mouse then goes back
     * to where it was. With [regrip], a drag that gets near the window's edge lets go and takes hold at the spot again.
     */
    void Hold(SpotDto spot, string? keys, string button, bool regrip);
    void DragBy(float dx, float dy);
    void DragTo(SpotDto spot);
    void Release();
    void MouseMove(float dx, float dy);
    void Click(string button, bool doubleClick);
    void Scroll(float dy);

    /** A JPEG of the main screen scaled to [width] pixels wide. */
    byte[] Screenshot(int width, int quality);

    Task<TailscaleDto> TailscaleAsync();
}

/** [Kind] is "ssd", "hdd", "virtual" for one that is no real disk (a mounted image, a cloud folder), or null when Windows can't tell. */
public sealed record DriveDto(string Letter, double TotalGb, double FreeGb, string? Kind = null)
{
    /** One sum for all SSDs and one for all HDDs, so a disk split into several drives counts once. */
    public static IReadOnlyList<DiskDto> Sum(IEnumerable<DriveDto> drives) =>
        [.. drives.Where(d => d.Kind != "virtual" && d.TotalGb > 0).GroupBy(d => d.Kind ?? "other")
            .Select(g => new DiskDto(g.Key, g.Sum(d => d.TotalGb), g.Sum(d => d.FreeGb)))
            .OrderBy(d => d.Kind switch { "ssd" => 0, "hdd" => 1, _ => 2 })];
}

/** A program, file, folder or link the tablet can open on the PC. Configured in agent.json, never sent by the tablet. */
public sealed record LaunchItem(string Id, string Name, string Target, string Kind = "app", string? Args = null);
