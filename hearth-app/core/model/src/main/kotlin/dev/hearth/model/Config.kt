package dev.hearth.model

import dev.hearth.domain.MediaCmd
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The whole user configuration. Stored as one JSON file and also used as the backup format.
 * Secrets are never stored here, only [SecretRef] names that point into the tablet's vault.
 */
@Serializable
data class HearthConfig(
    val schema: Int = SCHEMA,
    val rooms: List<Room> = emptyList(),
    val devices: List<Device> = emptyList(),
    val scenes: List<Scene> = emptyList(),
    val automations: List<Automation> = emptyList(),
    val actions: List<CustomAction> = emptyList(),
    val services: List<Service> = emptyList(),
    val monitors: List<Monitor> = emptyList(),
    val home: HomeLayout = HomeLayout(),
    val launch: List<LaunchItem> = emptyList(),
    val pc: PcConfig = PcConfig(),
    val connections: Connections = Connections(),
    val tablet: TabletSettings = TabletSettings(),
    val calendar: CalendarSettings = CalendarSettings(),
) {
    fun room(id: String) = rooms.firstOrNull { it.id == id }
    fun device(id: String) = devices.firstOrNull { it.id == id }
    fun scene(id: String) = scenes.firstOrNull { it.id == id }
    fun action(id: String) = actions.firstOrNull { it.id == id }
    fun devicesIn(roomId: String) = devices.filter { it.roomId == roomId }

    companion object {
        const val SCHEMA = 1
    }
}

/** A name that points at a secret kept in the tablet's encrypted vault. */
@Serializable
@JvmInline
value class SecretRef(val name: String)

@Serializable
data class Room(
    val id: String,
    val name: String,
    val icon: String = "home",
)

@Serializable
enum class DeviceType { LIGHT, STRIP, PLUG, FAN, PURIFIER, CLIMATE, CAMERA, SENSOR, SCENE_BUTTON, PHONE }

@Serializable
sealed interface DeviceSource {
    /** A Home Assistant entity, for example `light.desk_lamp`. Tuya, Xiaomi, WLED and Zigbee come through HA. */
    @Serializable @SerialName("ha")
    data class Ha(val entityId: String) : DeviceSource

    /** A Blynk virtual pin. */
    @Serializable @SerialName("blynk")
    data class Blynk(val pin: String) : DeviceSource

    /** A Frigate camera by name, reached through the Frigate HTTP API. */
    @Serializable @SerialName("frigate")
    data class Frigate(val camera: String, val baseUrl: String) : DeviceSource

    /** Only exists in demo mode. */
    @Serializable @SerialName("demo")
    data object Demo : DeviceSource
}

@Serializable
data class Device(
    val id: String,
    val name: String,
    val roomId: String,
    val type: DeviceType,
    val source: DeviceSource = DeviceSource.Demo,
    val favourite: Boolean = false,
    /** For SCENE_BUTTON devices, the label of each button (for example an IR AC: "Cool 24", "Off"). An AC keeps those of its old remote here, for the timers. */
    val buttons: List<SceneButton> = emptyList(),
    /** How many speeds the fan really has, when Home Assistant doesn't say or gets it wrong. */
    val speedLevels: Int? = null,
    /** A wall switch with several lamps on it: each lamp. The tile's own power switches all of them. */
    val channels: List<DeviceChannel> = emptyList(),
) {
    /** The buttons an AC shows: its remote's timers. On and off are the AC's own. */
    val timers: List<SceneButton> get() = if (type == DeviceType.CLIMATE) buttons.filter { it.label != ON && it.label != OFF } else emptyList()

    companion object {
        const val ON = "Bật"
        const val OFF = "Tắt"
    }
}

@Serializable
data class SceneButton(val label: String, val entityId: String)

@Serializable
data class DeviceChannel(val label: String, val entityId: String)

// ---------- Scenes ----------

