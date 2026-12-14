using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text;
using Hearth.Agent.Core;
using static Hearth.Agent.Native;

namespace Hearth.Agent;

/** The apps of the Start menu, which of them have a window open, and opening or closing one. */
internal sealed class AppCatalog(Action<string> log)
{
    private static readonly TimeSpan Fresh = TimeSpan.FromMinutes(10);
    /** Long enough for an app to save and go, short enough that a scene doesn't hang on one that asks a question. */
    private static readonly TimeSpan CloseWait = TimeSpan.FromSeconds(4);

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
        using var p = Process.Start(new ProcessStartInfo($@"shell:AppsFolder\{app.Path}") { UseShellExecute = true });
    }

    /** Asks the app's windows to close, the way its X button does. Nothing is ever killed, so an app can still ask to save. */
    public async Task<CloseResultDto> CloseAsync(PcApp app)
    {
        HashSet<nint> Own() { var apps = Apps(); return [.. Windows().Where(w => PcApps.Owner(apps, w)?.Id == app.Id).Select(w => w.Handle)]; }
        var asked = Own();
        foreach (var h in asked) PostMessage(h, 0x0010 /* WM_CLOSE */, 0, 0);
        var until = DateTime.UtcNow + CloseWait;
        var left = asked.Count;
        while (left > 0 && DateTime.UtcNow < until)
        {
            await Task.Delay(200);
            left = Own().Count;
        }
        return new CloseResultDto(asked.Count, left);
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
            }
            catch (Exception e) { failed = e; }
        }) { IsBackground = true };
        t.SetApartmentState(ApartmentState.STA);
        t.Start();
        // The caller holds a lock, so a shell that hangs must not hold everyone.
        if (!t.Join(TimeSpan.FromSeconds(10))) throw new TimeoutException("Windows didn't answer");
        if (failed != null) throw failed;
        return [.. list.DistinctBy(a => a.Id).OrderBy(a => a.Name, StringComparer.CurrentCultureIgnoreCase)];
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
            list.Add(new PcWindow(h, cls, OfWindow(h), appId, exe));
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
