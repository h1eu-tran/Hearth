using System.Text.Json;
using System.Text.Json.Serialization;

namespace Hearth.Agent.Core;

// Wire contract shared with the tablet (hearth-app/integrations/.../AgentClient.kt). Keep both sides in step.

public sealed record HealthDto(bool Ok, string Name, string Version);
public sealed record PairRequestDto(string Code, string DeviceName);
public sealed record PairResponseDto(string Token, string Name);
public sealed record LaunchItemDto(string Id, string Name, string Kind = "app");
public sealed record InfoDto(string Hostname, string Os, string Version, bool ScreenPreview, IReadOnlyList<LaunchItemDto> Launch);
public sealed record StatsDto(
    float Cpu, float? CpuTemp, float? Gpu, float? GpuTemp,
    float RamUsedGb, float RamTotalGb, float? DiskPercent,
    float NetDownKbps, float NetUpKbps, long UptimeSec, IReadOnlyList<DiskDto>? Disks = null);
/** All drives of one [Kind] together: "ssd", "hdd" or "other". */
public sealed record DiskDto(string Kind, double TotalGb, double FreeGb);
/** [Device] is the name of the one in use, [Devices] all that can be picked. Only what plays sound, no microphones. */
public sealed record AudioDto(int Volume, bool Muted, string? Device, string? DeviceId = null, IReadOnlyList<AudioDeviceDto>? Devices = null);
public sealed record AudioDeviceDto(string Id, string Name);
public sealed record AudioSetDto(int? Volume, bool? Muted, string? DeviceId = null);
/** [Art] names the cover picture, from GET /v1/media/art, and changes with it. Null when the player gives none. */
public sealed record MediaDto(string Title, string? Artist, string? App, bool Playing, int? PositionSec, int? DurationSec, string? Art = null);
public sealed record PowerDto(string Action, int DelaySec = 0);
public sealed record TimerSetDto(int InSec);
/** [InSec] counts from now, so the clocks of the PC and the tablet need not agree. Null when no timer is set. */
public sealed record TimerDto(int? InSec);
public sealed record CmdDto(string Cmd);
public sealed record LaunchDto(string Id);
/** [Name] finds the app again after an update gave it another id. */
public sealed record AppRefDto(string Id, string? Name = null);
public sealed record AppDto(string Id, string Name, bool Running, bool Web = false);
public sealed record RunningAppsDto(IReadOnlyList<AppRefDto> Running);
/** How many windows were asked to close, and how many are still there a few seconds later. */
public sealed record CloseResultDto(int Asked, int StillOpen);
public sealed record LinkDto(string? Url);
public sealed record TextDto(string Text);
/** With [Apps], program names such as "Photoshop.exe", the keys are only sent while one of them is in front. */
public sealed record KeysDto(string Combo, IReadOnlyList<string>? Apps = null, int Times = 1);
/** A place in the window in front, from 0,0 at its top left to 1,1. It stays right when the window moves. */
public sealed record SpotDto(float X, float Y);
/** Where the mouse is now, and in which program's window. */
public sealed record PointerDto(string Process, float X, float Y);
/** [Process] is the file name of the program. [Locked] when it has more rights than the agent, so no key gets through. */
public sealed record ForegroundDto(string App, string Process, bool Locked = false);
public sealed record PeerDto(string Name, string Ip, string? Os, bool Online, bool Self = false, string? LastSeen = null);
public sealed record TailscaleDto(bool Running, IReadOnlyList<PeerDto> Peers);
public sealed record ErrorDto(ErrorBody Error);
public sealed record ErrorBody(string Code, string Message);

public static class Wire
{
    public static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web)
    {
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };

    /** A WebSocket event: the payload's fields plus "t" naming the event. */
    public static string Event(string type, object? payload = null)
    {
        var node = payload is null ? new System.Text.Json.Nodes.JsonObject() : JsonSerializer.SerializeToNode(payload, Json)!.AsObject();
        node["t"] = type;
        return node.ToJsonString(Json);
    }
}

public static class PowerActions
{
    public static readonly string[] All = ["shutdown", "restart", "sleep", "hibernate", "lock", "logoff", "monitor_off"];
}

public static class MediaCommands
{
    public static readonly string[] All = ["play_pause", "next", "prev", "stop"];
}