@Serializable
data class Scene(
    val id: String,
    val name: String,
    val icon: String = "sparkles",
    val tint: Tint = Tint.MINT,
    val steps: List<Step> = emptyList(),
    val schedule: Schedule? = null,
    /** Checked when the schedule fires. Running the scene by hand ignores them. */
    val conditions: List<Condition> = emptyList(),
    val skipOnFail: Boolean = true,
    /** How many more times a failed step is tried before it counts as failed. */
    val retries: Int = 0,
)

@Serializable
enum class Tint { MINT, SKY, AMBER, ROSE }

@Serializable
sealed interface Step {
    val timeoutSec: Int

    @Serializable @SerialName("pc_power")
    data class PcPower(val action: PcPowerAction, override val timeoutSec: Int = 120) : Step

    @Serializable @SerialName("device_set")
    data class DeviceSet(val deviceId: String, val command: DeviceCommand, override val timeoutSec: Int = 10) : Step

    @Serializable @SerialName("open_on_pc")
    data class OpenOnPc(val launchId: String, override val timeoutSec: Int = 15) : Step

    /** Opens an app of the PC's Start menu. [name] is for showing, and finds the app again when an update changed its id. */
    @Serializable @SerialName("open_app")
    data class OpenApp(val appId: String, val name: String, override val timeoutSec: Int = 15) : Step

    /** Closes the app's windows the way their X button does, so unsaved work is asked about, never lost. */
    @Serializable @SerialName("close_app")
    data class CloseApp(val appId: String, val name: String, override val timeoutSec: Int = 15) : Step

    /** Opens a web address in the PC's browser. */
    @Serializable @SerialName("open_link")
    data class OpenLink(val url: String, override val timeoutSec: Int = 15) : Step

    /** Presses keys on the PC, such as "Ctrl+Shift+S". They go to whichever window is in front. */
    @Serializable @SerialName("pc_keys")
    data class PcKeys(val combo: String, override val timeoutSec: Int = 10) : Step

    @Serializable @SerialName("pc_text")
    data class PcText(val text: String, override val timeoutSec: Int = 10) : Step

    @Serializable @SerialName("pc_media")
    data class PcMedia(val cmd: MediaCmd, override val timeoutSec: Int = 10) : Step

    /** Runs a script, scene, button or notification of Home Assistant, see [HomeThing.runnable]. [message] is only for notifications. */
    @Serializable @SerialName("ha_run")
    data class HaRun(val entityId: String, val name: String, val message: String? = null, override val timeoutSec: Int = 20) : Step

    /** A line in the tablet's own notifications. */
    @Serializable @SerialName("notice")
    data class Notice(val text: String, override val timeoutSec: Int = 2) : Step

    @Serializable @SerialName("run_action")
    data class RunAction(val actionId: String, override val timeoutSec: Int = 20) : Step

    @Serializable @SerialName("delay")
    data class Delay(val seconds: Int, override val timeoutSec: Int = seconds + 5) : Step

    @Serializable @SerialName("pc_volume")
    data class PcVolume(val level: Int, override val timeoutSec: Int = 10) : Step

    @Serializable @SerialName("tablet_brightness")
    data class TabletBrightness(val percent: Int, override val timeoutSec: Int = 2) : Step

    /** Looks at [conditions] when its turn comes: does [then] when all of them hold, and [otherwise] when one doesn't. Each step inside has its own time limit. */
    @Serializable @SerialName("if")
    data class If(val conditions: List<Condition>, val then: List<Step> = emptyList(), val otherwise: List<Step> = emptyList()) : Step {
        override val timeoutSec: Int get() = 0
    }
}

/** These steps and every step inside an [Step.If] among them. Anything that looks for a kind of step has to look here, or it misses the hidden ones. */
fun List<Step>.deep(): List<Step> = flatMap { if (it is Step.If) listOf(it) + it.then.deep() + it.otherwise.deep() else listOf(it) }

/** Changes every step, also those inside an [Step.If]. */
fun List<Step>.mapDeep(change: (Step) -> Step): List<Step> = map { if (it is Step.If) it.copy(then = it.then.mapDeep(change), otherwise = it.otherwise.mapDeep(change)) else change(it) }

