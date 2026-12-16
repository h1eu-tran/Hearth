using Hearth.Agent.Core;

namespace Hearth.Agent;

internal static class Program
{
    public static string AppData => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Hearth");
    public static string SettingsPath => Path.Combine(AppData, "agent.json");
    public static string LogPath => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Hearth", "agent.log");

    private static readonly Lock LogLock = new();

    public static void Log(string line)
    {
        try
        {
            lock (LogLock)
            {
                Directory.CreateDirectory(Path.GetDirectoryName(LogPath)!);
                var info = new FileInfo(LogPath);
                if (info.Exists && info.Length > 2_000_000) File.Move(LogPath, LogPath + ".old", true);
                File.AppendAllText(LogPath, $"{DateTime.Now:yyyy-MM-dd HH:mm:ss} {line}{Environment.NewLine}");
            }
        }
        catch { }
    }

    [STAThread]
    private static void Main(string[] args)
    {
        if (args is ["--install", var target, var pid, var started] && int.TryParse(pid, out var oldPid))
        {
            try { SelfUpdate.Install(target, oldPid, started); }
            catch (Exception e) { Log($"Update failed: {e}"); }
            return;
        }
        using var mutex = new Mutex(true, @"Local\HearthAgent", out var first);
        if (!first)
        {
            MessageBox.Show("Hearth Agent đang chạy rồi. Tìm biểu tượng ở khay hệ thống (góc phải thanh Taskbar).", "Hearth Agent");
            return;
        }
        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        Application.ThreadException += (_, e) => Log($"UI error: {e.Exception}");
        AppDomain.CurrentDomain.UnhandledException += (_, e) => Log($"Fatal: {e.ExceptionObject}");

        AgentSettings settings;
        try { settings = AgentSettings.Load(SettingsPath); }
        catch (Exception e) when (AgentSettings.IsUnreadable(e))
        {
            Log($"agent.json can't be read: {e.GetType().Name}");
            MessageBox.Show($"Không đọc được file cài đặt:\n{SettingsPath}\n\nKiểm tra dấu phẩy và dấu ngoặc kép, lưu lại rồi mở Hearth Agent lần nữa. File chưa bị thay đổi.", "Hearth Agent");
            return;
        }
        void Save()
        {
            bool saved;
            lock (settings) saved = settings.SaveKeepingMqtt(SettingsPath);
            if (saved) return;
            Log("agent.json can't be read, so this change was not saved");
            // Not on this thread: a tablet that is pairing may be waiting for it.
            _ = Task.Run(() => MessageBox.Show("Chưa lưu được thay đổi vì agent.json đang có lỗi. Sửa dấu phẩy và dấu ngoặc kép trong file đó rồi làm lại thay đổi này.", "Hearth Agent"));
        }
        // Written out once so the new MQTT part is there to be filled in.
        if (!File.Exists(SettingsPath) || !File.ReadAllText(SettingsPath).Contains("\"mqtt\"")) Save();

        using var tray = new TrayApp(settings, Save, showPairing: args.Contains("--pair") || (settings.Devices.Count == 0 && !args.Contains("--background")),
            updated: Array.IndexOf(args, "--updated") is >= 0 and var i && i + 1 < args.Length ? args[i + 1] : null, updateFailed: args.Contains("--update-failed"));
        Application.Run(tray);
    }
}
