using System.Text.Json;

namespace Hearth.Agent.Core;

/** Settings kept in %APPDATA%\Hearth\agent.json. Paired tablets are stored as SHA-256 hashes of their tokens. */
public sealed class AgentSettings
{
    public int Port { get; set; } = 7710;
    public bool AllowScreenPreview { get; set; }
    public bool AllowPower { get; set; } = true;
    public bool AllowInput { get; set; } = true;
    /** Lets the tablet see the Start menu's apps, and open and close them. */
    public bool AllowApps { get; set; } = true;

    /** Answers the old ESP8266 sketch on UDP 49999 (PING_PC_STATUS / SHUTDOWN_PC_NOW). Off by default: that protocol has no password. */
    public bool LegacyEspListener { get; set; }
    public int LegacyEspPort { get; set; } = 49999;

    /** Looks for a newer version now and then, and says so. Installing always waits for a click. */
    public bool CheckUpdates { get; set; } = true;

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

    /**
     * Defaults when there is no file yet. Throws when the file is there but can't be read: carrying on with defaults
     * would turn switched-off controls back on, and the next save would erase the paired tablets.
     */
    public static AgentSettings Load(string path) => File.Exists(path) ? Read(path) : new();

    private static AgentSettings Read(string path) =>
        JsonSerializer.Deserialize<AgentSettings>(File.ReadAllText(path), Wire.Json) ?? throw new JsonException("The file is empty.");

    /** Reads only the MQTT part again, after it was edited by hand. Throws when the file can't be read. */
    public static MqttSettings ReadMqtt(string path) => Read(path).Mqtt ?? new();

    /**
     * Saves, but takes the MQTT part from the file: it is only edited there, so a password typed a moment ago must stay.
     * A file with a typing mistake in it is left alone, and the answer is false.
     */
    public bool SaveKeepingMqtt(string path)
    {
        if (File.Exists(path))
        {
            try { Mqtt = ReadMqtt(path); }
            catch (Exception e) when (IsUnreadable(e)) { return false; }
        }
        Save(path);
        return true;
    }

    public static bool IsUnreadable(Exception e) => e is JsonException or IOException or UnauthorizedAccessException;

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
    public string Host { get; set; } = "";
    public int Port { get; set; } = 1883;
    public string User { get; set; } = "mqtt-agent";
    public string Password { get; set; } = "";
    public string DiscoveryPrefix { get; set; } = "homeassistant";
    public int IntervalSec { get; set; } = 30;

    [System.Text.Json.Serialization.JsonIgnore]
    public bool IsSetUp => !string.IsNullOrWhiteSpace(Host) && !string.IsNullOrEmpty(Password);
}

public sealed record PairedDevice(string Name, string TokenSha256, DateTimeOffset PairedAt);