/** Steps that can safely run twice. Used to resume a scene run after the app restarts. */
val Step.idempotent: Boolean
    get() = when (this) {
        is Step.DeviceSet, is Step.PcVolume, is Step.TabletBrightness, is Step.Delay, is Step.CloseApp -> true
        is Step.PcPower -> action == PcPowerAction.ON || action == PcPowerAction.LOCK || action == PcPowerAction.SCREEN_OFF
        is Step.OpenOnPc, is Step.OpenApp, is Step.RunAction, is Step.OpenLink, is Step.PcKeys, is Step.PcText, is Step.PcMedia, is Step.HaRun, is Step.Notice -> false
        is Step.If -> (then + otherwise).all { it.idempotent }
    }

@Serializable
enum class PcPowerAction { ON, SHUTDOWN, RESTART, SLEEP, LOCK, SCREEN_OFF }

@Serializable
sealed interface DeviceCommand {
    @Serializable @SerialName("power") data class Power(val on: Boolean) : DeviceCommand
    @Serializable @SerialName("toggle") data object Toggle : DeviceCommand
    @Serializable @SerialName("brightness") data class Brightness(val percent: Int) : DeviceCommand
    @Serializable @SerialName("color_temp") data class ColorTemp(val kelvin: Int) : DeviceCommand
    @Serializable @SerialName("color") data class Color(val rgb: Int) : DeviceCommand
    @Serializable @SerialName("effect") data class Effect(val name: String) : DeviceCommand
    @Serializable @SerialName("speed") data class Speed(
        val percent: Int,
        /** The fan's own speed number, for showing. Home Assistant only takes the percentage. */
        val level: Int? = null,
    ) : DeviceCommand
    @Serializable @SerialName("mode") data class Mode(val name: String) : DeviceCommand
    @Serializable @SerialName("preset") data class Preset(val name: String) : DeviceCommand
    @Serializable @SerialName("fan_mode") data class FanMode(val name: String) : DeviceCommand
    @Serializable @SerialName("temperature") data class Temperature(val celsius: Double) : DeviceCommand
    @Serializable @SerialName("press") data class Press(val buttonLabel: String) : DeviceCommand
    @Serializable @SerialName("oscillate") data class Oscillate(val on: Boolean) : DeviceCommand

    /** Sets one of the device's extra controls, see [DeviceControl]. [name] is only for showing. */
    @Serializable @SerialName("control") data class Control(
        val entityId: String, val value: String, val name: String = "",
        /** What to call [value] when it says nothing by itself, such as "90°" for "on". */
        val valueName: String? = null,
    ) : DeviceCommand
}

@Serializable
data class Schedule(
    val enabled: Boolean = true,
    /** Minutes after midnight, local time. Ignored when [sun] is set. */
    val minuteOfDay: Int = 8 * 60,
    /** ISO days of week, 1 = Monday. */
    val days: Set<Int> = (1..7).toSet(),
    val sun: SunEvent? = null,
    val sunOffsetMin: Int = 0,
)

@Serializable
enum class SunEvent { SUNRISE, SUNSET }

@Serializable
sealed interface Condition {
    @Serializable @SerialName("pc_is") data class PcIs(val on: Boolean) : Condition
    @Serializable @SerialName("time_between") data class TimeBetween(val fromMinute: Int, val toMinute: Int) : Condition
    @Serializable @SerialName("device_is") data class DeviceIs(val deviceId: String, val on: Boolean) : Condition
    @Serializable @SerialName("internet_up") data class InternetUp(val up: Boolean = true) : Condition
    @Serializable @SerialName("at_home") data class AtHome(val home: Boolean = true) : Condition
    /** A device's own measurement is above or below [value]: a room too warm, air too dusty. */
    @Serializable @SerialName("reading") data class ReadingIs(val deviceId: String, val measure: Measure, val above: Boolean = true, val value: Double) : Condition
}

/** What a [Condition.ReadingIs] looks at. */
@Serializable
enum class Measure { TEMPERATURE, HUMIDITY, PM25 }

