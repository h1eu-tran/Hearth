using System.Security.Cryptography;
using System.Text;

namespace Hearth.Agent.Core;

/** One entry of the Start menu. [Path] is its name in shell:AppsFolder, [Exe] the program behind it when Windows tells. */
public sealed record PcApp(string Id, string Name, string Path, string? Exe = null, bool HasArgs = false);

/** A window someone could close. [WindowAppId] and [ProcessAppId] are the taskbar ids Windows keeps for them, if any. */
public sealed record PcWindow(nint Handle, string Class, string? WindowAppId, string? ProcessAppId, string? Exe);

/** Which Start menu entries count as apps, and which app a window belongs to. No Windows calls here, so it can be tested. */
public static class PcApps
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
        return new PcApp(IdOf(path), name.Trim(), path, target, !string.IsNullOrWhiteSpace(args));
    }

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
        // Entries that start a program with arguments are web apps and the like. Their windows have an id of their own.
        var plain = apps.Where(a => a.Exe != null && !a.HasArgs).ToList();
        if (plain.FirstOrDefault(a => a.Exe!.Equals(w.Exe, StringComparison.OrdinalIgnoreCase)) is { } same) return same;
        var file = FileName(w.Exe);
        // Steam draws its window from a helper program.
        if (file.Equals("steamwebhelper.exe", StringComparison.OrdinalIgnoreCase)) file = "steam.exe";
        // Discord, CapCut and others start a small program that runs the real one, of the same name, from a folder per version.
        return plain.FirstOrDefault(a => FileName(a.Exe!).Equals(file, StringComparison.OrdinalIgnoreCase) && w.Exe.StartsWith(Folder(a.Exe!), StringComparison.OrdinalIgnoreCase));
    }

    // Not System.IO.Path: the tests also run on Linux, where a backslash is an ordinary letter.
    private static string FileName(string p) => p[(p.LastIndexOf('\\') + 1)..];
    private static string Folder(string p) => p[..(p.LastIndexOf('\\') + 1)];
}
