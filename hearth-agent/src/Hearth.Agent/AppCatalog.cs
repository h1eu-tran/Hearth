using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text;
using Hearth.Agent.Core;
using Microsoft.Win32;
using static Hearth.Agent.Native;

namespace Hearth.Agent;

/** The apps of the Start menu, the web apps of the browsers and the games of Riot, which of them have a window open, and opening or closing one. */
internal sealed class AppCatalog(Action<string> log)
{
    private static readonly TimeSpan Fresh = TimeSpan.FromMinutes(10);
    /** How long ended processes get to be gone before the app counts as still open. */
    private static readonly TimeSpan CloseWait = TimeSpan.FromSeconds(4);

    /** How long an app gets to leave by itself before it is ended. */
    private static readonly TimeSpan GoodbyeWait = TimeSpan.FromSeconds(3);

    private readonly Lock _lock = new();
    private IReadOnlyList<PcApp> _apps = [];
    private DateTime _readAt = DateTime.MinValue;

    public IReadOnlyList<PcApp> Apps(bool again = false)
    {
        lock (_lock)
        {
            if (!again && _apps.Count > 0 && DateTime.UtcNow - _readAt < Fresh) return _apps;
            try
            {
                var read = Read();
                if (read.Count > 0) _apps = read;
            }
            catch (Exception e) { log($"App list: {e.Message}"); }
            _readAt = DateTime.UtcNow;
            return _apps;
        }
    }

    /** Reads the list again for an app that was just installed, but not over and over for one that is gone. */
    public PcApp? Find(string? id, string? name) => PcApps.Find(Apps(), id, name)
        ?? (DateTime.UtcNow - _readAt > TimeSpan.FromSeconds(30) ? PcApps.Find(Apps(again: true), id, name) : null);

    public IReadOnlyList<PcApp> Running()
    {
        var apps = Apps();
        return [.. Windows().Select(w => PcApps.Owner(apps, w)).OfType<PcApp>().DistinctBy(a => a.Id).OrderBy(a => a.Name, StringComparer.CurrentCultureIgnoreCase)];
    }

    public static void Open(PcApp app)
    {
        using var p = Process.Start(new ProcessStartInfo(app.Shortcut ?? $@"shell:AppsFolder\{app.Path}") { UseShellExecute = true, Arguments = app.Args ?? "" });
    }

    /**
     * Ends the app with every process of it, also those with no window left that sit in the tray after the X button.
     * It is first told that Windows is closing, so it can save, let go of its tray icon and leave by itself. What is
     * still there after that is ended the way Task Manager does. It gets no chance to ask.
     *
     * A web app runs inside its browser, so only its windows are closed. The same goes for the browser while one of its web apps is open.
     */
    public async Task<CloseResultDto> CloseAsync(PcApp app)
    {
        var own = Own(app);
        var pids = own.Select(p => (uint)p.Id).ToHashSet();
        own.ForEach(p => p.Dispose());
        var apps = Apps();
        if (pids.Count == 0 || Windows().Any(w => pids.Contains(w.Pid) && PcApps.Owner(apps, w)?.Id != app.Id)) return await CloseWindowsAsync(app);

        await Task.Run(() => SayGoodbye(pids));
        await GoneAsync(() => Count(app), GoodbyeWait);
        // Some start a process again when another one ends, so it looks more than once.
        var left = await GoneAsync(() => { Kill(app); return Count(app); }, CloseWait);
        return new CloseResultDto(pids.Count, left);
    }

    private async Task<CloseResultDto> CloseWindowsAsync(PcApp app)
    {
        List<PcWindow> Open() { var apps = Apps(); return [.. Windows().Where(w => PcApps.Owner(apps, w)?.Id == app.Id)]; }
        var windows = Open();
        foreach (var w in windows) PostMessage(w.Handle, 0x10 /* WM_CLOSE */, 0, 0);
        return new CloseResultDto(windows.Count, windows.Count == 0 ? 0 : await GoneAsync(() => Open().Count, CloseWait));
    }

    /** Asks every 200 ms until nothing is left or the time is up. Says how many are left. */
    private static async Task<int> GoneAsync(Func<int> count, TimeSpan wait)
    {
        var until = DateTime.UtcNow + wait;
        int left;
        while ((left = count()) > 0 && DateTime.UtcNow < until) await Task.Delay(200);
        return left;
    }