/** The device a condition looks at, if it looks at one. */
val Condition.deviceRef: String?
    get() = when (this) {
        is Condition.DeviceIs -> deviceId
        is Condition.ReadingIs -> deviceId
        else -> null
    }

/** This device's [m] right now, from its own fields or the other entities Home Assistant groups with it. Null when it doesn't measure that. */
fun DeviceState.measure(m: Measure): Double? = when (m) {
    Measure.TEMPERATURE -> currentTempC ?: reading(ReadingKind.TEMPERATURE)?.number
    Measure.HUMIDITY -> humidity?.toDouble() ?: reading(ReadingKind.HUMIDITY)?.number
    Measure.PM25 -> pm25?.toDouble() ?: reading(ReadingKind.PM25)?.number
}

// ---------- Automations ----------

@Serializable
data class Automation(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val trigger: Trigger,
    val conditions: List<Condition> = emptyList(),
    val action: AutomationAction,
    /** Do not fire again within this many minutes. */
    val cooldownMin: Int = 5,
)

@Serializable
sealed interface Trigger {
    @Serializable @SerialName("time") data class Time(val minuteOfDay: Int, val days: Set<Int> = (1..7).toSet()) : Trigger
    @Serializable @SerialName("sun") data class Sun(val event: SunEvent, val offsetMin: Int = 0) : Trigger
    @Serializable @SerialName("device_offline") data class DeviceOffline(val deviceId: String, val forMin: Int = 2) : Trigger
    @Serializable @SerialName("service_down") data class ServiceDown(val serviceId: String) : Trigger
    @Serializable @SerialName("pc_power") data class PcPowerChanged(val on: Boolean) : Trigger
    @Serializable @SerialName("person") data class PersonDetected(val cameraDeviceId: String) : Trigger
    @Serializable @SerialName("idle") data class TabletIdle(val minutes: Int) : Trigger
    @Serializable @SerialName("internet_down") data class InternetDown(val forMin: Int = 1) : Trigger

    // The ones below go off when something becomes true, never because it already was when the tablet started or reconnected.
    @Serializable @SerialName("internet_back") data object InternetBack : Trigger
    @Serializable @SerialName("pc_app") data class PcAppChanged(val appId: String, val name: String, val opened: Boolean = true) : Trigger
    @Serializable @SerialName("device_power") data class DeviceSwitched(val deviceId: String, val on: Boolean = true) : Trigger
    @Serializable @SerialName("tablet_battery") data class TabletBattery(val percent: Int = 20, val below: Boolean = true) : Trigger
    @Serializable @SerialName("tablet_charging") data class TabletCharging(val charging: Boolean = true) : Trigger
    /** Anything Home Assistant knows: a person, a door, a temperature. [value] is a state, or a number for above and below. */
    @Serializable @SerialName("ha_state") data class HaState(val entityId: String, val name: String, val op: StateOp = StateOp.IS, val value: String) : Trigger
}

@Serializable
enum class StateOp { IS, IS_NOT, ABOVE, BELOW }

@Serializable
sealed interface AutomationAction {
    @Serializable @SerialName("scene") data class RunScene(val sceneId: String) : AutomationAction
    @Serializable @SerialName("steps") data class RunSteps(val steps: List<Step>) : AutomationAction
    @Serializable @SerialName("alert") data class Alert(val title: String, val level: AlertLevel = AlertLevel.WARN) : AutomationAction
}

// ---------- Custom actions ----------

@Serializable
enum class HttpMethod { GET, POST, PUT, PATCH, DELETE }

@Serializable
sealed interface ActionAuth {
    @Serializable @SerialName("none") data object None : ActionAuth
    @Serializable @SerialName("bearer") data class Bearer(val secret: SecretRef) : ActionAuth
    @Serializable @SerialName("basic") data class Basic(val user: String, val secret: SecretRef) : ActionAuth
    @Serializable @SerialName("header") data class ApiKeyHeader(val header: String, val secret: SecretRef) : ActionAuth
}

@Serializable
enum class Confirm { NONE, ASK, HOLD_1S }

