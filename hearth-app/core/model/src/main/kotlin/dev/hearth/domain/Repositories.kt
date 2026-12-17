package dev.hearth.domain

import dev.hearth.model.ActionResult
import dev.hearth.model.ActivityEntry
import dev.hearth.model.Alert
import dev.hearth.model.AlertLevel
import dev.hearth.model.CustomAction
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceState
import dev.hearth.model.HearthConfig
import dev.hearth.model.HaAutomation
import dev.hearth.model.HomeThing
import dev.hearth.model.Link
import dev.hearth.model.NetState
import dev.hearth.model.PadSpot
import dev.hearth.model.PcApp
import dev.hearth.model.PcPowerAction
import dev.hearth.model.PcState
import dev.hearth.model.SpeedProgress
import dev.hearth.model.Weather
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Every integration sits behind one of these. Each has a fake used by demo mode and tests. */

interface ConfigRepository {
    val config: StateFlow<HearthConfig>
    suspend fun update(transform: (HearthConfig) -> HearthConfig)
}

/** Reads secrets by name. Values never leave the tablet and never go into the config or logs. */
interface SecretResolver {
    fun get(name: String): String?
}

interface SecretVault : SecretResolver {
    fun put(name: String, value: String)
    fun remove(name: String)
    fun names(): Set<String>
}

enum class MouseButton { LEFT, RIGHT, MIDDLE }

enum class MediaCmd { PLAY_PAUSE, NEXT, PREV, STOP }

enum class AgentPowerAction(val wire: String) {
    SHUTDOWN("shutdown"), RESTART("restart"), SLEEP("sleep"), HIBERNATE("hibernate"),
    LOCK("lock"), LOGOFF("logoff"), MONITOR_OFF("monitor_off"),
}

interface PcRepository {
    val state: StateFlow<PcState>

    /** Starts the PC with Wake-on-LAN through Home Assistant and from the tablet, and with Blynk when it is set up. Progress shows in [PcState.bootSteps]. */
    suspend fun powerOn(): Result<Unit>
    suspend fun power(action: AgentPowerAction, delaySec: Int = 0): Result<Unit>
    /** Sets a timer on the PC itself, so it goes off even when the tablet is asleep by then. Replaces an earlier one. */
    suspend fun shutdownIn(seconds: Int): Result<Unit>
    suspend fun cancelShutdown(): Result<Unit>
    suspend fun setVolume(level: Int): Result<Unit>
    suspend fun setMuted(muted: Boolean): Result<Unit>
    /** Sends all sound of the PC to one of [AudioState.devices]. */
    suspend fun setAudioDevice(id: String): Result<Unit>
    suspend fun media(cmd: MediaCmd): Result<Unit>
    suspend fun launch(id: String): Result<Unit>
    /** Every app in the PC's Start menu. */
    suspend fun apps(): Result<List<PcApp>>
    suspend fun openApp(id: String, name: String): Result<Unit>
    /** Ends the app on the PC. Fails when it is still there a few seconds later, usually because it runs as administrator. */
    suspend fun closeApp(id: String, name: String): Result<Unit>
    /** Opens a web address in the PC's browser. */
    suspend fun openLink(url: String): Result<Unit>
    suspend fun sendText(text: String): Result<Unit>
    /** With [apps], program file names, only while one of them is in front on the PC. Fails when another one is. */
    suspend fun sendKeys(combo: String, apps: List<String> = emptyList()): Result<Unit>
    /** The same from a knob: many in a row, so nothing comes back. */
    fun turnKeys(combo: String, times: Int, apps: List<String> = emptyList(), at: PadSpot? = null)
    /**
     * Holds a mouse button, and [keys] with it, at a place in the window in front. Follow it with [padDrag] or [padDragTo] at
     * least every second or the PC lets go by itself, and always end it with [padRelease].
     */
    fun padHold(spot: PadSpot, keys: String?, button: String, regrip: Boolean, apps: List<String>)
    fun padDrag(dx: Float, dy: Float)
    fun padDragTo(spot: PadSpot)
    fun padRelease()
    /** Where the PC's mouse is in the window in front, with that program's file name. */
    suspend fun pointer(): Result<Pair<String, PadSpot>>
    /** The icon of the program in front, as a picture file. Null when it is no longer in front or has none. */
    suspend fun foregroundIcon(process: String): ByteArray?
    /** The cover of what the PC is playing. Null when there is none or the PC can't be reached. */
    suspend fun mediaArt(): ByteArray?
    fun mouseMove(dx: Float, dy: Float)
    fun click(button: MouseButton, double: Boolean = false)
    fun scroll(dy: Float)
    /** JPEG frames of the PC screen, when the user allowed it on the agent. */
    fun screenFrames(fps: Int): Flow<ByteArray>
    suspend fun pair(host: String, port: Int, code: String, certSha256: String, deviceName: String): Result<Unit>
    suspend fun refresh()

