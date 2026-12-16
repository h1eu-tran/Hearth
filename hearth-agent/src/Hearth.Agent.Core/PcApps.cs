using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;

namespace Hearth.Agent.Core;

/**
 * One entry of the Start menu, or a web app a browser installed. [Path] is its name in shell:AppsFolder, which is also its taskbar id.
 * [Exe] is the program behind it when Windows tells, [Shortcut] the file that opens it when the Start menu doesn't have it.
 * A game of Riot is opened by [Shortcut] with [Args], and every program in [Home] is the game's.
 */
public sealed record PcApp(string Id, string Name, string Path, string? Exe = null, bool HasArgs = false, bool Web = false, string? Shortcut = null, string? Args = null, string? Home = null);

/** A window someone could close. [WindowAppId] and [ProcessAppId] are the taskbar ids Windows keeps for them, if any. */
public sealed record PcWindow(nint Handle, string Class, string? WindowAppId, string? ProcessAppId, string? Exe, uint Pid = 0);

/** Which Start menu entries count as apps, and which app a window belongs to. No Windows calls here, so it can be tested. */
public static partial class PcApps
{
    private static readonly string[] Uninstall = ["uninstall", "gỡ cài đặt"];
    private static readonly string[] NotApps = ["msiexec.exe", "rundll32.exe"];
    /** The desktop and the taskbar belong to explorer.exe. Closing them would take Windows' own screen away. */
    private static readonly string[] ShellClasses = ["Progman", "WorkerW", "Shell_TrayWnd", "Shell_SecondaryTrayWnd", "Windows.UI.Core.CoreWindow"];

    /** Null for what the Start menu also holds: uninstallers, manuals and links to web pages. */
    public static PcApp? Read(string? name, string? path, string? target, string? args)
    {
        if (string.IsNullOrWhiteSpace(name) || string.IsNullOrWhiteSpace(path)) return null;
        if (Uninstall.Any(u => name.Contains(u, StringComparison.OrdinalIgnoreCase))) return null;
        var store = path.Contains('!');
        target = string.IsNullOrWhiteSpace(target) ? null : target.Trim();
        if (!store)
        {
            if (target == null) return null;
            var special = target.StartsWith("::{", StringComparison.Ordinal);
            var exe = target.EndsWith(".exe", StringComparison.OrdinalIgnoreCase);
            if (!special && !exe && !target.EndsWith(".msc", StringComparison.OrdinalIgnoreCase)) return null;
            if (exe && NotApps.Contains(FileName(target), StringComparer.OrdinalIgnoreCase)) return null;
            if (!exe) target = null;
        }
        // Discord and the like point at their updater, which starts the real program beside it.
        if (target != null && args != null && Starts().Match(args) is { Success: true } real) return new PcApp(IdOf(path), name.Trim(), path, Folder(target) + real.Groups[1].Value);
        return new PcApp(IdOf(path), name.Trim(), path, target, !string.IsNullOrWhiteSpace(args), IsWeb(path, args));
    }

    /** A web app from the browser's own folder, for one that was taken out of the Start menu. Null when it has no taskbar id to tell its windows by. */
    public static PcApp? ReadWeb(string? name, string? appId, string? target, string? args, string shortcut) =>
        IsWeb(appId, args) && Read(name, appId, target, args) is { } app ? app with { Shortcut = shortcut } : null;

    /**
     * A game the Riot Client installed, from its entry in Windows' list of programs. The Start menu often has only the
     * Riot Client itself, which opens without starting a game. [uninstall] names the client and the game:
     * "C:\Riot Games\Riot Client\RiotClientServices.exe" --uninstall-product=league_of_legends --uninstall-patchline=live
     */
    public static PcApp? ReadRiot(string? name, string? uninstall, string? folder)
    {
        if (string.IsNullOrWhiteSpace(name) || uninstall == null || Riot().Match(uninstall) is not { Success: true } m) return null;
        var (product, line) = (m.Groups[2].Value, m.Groups[3].Value);
        if (product.Equals("riot_client", StringComparison.OrdinalIgnoreCase)) return null;
        var home = folder?.Trim().Replace('/', '\\').TrimEnd('\\') + "\\";
        var path = $"riot:{product}.{line}";
        // Without the last argument the client may only show the game's page. Closing goes by the folder, so one that is missing or a whole drive is not used.
        return new PcApp(IdOf(path), name.Trim(), path, Shortcut: m.Groups[1].Value.Replace('/', '\\'),
            Args: $"--launch-product={product} --launch-patchline={line} --allow-direct-launch", Home: home.Count(c => c == '\\') > 1 ? home : null);
    }