@Serializable
enum class Requirement { PC_ON, TAILSCALE, INTERNET }

@Serializable
data class CustomAction(
    val id: String,
    val name: String,
    val icon: String = "zap",
    val tint: Tint = Tint.SKY,
    val method: HttpMethod = HttpMethod.POST,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val auth: ActionAuth = ActionAuth.None,
    val body: String? = null,
    val confirm: Confirm = Confirm.NONE,
    val successMessage: String = "Done",
    val failMessage: String = "Failed",
    val requires: Set<Requirement> = emptySet(),
    val timeoutSec: Int = 10,
)

// ---------- Network ----------

@Serializable
enum class ServiceKind { ADGUARD, SYNCTHING, PORTAINER, N8N, JELLYFIN, HOME_ASSISTANT, FRIGATE, GENERIC }

@Serializable
data class Service(
    val id: String,
    val name: String,
    val kind: ServiceKind,
    val url: String,
    val auth: ActionAuth = ActionAuth.None,
    val icon: String = "server",
)

/**
 * The services as they are checked and shown. Home Assistant's address is the one set on the Connections page, so it
 * can't go stale here when the server moves. Its check needs no key, so none is sent there.
 */
fun HearthConfig.liveServices(): List<Service> =
    services.map { if (it.kind == ServiceKind.HOME_ASSISTANT) it.copy(url = connections.haUrl, auth = ActionAuth.None) else it }

@Serializable
data class Monitor(
    val id: String,
    val name: String,
    val url: String,
    val method: HttpMethod = HttpMethod.GET,
    val expectStatus: Int = 200,
    val intervalSec: Int = 60,
    /** Raise an alert after this many failures in a row. */
    val alertAfter: Int = 3,
    val enabled: Boolean = true,
)

// ---------- Home and PC ----------

@Serializable
enum class WidgetKind { PC, SCENES, CLOCK, DEVICES, ROOMS, MEDIA, NETWORK, ACTIONS, CAMERA, CALENDAR, CLIMATE, NOTE, ACTIVITY }

@Serializable
data class WidgetSlot(
    val kind: WidgetKind,
    /** Optional target, for example a camera device id or a note's text. */
    val arg: String? = null,
)

/**
 * Home is two fixed pages: eight cards on the first, four on the second. Each place keeps its size
 * and the owner picks which widget sits in it.
 */
@Serializable
data class HomeLayout(
    val slots: List<WidgetSlot> = DEFAULT_SLOTS,
    /** The free-form layout used before the fixed places. Read once, so its note and camera carry over. */
    val pages: List<List<WidgetSlot>> = emptyList(),
    /** The text of a note card that was swapped out, so it comes back with the card. */
    val lastNote: String? = null,
) {
    /** Always [SLOTS] long, whatever an old or edited file says. */
    val shown: List<WidgetSlot>
        get() {
            val full = slots.take(SLOTS) + DEFAULT_SLOTS.drop(slots.size)
            if (pages.isEmpty()) return full
            val old = pages.flatten().filter { !it.arg.isNullOrEmpty() }
            return full.map { s -> if (s.arg.isNullOrEmpty()) old.firstOrNull { it.kind == s.kind } ?: s else s }
        }

    fun with(index: Int, slot: WidgetSlot): HomeLayout {
        val old = shown[index]
        val note = if (old.kind == WidgetKind.NOTE && slot.kind != WidgetKind.NOTE) old.arg else lastNote
        val new = if (slot.kind == WidgetKind.NOTE && slot.arg == null) slot.copy(arg = note) else slot
        return HomeLayout(shown.mapIndexed { i, s -> if (i == index) new else s }, lastNote = note)
    }

    /** The default cards, keeping what was written in the note. */
    fun reset(): HomeLayout {
        val note = shown.firstOrNull { it.kind == WidgetKind.NOTE && !it.arg.isNullOrEmpty() }?.arg ?: lastNote
        return HomeLayout(DEFAULT_SLOTS.map { if (it.kind == WidgetKind.NOTE) it.copy(arg = note) else it }, lastNote = note)
    }

    companion object {
        const val FIRST_PAGE = 8
        const val SLOTS = 12
        val DEFAULT_SLOTS = listOf(
            WidgetKind.PC, WidgetKind.SCENES, WidgetKind.CLOCK, WidgetKind.DEVICES, WidgetKind.MEDIA,
            WidgetKind.NETWORK, WidgetKind.ACTIONS, WidgetKind.CAMERA,
            WidgetKind.CALENDAR, WidgetKind.CLIMATE, WidgetKind.NOTE, WidgetKind.ACTIVITY,
        ).map { WidgetSlot(it) }
    }
}

