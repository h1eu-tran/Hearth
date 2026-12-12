using System.Text.Json;

namespace Hearth.Agent.Core;

/** Settings kept in %APPDATA%\Hearth\agent.json. Paired tablets are stored as SHA-256 hashes of their tokens. */
public sealed class AgentSettings
{
    public int Port { get; set; } = 7710;
    public bool AllowScreenPreview { get; set; }
    public bool AllowPower { get; set; } = true;
    public bool AllowInput { get; set; } = true;

    /** Answers the old ESP8266 sketch on UDP 49999 (PING_PC_STATUS / SHUTDOWN_PC_NOW). Off by default: that protocol has no password. */
    public bool LegacyEspListener { get; set; }
    public int LegacyEspPort { get; set; } = 49999;

    public string? TailscaleHost { get; set; }
    public List<PairedDevice> Devices { get; set; } = [];
    public List<LaunchItem> Launch { get; set; } =
    [
        new("browser", "Trình duyệt", "https://www.google.com", "url"),
        new("explorer", "File Explorer", "explorer.exe"),
        new("terminal", "Terminal", "wt.exe"),
        new("taskmgr", "Task Manager", "taskmgr.exe"),
    ];

    public static AgentSettings Load(string path)
    {
        try
        {
            if (File.Exists(path)) return JsonSerializer.Deserialize<AgentSettings>(File.ReadAllText(path), Wire.Json) ?? new();
        }
        catch (Exception) { /* fall back to defaults, the broken file is kept as .bak below */ try { File.Copy(path, path + ".bak", true); } catch { } }
        return new AgentSettings();
    }

    public void Save(string path)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var tmp = path + ".tmp";
        File.WriteAllText(tmp, JsonSerializer.Serialize(this, new JsonSerializerOptions(Wire.Json) { WriteIndented = true }));
        File.Move(tmp, path, true);
    }
}

public sealed record PairedDevice(string Name, string TokenSha256, DateTimeOffset PairedAt);
