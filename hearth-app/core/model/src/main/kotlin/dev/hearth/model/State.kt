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
    /** Empty from an older agent, which only tells [diskPercent] of the Windows drive. */
    val disks: List<PcDisk> = emptyList(),
)

/** All drives of one kind together. [kind] is "ssd", "hdd" or "other". */
data class PcDisk(val kind: String, val usedGb: Float, val totalGb: Float) {
    val percent get() = usedGb / totalGb.coerceAtLeast(1f) * 100f
}

data class AudioState(
    val volume: Int = 0, val muted: Boolean = false,
    /** Windows' name of the device in use. */
    val device: String? = null,
    val deviceId: String? = null,
    /** Everything plugged in that plays sound. Empty from an older agent, which can't switch. */
    val devices: List<PcAudioDevice> = emptyList(),
)

data class PcAudioDevice(val id: String, val name: String)

data class MediaState(
    val title: String,
    val artist: String?,
    val app: String?,
    val playing: Boolean,
    val positionSec: Int? = null,
    val durationSec: Int? = null,
    /** When [positionSec] was read, in epoch ms. Set, the position counts on by itself while [playing]; null, it is kept up to date by whoever reports it. */
    val positionAtMs: Long? = null,
    /** Names the cover picture and changes with it; null when the player gives none. */
    val artKey: String? = null,
) {
    /** Where playback is at [nowMs]: the reported position plus the time since, while playing, up to the end. */
    fun positionAt(nowMs: Long): Int? {
        val pos = positionSec ?: return null
        val at = positionAtMs
        if (!playing || at == null) return pos
        val live = pos + ((nowMs - at).coerceAtLeast(0) / 1000).toInt()
        return durationSec?.let { minOf(live, it) } ?: live
    }
}

/** An app of the PC's Start menu. */
data class PcApp(val id: String, val name: String, val running: Boolean = false, /** Installed from a browser. */ val web: Boolean = false)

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
    /** File name of the program in front, such as "Photoshop.exe". Null when there is none, or the agent is too old to say. */
    val foregroundProcess: String? = null,
    /** It runs with more rights than the agent, so Windows lets no key through. */
    val foregroundLocked: Boolean = false,
    /** The size of its window, such as "1920x1080". */
    val foregroundSize: String? = null,
    val bootSteps: List<BootStep> = emptyList(),
    val powerDrawW: Int? = null,
    val lastSeenMs: Long? = null,
    val screenPreviewAllowed: Boolean = false,
    /** When the PC turns itself off, while a timer is set on it. */
    val shutdownAtMs: Long? = null,
    /** The apps with a window open. Null while the agent isn't connected or doesn't say. */
    val openApps: List<PcApp>? = null,
) {
    val isOn get() = power == PcPower.ON
    /** It names the app in front but not the program. */
    val agentIsOld get() = foreground != null && foregroundProcess == null
}

/** The tablet's own battery. */
data class Battery(val percent: Int, val charging: Boolean)

/**
 * A phone with the Home Assistant app. Its address, Wi-Fi name, SIM and health figures are left out on purpose: the tablet hangs where guests can read it.
 * [place] is "home", "not_home" or the name of a zone.
 */
data class PhoneState(
    val place: String? = null,
    val battery: Int? = null,
    val charging: Boolean = false,
    val focus: Boolean? = null,
    /** Today's, as long as [walkedAtMs] is today: the phone starts over at midnight but only says so once it's carried around. */
    val steps: Int? = null,
    val distanceM: Int? = null,
    val walkedAtMs: Long = 0,
    val storageFreePercent: Int? = null,
    val heardAtMs: Long = 0,
)

/** An automation that lives and runs in Home Assistant. The tablet only shows it, and turns it on or off or runs it there. */
data class HaAutomation(
    val id: String, val name: String, val enabled: Boolean,
    /** False while it can't be reached, or when Home Assistant couldn't load it. */
    val available: Boolean = true,
    val lastRunMs: Long? = null,
)

/** An entity of Home Assistant, for automations and steps that need no tile. */
data class HomeThing(val id: String, val name: String, val state: String, val unit: String? = null) {
    val domain get() = id.substringBefore('.')
    /** Things that are run rather than read. Locks, alarms and the like are left out on purpose. */
    val runnable get() = domain in RUNNABLE
    val number get() = state.toDoubleOrNull()

    companion object {
        val RUNNABLE = setOf("script", "scene", "automation", "button", "input_button", "input_boolean", "notify")
    }
}

data class Pressed(val label: String, val atMs: Long)