@Serializable
enum class LaunchKind { APP, URL, SCRIPT }

@Serializable
data class LaunchItem(
    val id: String,
    val name: String,
    val kind: LaunchKind = LaunchKind.APP,
    val icon: String = "app-window",
    val tint: Tint = Tint.SKY,
    /** Shows on the PC overview. */
    val pinned: Boolean = false,
)

@Serializable
enum class PowerSource { AGENT, BLYNK_STATE, PLUG_WATTS, PING }

@Serializable
enum class BlynkPowerMethod {
    /** Write 1 to turn on and 0 to turn off; the ESP sends Wake-on-LAN or a shutdown packet and writes the live state back. */
    SWITCH,
    /** Write 1 then 0 after [PcConfig.pulseMs], for an ESP wired to the power button through a relay. */
    RELAY_PULSE,
}

@Serializable
data class PcConfig(
    val name: String = "PC",
    val blynkMethod: BlynkPowerMethod = BlynkPowerMethod.SWITCH,
    /** Datastream that turns the PC on and off, and that the ESP updates with the live state (1 on, 0 off). */
    val blynkPowerPin: String = "V0",
    /** Datastream with the ESP's network status text. */
    val blynkStatusPin: String? = "V2",
    val pulseMs: Int = 400,
    /** HA entity of a smart plug that reports watts, when present. */
    val plugPowerEntity: String? = null,
    val plugOnWatts: Int = 25,
    /** The PC's static LAN IP, used for ping. */
    val lanIp: String? = null,
    /** Where Wake-on-LAN goes, sent by Home Assistant and by the tablet at home. */
    val wolMac: String? = null,
    val wolBroadcast: String = "255.255.255.255",
    val wolPort: Int = 9,
    val powerSources: List<PowerSource> = listOf(PowerSource.AGENT, PowerSource.BLYNK_STATE, PowerSource.PLUG_WATTS, PowerSource.PING),
    val bootTimeoutSec: Int = 180,
    /** Blynk Free allows 30k messages a month, so the state is read at most this often (every 2 minutes is about 22k a month). */
    val blynkPollSec: Int = 120,
    /** Names and hiding chosen here for the PC's sound devices. Only those that were changed. */
    val audioDevices: List<AudioDevicePref> = emptyList(),
    /** Shortcut sets changed or made here. The ones that come with the app are in [KeyDecks]. */
    val keyDecks: List<KeyDeck> = emptyList(),
    /** Places pinned in the PC's windows for the pads. The key has the window's size in it, see [spotKey]. */
    val padSpots: Map<String, PadSpot> = emptyMap(),
) {
    fun audioPref(id: String?) = audioDevices.firstOrNull { it.id == id }
    fun audioName(id: String?, windowsName: String) = audioPref(id)?.label?.ifBlank { null } ?: windowsName

    /** After the window gets another size the same place holds something else, so it has to be pinned for that size too. */
    fun spotKey(deckId: String, what: String, size: String?) = "$deckId/$what@$size"
    fun withDeck(deck: KeyDeck) = copy(keyDecks = if (keyDecks.any { it.id == deck.id }) keyDecks.map { if (it.id == deck.id) deck else it } else keyDecks + deck)
    fun withoutDeck(id: String) = copy(keyDecks = keyDecks.filter { it.id != id })

    fun withAudio(pref: AudioDevicePref): PcConfig {
        val rest = audioDevices.filter { it.id != pref.id }
        return copy(audioDevices = if (pref.label.isBlank() && !pref.hidden) rest else rest + pref)
    }
}

