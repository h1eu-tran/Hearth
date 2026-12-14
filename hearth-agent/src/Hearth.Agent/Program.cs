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

        var settings = AgentSettings.Load(SettingsPath);
        void Save() { lock (settings) settings.SaveKeepingMqtt(SettingsPath); }
        // Written out once so the new MQTT part is there to be filled in.
        if (!File.Exists(SettingsPath) || !File.ReadAllText(SettingsPath).Contains("\"mqtt\"")) Save();

        using var tray = new TrayApp(settings, Save, showPairing: args.Contains("--pair") || (settings.Devices.Count == 0 && !args.Contains("--background")));
        Application.Run(tray);
    }
}