    /** What Windows sends when someone signs out, to the hidden windows too: that is where tray icons live. */
    private static void SayGoodbye(HashSet<uint> pids)
    {
        var windows = new List<nint>();
        EnumWindows((h, _) => { GetWindowThreadProcessId(h, out var pid); if (pids.Contains(pid)) windows.Add(h); return true; }, 0);
        const nint closeApp = 1; // ENDSESSION_CLOSEAPP
        // Posting would lose the order. The limits keep an app that hangs from holding this up.
        Parallel.ForEach(windows, h =>
        {
            SendMessageTimeout(h, 0x11 /* WM_QUERYENDSESSION */, 0, closeApp, 2 /* SMTO_ABORTIFHUNG */, 500, out var _);
            SendMessageTimeout(h, 0x16 /* WM_ENDSESSION */, 1, closeApp, 2, 1000, out var _);
        });
    }

    private void Kill(PcApp app)
    {
        foreach (var p in Own(app))
        {
            try { p.Kill(); }
            catch (Exception e) { log($"End {app.Name}: {e.Message}"); } // run as administrator, or already gone
            finally { p.Dispose(); }
        }
    }

    private int Count(PcApp app) { var own = Own(app); own.ForEach(p => p.Dispose()); return own.Count; }

    /** The app's processes, matched the way its windows are, so nothing that isn't the app is touched. Never the agent itself. */
    private List<Process> Own(PcApp app)
    {
        var apps = Apps();
        var mine = new List<Process>();
        foreach (var p in Process.GetProcesses())
        {
            var (exe, appId) = p.Id == Environment.ProcessId ? (null, null) : OfProcess((uint)p.Id);
            if (exe != null && PcApps.Owner(apps, new PcWindow(0, "", null, appId, exe))?.Id == app.Id) mine.Add(p);
            else p.Dispose();
        }
        return mine;
    }

    private static List<PcApp> Read()
    {
        var list = new List<PcApp>();
        Exception? failed = null;
        var t = new Thread(() =>
        {
            try
            {
                dynamic shell = Activator.CreateInstance(Type.GetTypeFromProgID("Shell.Application")!)!;
                foreach (var i in shell.NameSpace("shell:AppsFolder").Items())
                {
                    string? Prop(string name) { try { return i.ExtendedProperty(name) as string; } catch { return null; } }
                    if (PcApps.Read((string?)i.Name, (string?)i.Path, Prop("System.Link.TargetParsingPath"), Prop("System.Link.Arguments")) is { } app) list.Add(app);
                }
                try { list.AddRange(WebApps(shell)); } catch { /* the Start menu alone is still worth having */ }
            }
            catch (Exception e) { failed = e; }
        }) { IsBackground = true };
        t.SetApartmentState(ApartmentState.STA);
        t.Start();
        // The caller holds a lock, so a shell that hangs must not hold everyone.
        if (!t.Join(TimeSpan.FromSeconds(10))) throw new TimeoutException("Windows didn't answer");
        if (failed != null) throw failed;
        try
        {
            // A Start menu entry of the same game only knows how to open it, not which programs are its own.
            var games = RiotGames();
            list.RemoveAll(a => a.HasArgs && games.Any(g => g.Name.Equals(a.Name, StringComparison.OrdinalIgnoreCase)));
            list.AddRange(games);
        }
        catch { /* the rest is still worth having */ }
        return [.. list.DistinctBy(a => a.Id).OrderBy(a => a.Name, StringComparer.CurrentCultureIgnoreCase)];
    }

    private static List<PcApp> RiotGames()
    {
        var list = new List<PcApp>();
        foreach (var hive in new[] { RegistryHive.CurrentUser, RegistryHive.LocalMachine })
        foreach (var view in new[] { RegistryView.Registry64, RegistryView.Registry32 })
        {
            using var root = RegistryKey.OpenBaseKey(hive, view);
            using var all = root.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Uninstall");
            foreach (var key in all?.GetSubKeyNames() ?? [])
            {
                if (!key.StartsWith("Riot Game", StringComparison.OrdinalIgnoreCase)) continue;
                using var k = all!.OpenSubKey(key);
                if (PcApps.ReadRiot(k?.GetValue("DisplayName") as string, k?.GetValue("UninstallString") as string, k?.GetValue("InstallLocation") as string) is { } game) list.Add(game);
            }
        }
        return list;
    }

