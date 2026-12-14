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

    /** Home Assistant over MQTT. Off until a password is typed into agent.json. */
    public MqttSettings Mqtt { get; set; } = new();

    /** Starting with Windows was switched on once for MQTT. After that the tray menu decides. */
    public bool StartWithWindowsSet { get; set; }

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

    /** Reads only the MQTT part again, after it was edited by hand. Throws when the file isn't valid JSON. */
    public static MqttSettings ReadMqtt(string path) =>
        JsonSerializer.Deserialize<AgentSettings>(File.ReadAllText(path), Wire.Json)?.Mqtt ?? new();

    /** Saves, but takes the MQTT part from the file: it is only edited there, so a password typed a moment ago must stay. */
    public void SaveKeepingMqtt(string path)
    {
        if (File.Exists(path))
        {
            try { Mqtt = ReadMqtt(path); }
            catch (JsonException) { File.Copy(path, path + ".bak", true); }
        }
        Save(path);
    }

    public void Save(string path)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var tmp = path + ".tmp";
        File.WriteAllText(tmp, JsonSerializer.Serialize(this, new JsonSerializerOptions(Wire.Json) { WriteIndented = true }));
        File.Move(tmp, path, true);
    }
}

/** The password is only ever kept in agent.json on this PC. It is never logged. */
public sealed class MqttSettings
{
    public string Host { get; set; } = "192.168.1.199";
    public int Port { get; set; } = 1883;
    public string User { get; set; } = "mqtt-agent";
    public string Password { get; set; } = "";
    public string DiscoveryPrefix { get; set; } = "homeassistant";
    public int IntervalSec { get; set; } = 30;

    [System.Text.Json.Serialization.JsonIgnore]
    public bool IsSetUp => !string.IsNullOrWhiteSpace(Host) && !string.IsNullOrEmpty(Password);
}

public sealed record PairedDevice(string Name, string TokenSha256, DateTimeOffset PairedAt);