/** [id] is Windows' own, so it stays with the device when it is unplugged and comes back. */
@Serializable
data class AudioDevicePref(val id: String, val label: String = "", val hidden: Boolean = false)

@Serializable
data class Connections(
    /** Home Assistant runs on a cloud VM reached over Tailscale, so one address works at home and away. */
    val haUrl: String = "http://hearth-ha:8123",
    val haToken: SecretRef = SecretRef("ha_token"),
    val agentLanHost: String = "",
    val agentTailscaleHost: String = "",
    val agentPort: Int = 7710,
    val agentCertSha256: String = "",
    val agentToken: SecretRef = SecretRef("agent_token"),
    val blynkServer: String = "https://blynk.cloud",
    val blynkToken: SecretRef = SecretRef("blynk_token"),
    /** Wi-Fi names that mean the tablet is at home, so it uses LAN addresses. */
    val homeSsids: List<String> = emptyList(),
    val latitude: Double = 10.7769,
    val longitude: Double = 106.7009,
    val pingHost: String = "1.1.1.1",
)

/** Which of Home Assistant's calendars to leave out. New ones show up by themselves. */
@Serializable
data class CalendarSettings(val hidden: List<String> = emptyList())

@Serializable
enum class ReconnectPolicy { GENTLE, AGGRESSIVE }

@Serializable
enum class Language { VI, EN }

@Serializable
data class BrightnessSchedule(
    val enabled: Boolean = true,
    val dayStartMinute: Int = 7 * 60,
    val eveningStartMinute: Int = 18 * 60,
    val nightStartMinute: Int = 22 * 60,
    val day: Int = 100,
    val evening: Int = 60,
    val night: Int = 15,
)

@Serializable
data class TabletSettings(
    val language: Language = Language.VI,
    val screensaverAfterMin: Int = 5,
    val screensaverDimPercent: Int = 30,
    val keepAwakeWhileCharging: Boolean = true,
    val brightness: BrightnessSchedule = BrightnessSchedule(),
    val reconnect: ReconnectPolicy = ReconnectPolicy.GENTLE,
    val reduceMotion: Boolean = false,
    val screenPreviewEnabled: Boolean = false,
    val use24h: Boolean = true,
    val uiSize: UiSize = UiSize.NORMAL,
    val idle: IdleSettings = IdleSettings(),
    /** The still background behind the app while someone uses it. CLASSIC is the original flat dark. */
    val background: AppBackground = AppBackground.CLASSIC,
)

/** Still, dark backgrounds for everyday use. Movement is kept for the rest screen. */
@Serializable
enum class AppBackground { CLASSIC, MIDNIGHT, GRAPHITE, OCEAN, PLUM }

/** How the rest screen's background moves. */
@Serializable
enum class IdleAnimation { AURORA, ORBS, STARS, WAVES }

/** The colours of the rest screen's light. AUTO follows the time of day and the weather. */
@Serializable
enum class AmbientTheme { AUTO, DAWN, DAY, DUSK, NIGHT }

@Serializable
enum class ClockStyle { THIN, BOLD }

/** What the rest screen shows, and how its background moves. */
@Serializable
data class IdleSettings(
    val background: AmbientTheme = AmbientTheme.AUTO,
    val animation: IdleAnimation = IdleAnimation.AURORA,
    /** 0 holds the background still, 1 is the normal slow drift, 2 is livelier. */
    val motion: Float = 1f,
    val clockStyle: ClockStyle = ClockStyle.THIN,
    val showCalendar: Boolean = true,
    val showWeather: Boolean = true,
    val showAlerts: Boolean = true,
    val showStatus: Boolean = true,
    val showLunar: Boolean = true,
    /** At night the rest screen keeps only the time, the date and the next thing coming up. */
    val nightMinimal: Boolean = true,
)

/** How large everything is drawn. */
@Serializable
enum class UiSize(val scale: Float) { SMALL(0.9f), NORMAL(1f), LARGE(1.08f) }