    [GeneratedRegex(@"^\s*""?([^""]+[\\/]RiotClientServices\.exe)""?\s.*--uninstall-product=([\w.-]+)\s+--uninstall-patchline=([\w.-]+)", RegexOptions.IgnoreCase)] private static partial Regex Riot();

    private static bool IsWeb(string? appId, string? args) =>
        appId != null && (appId.Contains("._crx_", StringComparison.OrdinalIgnoreCase) || EdgeWeb().IsMatch(appId) || args?.Contains("--app-id=", StringComparison.OrdinalIgnoreCase) == true);

    [GeneratedRegex(@"--processStart[ =]+""?([^""\\/ ]+\.exe)", RegexOptions.IgnoreCase)] private static partial Regex Starts();
    /** Edge files some web apps as Store apps: "www.youtube.com-54E21B02_pd8mbgmqs65xy!App". */
    [GeneratedRegex("-[0-9A-F]{8}_[a-z0-9]{13}!App$")] private static partial Regex EdgeWeb();

    public static string IdOf(string path) => Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(path.ToLowerInvariant())))[..12];

    /** By id, or by name when an update moved the program and so changed its id. */
    public static PcApp? Find(IReadOnlyList<PcApp> apps, string? id, string? name)
    {
        if (apps.FirstOrDefault(a => a.Id == id) is { } byId) return byId;
        var named = apps.Where(a => string.Equals(a.Name, name, StringComparison.OrdinalIgnoreCase)).Take(2).ToList();
        return named.Count == 1 ? named[0] : null;
    }

    /** The app a window belongs to, or null when that isn't certain. Closing the wrong one would be worse than closing none. */
    public static PcApp? Owner(IReadOnlyList<PcApp> apps, PcWindow w)
    {
        if (ShellClasses.Contains(w.Class)) return null;
        PcApp? ByPath(string? id) => id == null ? null : apps.FirstOrDefault(a => string.Equals(a.Path, id, StringComparison.OrdinalIgnoreCase));
        if (ByPath(w.WindowAppId) is { } own) return own;
        // Chrome, Edge and Brave add the profile to the id: "Brave.UserData.Profile4".
        if (w.WindowAppId is { } id && id.IndexOf(".UserData.", StringComparison.OrdinalIgnoreCase) is > 0 and var at && ByPath(id[..at]) is { } browser) return browser;
        if (w.WindowAppId?.Contains("._crx_", StringComparison.OrdinalIgnoreCase) == true) return null; // a web app that isn't in the Start menu
        if (ByPath(w.ProcessAppId) is { } proc) return proc;
        if (w.Exe == null || FileName(w.Exe).Equals("explorer.exe", StringComparison.OrdinalIgnoreCase)) return null;
        if (apps.FirstOrDefault(a => a.Home != null && w.Exe.StartsWith(a.Home, StringComparison.OrdinalIgnoreCase)) is { } game) return game;
        var plain = apps.Where(a => a.Exe != null && (!a.HasArgs || OwnsProgram(apps, a))).ToList();
        if (plain.FirstOrDefault(a => a.Exe!.Equals(w.Exe, StringComparison.OrdinalIgnoreCase)) is { } same) return same;
        var file = FileName(w.Exe);
        // Steam draws its window from a helper program.
        if (file.Equals("steamwebhelper.exe", StringComparison.OrdinalIgnoreCase)) file = "steam.exe";
        // Discord, CapCut and others start a small program that runs the real one, of the same name, from a folder per version.
        // PowerToys keeps helpers beside it: "PowerToys.PowerLauncher.exe".
        return plain.FirstOrDefault(a => (FileName(a.Exe!).Equals(file, StringComparison.OrdinalIgnoreCase) || file.StartsWith(FileName(a.Exe!)[..^4] + ".", StringComparison.OrdinalIgnoreCase))
            && w.Exe.StartsWith(Folder(a.Exe!), StringComparison.OrdinalIgnoreCase));
    }

    /**
     * Chrome, Brave and others have an argument in their own entry, and the program is still theirs. Not so for one that
     * several entries share, for a tool of Windows, or for the small program that only hands a web app to its browser.
     */
    private static bool OwnsProgram(IReadOnlyList<PcApp> apps, PcApp app) =>
        !app.Web && !app.Exe!.Contains(@"\Windows\", StringComparison.OrdinalIgnoreCase) && !app.Exe.EndsWith("_proxy.exe", StringComparison.OrdinalIgnoreCase)
        && apps.Count(a => string.Equals(a.Exe, app.Exe, StringComparison.OrdinalIgnoreCase)) == 1;

    // Not System.IO.Path: the tests also run on Linux, where a backslash is an ordinary letter.
    private static string FileName(string p) => p[(p.LastIndexOf('\\') + 1)..];
    private static string Folder(string p) => p[..(p.LastIndexOf('\\') + 1)];
}
