using System.Globalization;
using System.Text.Json.Nodes;

namespace Hearth.Agent.Core;

/** The topics and messages that make this PC one device in Home Assistant. Pure, so it is easy to test. */
public sealed class HaDiscovery(string hostname, string os, string version, string prefix = "homeassistant")
{
    /** What a button sends (also the agent's power action) and how long the PC waits before doing it. */
    public sealed record Button(string Press, string Name, string Icon, int DelaySec);

    public static readonly Button[] Buttons =
    [
        new("lock", "Khóa máy", "mdi:lock", 0),
        new("sleep", "Ngủ", "mdi:power-sleep", 2),
        new("restart", "Khởi động lại", "mdi:restart", 5),
        new("shutdown", "Tắt máy", "mdi:power", 5),
    ];

    public string Id { get; } = "hearth_" + Slug(hostname);
    public string StatusTopic => $"hearth/{Id}/status";
    public string StateTopic => $"hearth/{Id}/state";
    public string CommandTopic => $"hearth/{Id}/command";

    public const string Online = "online";
    public const string Offline = "offline";

    public static string Slug(string name)
    {
        var s = new string(name.ToLowerInvariant().Select(c => char.IsAsciiLetterOrDigit(c) ? c : '_').ToArray()).Trim('_');
        return s.Length == 0 ? "pc" : s;
    }

    /** One retained message per sensor and button. */
    public IReadOnlyList<(string Topic, string Payload)> Configs(IReadOnlyList<DriveDto> drives)
    {
        var list = new List<(string, string)>
        {
            Sensor("cpu", "CPU", "%", "mdi:cpu-64-bit"),
            Sensor("ram", "RAM", "%", "mdi:memory"),
            Sensor("uptime", "Thời gian đã bật", "h", "mdi:timer-outline", deviceClass: "duration"),
        };
        foreach (var d in drives)
        {
            var key = DriveKey(d);
            list.Add(Sensor(key + "_used", $"Ổ {d.Letter} đã dùng", "%", "mdi:harddisk"));
            list.Add(Sensor(key + "_free", $"Ổ {d.Letter} còn trống", "GB", "mdi:harddisk", deviceClass: "data_size"));
        }
        foreach (var b in Buttons)
        {
            var o = Common(b.Press, b.Name, b.Icon);
            o["command_topic"] = CommandTopic;
            o["payload_press"] = b.Press;
            o["qos"] = 1;
            if (b.Press == "restart") o["device_class"] = "restart";
            list.Add(($"{prefix}/button/{Id}/{b.Press}/config", o.ToJsonString()));
        }
        return list;
    }

    public static string State(StatsDto s, IReadOnlyList<DriveDto> drives)
    {
        var o = new JsonObject
        {
            ["cpu"] = Math.Round((double)s.Cpu, 1),
            ["ram"] = s.RamTotalGb > 0 ? Math.Round(100.0 * s.RamUsedGb / s.RamTotalGb, 1) : 0.0,
            ["uptime"] = Math.Round(s.UptimeSec / 3600.0, 2),
        };
        foreach (var d in drives.Where(d => d.TotalGb > 0))
        {
            o[DriveKey(d) + "_used"] = Math.Round(100 * (d.TotalGb - d.FreeGb) / d.TotalGb, 1);
            o[DriveKey(d) + "_free"] = Math.Round(d.FreeGb, 1);
        }
        return o.ToJsonString();
    }

    private static string DriveKey(DriveDto d) => "disk_" + d.Letter.ToLower(CultureInfo.InvariantCulture);

    private (string, string) Sensor(string key, string name, string unit, string icon, string? deviceClass = null)
    {
        var o = Common(key, name, icon);
        o["state_topic"] = StateTopic;
        o["value_template"] = "{{ value_json." + key + " }}";
        o["unit_of_measurement"] = unit;
        o["state_class"] = "measurement";
        if (deviceClass != null) o["device_class"] = deviceClass;
        return ($"{prefix}/sensor/{Id}/{key}/config", o.ToJsonString());
    }

    private JsonObject Common(string key, string name, string icon) => new()
    {
        ["name"] = name,
        ["unique_id"] = $"{Id}_{key}",
        ["icon"] = icon,
        ["availability_topic"] = StatusTopic,
        ["payload_available"] = Online,
        ["payload_not_available"] = Offline,
        ["device"] = new JsonObject
        {
            ["identifiers"] = new JsonArray(JsonValue.Create(Id)),
            ["name"] = hostname,
            ["manufacturer"] = "Hearth",
            ["model"] = os,
            ["sw_version"] = version,
        },
        ["origin"] = new JsonObject { ["name"] = "Hearth Agent", ["sw_version"] = version },
    };
}