    /** The agent's version and whether a newer one is out. With [check] it looks again first. Fails on agents from before updates. */
    suspend fun agentUpdate(check: Boolean = false): Result<dev.hearth.model.AgentUpdate>
    /** Starts the update on the PC. The connection drops on the way; [agentUpdate] tells how it goes. */
    suspend fun installAgentUpdate(): Result<Unit>

    /** Waits until the agent is connected, or fails after [timeoutSec]. */
    suspend fun awaitAgent(timeoutSec: Int): Boolean
}

suspend fun PcRepository.run(action: PcPowerAction): Result<Unit> = when (action) {
    PcPowerAction.ON -> powerOn()
    PcPowerAction.SHUTDOWN -> power(AgentPowerAction.SHUTDOWN)
    PcPowerAction.RESTART -> power(AgentPowerAction.RESTART)
    PcPowerAction.SLEEP -> power(AgentPowerAction.SLEEP)
    PcPowerAction.LOCK -> power(AgentPowerAction.LOCK)
    PcPowerAction.SCREEN_OFF -> power(AgentPowerAction.MONITOR_OFF)
}

interface HomeRepository {
    val link: StateFlow<Link>
    val devices: StateFlow<Map<String, DeviceState>>
    /** The raw states of the entities that automations wait for. Empty while there is no connection. */
    val followed: StateFlow<Map<String, String>>
    suspend fun send(deviceId: String, command: DeviceCommand): Result<Unit>
    /** Everything Home Assistant has, for picking from. */
    suspend fun things(): Result<List<HomeThing>>
    /** Runs one of [HomeThing.RUNNABLE]. */
    suspend fun runThing(entityId: String, message: String? = null): Result<Unit>
    /** Home Assistant's own automations, by name. Never saved on the tablet, so none can run twice. */
    val automations: StateFlow<List<HaAutomation>>
    /** Turns one of [automations] on or off in Home Assistant, for everyone. */
    suspend fun setAutomation(entityId: String, on: Boolean): Result<Unit>
    suspend fun refresh()
}

interface NetworkRepository {
    val state: StateFlow<NetState>
    fun speedTest(): Flow<SpeedProgress>
    suspend fun checkNow()
}

interface ActionRunner {
    suspend fun run(action: CustomAction): ActionResult
    fun curl(action: CustomAction, revealSecrets: Boolean = false): String
}

interface WeatherRepository {
    val weather: StateFlow<Weather?>
    suspend fun refresh()
}

interface AlertCenter {
    val alerts: StateFlow<List<Alert>>
    val activity: StateFlow<List<ActivityEntry>>
    fun raise(title: String, level: AlertLevel = AlertLevel.INFO, detail: String? = null, source: String? = null)
    fun log(text: String, icon: String = "activity")
    fun markAllRead()
    fun dismiss(id: String)
    fun clear()
}

/** Tablet-side controls the engine can drive. Implemented by the app. */
interface TabletControl {
    fun setBrightness(percent: Int)
}

/** Clock and ids, so engines are testable. */
interface Clock {
    fun nowMs(): Long
}

object SystemClock : Clock {
    override fun nowMs() = System.currentTimeMillis()
}

/** Stores monitor checks (30 days) for uptime bars. Implemented with Room in the app. */
interface MonitorHistory {
    suspend fun record(monitorId: String, ok: Boolean, latencyMs: Int?, atMs: Long)
    suspend fun recent(monitorId: String, count: Int): List<Boolean>
    suspend fun uptimePercent(monitorId: String, sinceMs: Long): Float?
}

class InMemoryMonitorHistory : MonitorHistory {
    private val data = mutableMapOf<String, MutableList<Pair<Long, Boolean>>>()
    override suspend fun record(monitorId: String, ok: Boolean, latencyMs: Int?, atMs: Long) {
        data.getOrPut(monitorId) { mutableListOf() }.add(atMs to ok)
    }
    override suspend fun recent(monitorId: String, count: Int) = data[monitorId].orEmpty().takeLast(count).map { it.second }
    override suspend fun uptimePercent(monitorId: String, sinceMs: Long): Float? {
        val l = data[monitorId].orEmpty().filter { it.first >= sinceMs }
        return if (l.isEmpty()) null else l.count { it.second } * 100f / l.size
    }
}