data class DeviceState(
    val id: String,
    val available: Boolean = true,
    val on: Boolean = false,
    /** [on] is a guess: the device hasn't said so yet, so nothing may run because of it. */
    val unsure: Boolean = false,
    val brightness: Int? = null,
    /** What the light can do. A wall switch can only turn it on and off. */
    val dimmable: Boolean = true,
    val hasWhite: Boolean = true,
    val hasColor: Boolean = true,
    val colorRgb: Int? = null,
    val colorTempK: Int? = null,
    val effect: String? = null,
    val effects: List<String> = emptyList(),
    /** Percent, the way Home Assistant counts. Show [level] instead when the fan has numbered speeds. */
    val speed: Int? = null,
    /** How many numbered speeds the fan has. Null when it is smooth from 1 to 100%. */
    val speedLevels: Int? = null,
    val oscillating: Boolean? = null,
    val mode: String? = null,
    val modes: List<String> = emptyList(),
    /** An AC's presets (Eco, Sleep) and fan speeds, by the names Home Assistant uses. Both come on top of [mode]. */
    val preset: String? = null,
    val presets: List<String> = emptyList(),
    val fanMode: String? = null,
    val fanModes: List<String> = emptyList(),
    /** The last button sent from an AC's old remote, such as a timer. The AC itself never reports it. */
    val lastPress: Pressed? = null,
    val targetTempC: Double? = null,
    val currentTempC: Double? = null,
    val humidity: Int? = null,
    val pm25: Int? = null,
    val powerW: Double? = null,
    val personDetected: Boolean = false,
    val snapshotUrl: String? = null,
    val lastChangedMs: Long = 0,
    /** Everything else the device measures, from the other Home Assistant entities of the same device. */
    val readings: List<Reading> = emptyList(),
    val phone: PhoneState? = null,
    /** Everything else that can be changed on it: a lock, a lamp, the screen. */
    val controls: List<DeviceControl> = emptyList(),
) {
    /** The fan's speed number, or null when it has none. */
    val level: Int? get() = speedLevels?.let { n -> speed?.let { FanLevels.level(it, n) } }
    fun reading(kind: ReadingKind): Reading? = readings.firstOrNull { it.kind == kind }

    /** The lamps of a wall switch that has several. */
    val channels: List<DeviceControl> get() = controls.filter { it.kind == ControlKind.CHANNEL }.map { if (available) it else it.copy(available = false) }

    /** Switched as a whole, which takes every lamp along. */
    fun withPower(to: Boolean) = copy(on = to, controls = controls.map { if (it.kind == ControlKind.CHANNEL) it.copy(value = if (to) "on" else "off") else it })

    /** One control changed. A switch with several lamps is on while any of them is. */
    fun withControl(entityId: String, value: String): DeviceState {
        val next = copy(controls = controls.map { if (it.entityId == entityId && it.kind != ControlKind.BUTTON) it.copy(value = value) else it })
        return if (next.channels.isEmpty()) next else next.copy(on = next.channels.any { it.on })
    }
}

enum class ReadingKind { PM25, PM10, AIR_QUALITY, TEMPERATURE, HUMIDITY, CO2, TVOC, FILTER_LIFE, FILTER_DAYS, FILTER_USED, POWER, FAULT }

data class Reading(val kind: ReadingKind, val value: String, val unit: String? = null) {
    val number: Double? get() = value.toDoubleOrNull()
}

/** CHANNEL is one lamp of a wall switch that has several. It goes by the name its owner gave it. */
enum class ControlKind { SWITCH, LIGHT, SELECT, NUMBER, BUTTON, CHANNEL }

/** One extra thing that can be changed on a device. [value] is "on" or "off", a choice, or a number. */
data class DeviceControl(
    val entityId: String,
    val name: String,
    val kind: ControlKind,
    val value: String? = null,
    val options: List<String> = emptyList(),
    val min: Double = 0.0,
    val max: Double = 100.0,
    val step: Double = 1.0,
    val unit: String? = null,
    val available: Boolean = true,
    /** What to call each of [options], when their own names say nothing. */
    val labels: List<String> = emptyList(),
    /** The switch that has to be on for this choice to do anything. The two are shown as one. */
    val gate: String? = null,
) {
    val on get() = value == "on"
}

/**
 * Turns a fan's numbered speeds into Home Assistant's percent and back. Rounding down matches how HA itself
 * reports a speed, so number 3 of 8 is 37% in both directions.
 */
object FanLevels {
    fun percent(level: Int, count: Int): Int = if (level >= count) 100 else (level.coerceAtLeast(0) * 100) / count
    fun level(percent: Int, count: Int): Int = if (percent <= 0) 0 else Math.round(percent * count / 100f).coerceIn(1, count)
    fun speed(level: Int, count: Int) = DeviceCommand.Speed(percent(level, count), level)

    /** HA sends the size of one step. A step of about 1% means the fan is smooth, not that it has 100 speeds. */
    fun count(percentageStep: Double?): Int? = percentageStep?.takeIf { it > 0 }?.let { Math.round(100 / it).toInt() }?.takeIf { it in 2..12 }
}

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

data class Weather(
    val tempC: Int, val code: Int, val label: String, val highC: Int?, val lowC: Int?,
    val humidity: Int? = null,
    val feelsLikeC: Int? = null,
    /** US air quality index: up to 50 good, 51 to 100 moderate, more is unhealthy. */
    val aqi: Int? = null,
)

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

/** [depth] is 0 for the scene's own steps and more for those an "if" step added while running. */
data class StepRun(val label: String, val status: StepStatus, val detail: String? = null, val depth: Int = 0)

data class ActivityEntry(val text: String, val atMs: Long, val icon: String = "activity")
