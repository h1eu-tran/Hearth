package dev.hearth.model

import kotlinx.serialization.Serializable

// Runtime state. Lives in memory only; nothing here is written to the config file.

enum class Link { CONNECTED, CONNECTING, OFFLINE, NOT_SET_UP }

enum class Route { LAN, TAILSCALE, NONE }

enum class PcPower { OFF, BOOTING, ON, SHUTTING_DOWN, SLEEPING, UNKNOWN }

enum class StepStatus { PENDING, RUNNING, DONE, FAILED, SKIPPED, CANCELLED }

data class BootStep(val label: String, val status: StepStatus, val detail: String? = null)

data class PcStats(
    val cpuPercent: Float,
    val cpuTempC: Float?,
    val gpuPercent: Float?,
    val gpuTempC: Float?,
    val ramUsedGb: Float,
    val ramTotalGb: Float,
    val diskPercent: Float?,
    val netDownKbps: Float,
    val netUpKbps: Float,
    val uptimeSec: Long,
)

data class AudioState(val volume: Int = 0, val muted: Boolean = false, val device: String? = null)

data class MediaState(
    val title: String,
    val artist: String?,
    val app: String?,
    val playing: Boolean,
    val positionSec: Int? = null,
    val durationSec: Int? = null,
)

data class PcState(
    val power: PcPower = PcPower.UNKNOWN,
    val agent: Link = Link.NOT_SET_UP,
    val route: Route = Route.NONE,
    val hostname: String? = null,
    val stats: PcStats? = null,
    val cpuHistory: List<Float> = emptyList(),
    val gpuHistory: List<Float> = emptyList(),
    val audio: AudioState = AudioState(),
    val media: MediaState? = null,
    val foreground: String? = null,
    val bootSteps: List<BootStep> = emptyList(),
    val powerDrawW: Int? = null,
    val lastSeenMs: Long? = null,
    val screenPreviewAllowed: Boolean = false,
) {
    val isOn get() = power == PcPower.ON
}

data class DeviceState(
    val id: String,
    val available: Boolean = true,
    val on: Boolean = false,
    val brightness: Int? = null,
    val colorRgb: Int? = null,
    val colorTempK: Int? = null,
    val effect: String? = null,
    val effects: List<String> = emptyList(),
    val speed: Int? = null,
    val mode: String? = null,
    val modes: List<String> = emptyList(),
    val targetTempC: Double? = null,
    val currentTempC: Double? = null,
    val humidity: Int? = null,
    val pm25: Int? = null,
    val powerW: Double? = null,
    val personDetected: Boolean = false,
    val snapshotUrl: String? = null,
    val lastChangedMs: Long = 0,
)

enum class AlertLevel { INFO, WARN, ERROR }

@Serializable
data class Alert(
    val id: String,
    val title: String,
    val detail: String? = null,
    val level: AlertLevel = AlertLevel.INFO,
    val atMs: Long,
    val read: Boolean = false,
    val source: String? = null,
)

enum class Health { UP, DEGRADED, DOWN, UNKNOWN }

data class ServiceStatus(
    val id: String,
    val health: Health,
    val latencyMs: Int? = null,
    val detail: String? = null,
    val checkedMs: Long = 0,
)

data class MonitorStatus(
    val id: String,
    val health: Health,
    val latencyMs: Int? = null,
    val failStreak: Int = 0,
    /** Last checks, oldest first. True means up. */
    val history: List<Boolean> = emptyList(),
    val uptimePercent: Float? = null,
)

data class Peer(val name: String, val ip: String, val os: String?, val online: Boolean, val self: Boolean = false, val lastSeen: String? = null)

data class LanDevice(val name: String, val ip: String, val mac: String?, val online: Boolean)

data class NetState(
    val internet: Health = Health.UNKNOWN,
    val latencyMs: Int? = null,
    val latencyHistory: List<Int> = emptyList(),
    val tailscale: Link = Link.NOT_SET_UP,
    val atHome: Boolean = true,
    val wifiName: String? = null,
    val publicIp: String? = null,
    val peers: List<Peer> = emptyList(),
    val lan: List<LanDevice> = emptyList(),
    val services: Map<String, ServiceStatus> = emptyMap(),
    val monitors: Map<String, MonitorStatus> = emptyMap(),
    val lastSpeed: SpeedResult? = null,
)

data class SpeedResult(val downMbps: Double, val upMbps: Double?, val pingMs: Int?, val atMs: Long)

sealed interface SpeedProgress {
    data class Running(val phase: String, val mbps: Double, val fraction: Float) : SpeedProgress
    data class Done(val result: SpeedResult) : SpeedProgress
    data class Failed(val message: String) : SpeedProgress
}

data class Weather(val tempC: Int, val code: Int, val label: String, val highC: Int?, val lowC: Int?)

data class ActionResult(
    val ok: Boolean,
    val status: Int?,
    val durationMs: Long,
    val message: String,
    val bodyPreview: String? = null,
)

data class SceneRunState(
    val runId: String,
    val sceneId: String,
    val sceneName: String,
    val steps: List<StepRun>,
    val finished: Boolean = false,
    val cancelled: Boolean = false,
    val startedMs: Long,
) {
    val doneCount get() = steps.count { it.status == StepStatus.DONE || it.status == StepStatus.SKIPPED }
    val failed get() = steps.any { it.status == StepStatus.FAILED }
}

data class StepRun(val label: String, val status: StepStatus, val detail: String? = null)

data class ActivityEntry(val text: String, val atMs: Long, val icon: String = "activity")