    private static readonly string[] Browsers = [@"Google\Chrome", @"Microsoft\Edge", @"BraveSoftware\Brave-Browser", "Vivaldi", @"CocCoc\Browser", "Chromium"];

    /** Each browser profile keeps the shortcuts of its web apps, also when they were taken out of the Start menu. */
    private static List<PcApp> WebApps(dynamic shell)
    {
        var list = new List<PcApp>();
        var home = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        foreach (var root in Browsers.Select(b => Path.Combine(home, b, "User Data")).Where(Directory.Exists))
        foreach (var web in Directory.GetDirectories(root).Select(p => Path.Combine(p, "Web Applications")).Where(Directory.Exists))
        foreach (var dir in Directory.GetDirectories(web, "_crx_*"))
        foreach (var file in Directory.GetFiles(dir, "*.lnk"))
        {
            dynamic? i = shell.NameSpace(dir)?.ParseName(Path.GetFileName(file));
            string? Prop(string name) { try { return i?.ExtendedProperty(name) as string; } catch { return null; } }
            if (PcApps.ReadWeb(Path.GetFileNameWithoutExtension(file), Prop("System.AppUserModel.ID"), Prop("System.Link.TargetParsingPath"), Prop("System.Link.Arguments"), file) is { } app) list.Add(app);
        }
        return list;
    }

    /** Windows that show on the taskbar, except the agent's own. */
    private static List<PcWindow> Windows()
    {
        var list = new List<PcWindow>();
        EnumWindows((h, _) =>
        {
            if (!IsWindowVisible(h) || GetWindowTextLength(h) == 0) return true;
            var ex = (long)GetWindowLongPtr(h, -20 /* GWL_EXSTYLE */);
            var onTaskbar = (ex & 0x40000 /* WS_EX_APPWINDOW */) != 0;
            if (!onTaskbar && (GetWindow(h, 4 /* GW_OWNER */) != 0 || (ex & 0x80 /* WS_EX_TOOLWINDOW */) != 0)) return true;
            var name = new StringBuilder(256);
            GetClassName(h, name, name.Capacity);
            var cls = name.ToString();
            // A Store app put to sleep keeps a hidden frame. Other hidden windows may only be on another desktop.
            if (DwmGetWindowAttribute(h, 14 /* DWMWA_CLOAKED */, out var cloaked, 4) == 0 && cloaked != 0 && (cls == "ApplicationFrameWindow" || (cloaked & 1) != 0)) return true;
            GetWindowThreadProcessId(h, out var pid);
            if (pid == Environment.ProcessId) return true;
            var (exe, appId) = OfProcess(pid);
            list.Add(new PcWindow(h, cls, OfWindow(h), appId, exe, pid));
            return true;
        }, 0);
        return list;
    }

    private static (string? Exe, string? AppId) OfProcess(uint pid)
    {
        var p = OpenProcess(0x1000 /* PROCESS_QUERY_LIMITED_INFORMATION */, false, pid);
        if (p == 0) return (null, null);
        try
        {
            var path = new StringBuilder(1024);
            var len = path.Capacity;
            var exe = QueryFullProcessImageName(p, 0, path, ref len) ? path.ToString() : null;
            var id = new StringBuilder(256);
            var idLen = id.Capacity;
            return (exe, GetApplicationUserModelId(p, ref idLen, id) == 0 ? id.ToString() : null);
        }
        finally { CloseHandle(p); }
    }

    private static string? OfWindow(nint h)
    {
        var iid = typeof(IPropertyStore).GUID;
        if (SHGetPropertyStoreForWindow(h, ref iid, out var store) != 0) return null;
        try
        {
            var key = new PROPERTYKEY { fmtid = new Guid("9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3"), pid = 5 }; // PKEY_AppUserModel_ID
            if (store.GetValue(ref key, out var v) != 0) return null;
            try { return v.vt == 31 /* VT_LPWSTR */ ? Marshal.PtrToStringUni(v.pointerValue) : null; }
            finally { PropVariantClear(ref v); }
        }
        finally { Marshal.ReleaseComObject(store); }
    }
}
