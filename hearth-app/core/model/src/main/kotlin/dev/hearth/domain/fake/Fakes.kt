package dev.hearth.domain.fake

import dev.hearth.domain.ActionRunner
import dev.hearth.domain.AgentPowerAction
import dev.hearth.domain.AlertCenter
import dev.hearth.domain.Clock
import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.CurlBuilder
import dev.hearth.domain.HomeRepository
import dev.hearth.domain.MediaCmd
import dev.hearth.domain.MouseButton
import dev.hearth.domain.NetworkRepository
import dev.hearth.domain.PcRepository
import dev.hearth.domain.SecretVault
import dev.hearth.domain.SystemClock
import dev.hearth.domain.TabletControl
import dev.hearth.domain.WeatherRepository
import dev.hearth.model.ActionResult
import dev.hearth.model.ActivityEntry
import dev.hearth.model.Alert
import dev.hearth.model.AlertLevel
import dev.hearth.model.AudioState
import dev.hearth.model.BootStep
import dev.hearth.model.CustomAction
import dev.hearth.model.ControlKind
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceControl
import dev.hearth.model.DeviceSource
import dev.hearth.model.Reading
import dev.hearth.model.ReadingKind
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.Health
import dev.hearth.model.LanDevice
import dev.hearth.model.Link
import dev.hearth.model.MediaState
import dev.hearth.model.MonitorStatus
import dev.hearth.model.NetState
import dev.hearth.model.HaAutomation
import dev.hearth.model.HomeThing
import dev.hearth.model.PadSpot
import dev.hearth.model.PcApp
import dev.hearth.model.PcAudioDevice
import dev.hearth.model.PhoneState
import dev.hearth.model.Pressed
import dev.hearth.model.PcDisk
import dev.hearth.model.PcPower
import dev.hearth.model.PcState
import dev.hearth.model.PcStats
import dev.hearth.model.Peer
import dev.hearth.model.Route
import dev.hearth.model.ServiceStatus
import dev.hearth.model.SpeedProgress
import dev.hearth.model.SpeedResult
import dev.hearth.model.StepStatus
import dev.hearth.model.Weather
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.random.Random

class InMemoryConfigRepository(initial: HearthConfig) : ConfigRepository {
    private val flow = MutableStateFlow(initial)
    override val config: StateFlow<HearthConfig> = flow.asStateFlow()
    override suspend fun update(transform: (HearthConfig) -> HearthConfig) = flow.update(transform)
}

class InMemorySecretVault(initial: Map<String, String> = emptyMap()) : SecretVault {
    private val map = initial.toMutableMap()
    override fun get(name: String) = map[name]
    override fun put(name: String, value: String) { map[name] = value }
    override fun remove(name: String) { map.remove(name) }
    override fun names() = map.keys.toSet()
}

class InMemoryAlertCenter(private val clock: Clock = SystemClock) : AlertCenter {
    private val _alerts = MutableStateFlow<List<Alert>>(emptyList())
    private val _activity = MutableStateFlow<List<ActivityEntry>>(emptyList())
    override val alerts = _alerts.asStateFlow()
    override val activity = _activity.asStateFlow()
    override fun raise(title: String, level: AlertLevel, detail: String?, source: String?) {
        _alerts.update { (listOf(Alert(UUID.randomUUID().toString(), title, detail, level, clock.nowMs(), source = source)) + it).take(100) }
        log(title, if (level == AlertLevel.INFO) "info" else "alert-triangle")
    }
    override fun log(text: String, icon: String) = _activity.update { (listOf(ActivityEntry(text, clock.nowMs(), icon)) + it).take(80) }
    override fun markAllRead() = _alerts.update { l -> l.map { it.copy(read = true) } }
    override fun dismiss(id: String) = _alerts.update { l -> l.filterNot { it.id == id } }
    override fun clear() { _alerts.value = emptyList() }

    fun seed(alerts: List<Alert>, activity: List<ActivityEntry>) { _alerts.value = alerts; _activity.value = activity }
}

object NoTabletControl : TabletControl {
    override fun setBrightness(percent: Int) = Unit
}

private fun walk(v: Float, target: Float, jitter: Float, lo: Float, hi: Float) =
    (v + (target - v) * 0.25f + Random.nextFloat() * jitter * 2 - jitter).coerceIn(lo, hi)

/** A PC that behaves like the real one, including the boot sequence. */
class FakePcRepository(
    private val scope: CoroutineScope,
    private val launchNames: () -> Map<String, String> = { emptyMap() },
    startOn: Boolean = true,
) : PcRepository {
    private val disks = listOf(PcDisk("ssd", 289f, 466f), PcDisk("hdd", 652f, 1863f))
    private val tracks = listOf("Low Tide" to "Northbound", "Paper Lanterns" to "Hana Sato", "Signal Fires" to "The Marrow", "Glasshouse" to "Ivo & the Lakes")
    private var track = 0
    private val _state = MutableStateFlow(
        PcState(
            power = if (startOn) PcPower.ON else PcPower.OFF,
            agent = if (startOn) Link.CONNECTED else Link.OFFLINE,
            route = Route.LAN,
            hostname = "DESKTOP-HOME",
            audio = AudioState(38, false, "Loa", "spk", listOf(
                PcAudioDevice("spk", "Loa"), PcAudioDevice("hp", "Headphones (WH-1000XM5)"), PcAudioDevice("tv", "LG TV (NVIDIA High Definition Audio)"), PcAudioDevice("opt", "Realtek Digital Output (Realtek(R) Audio)"),
            )),
            media = MediaState(tracks[0].first, tracks[0].second, "Spotify", true, 41, 214),
            foreground = "VS Code", foregroundProcess = "Code.exe", foregroundSize = "1920x1080",
            openApps = listOf(PcApp("app_vs_code", "VS Code", true), PcApp("app_spotify", "Spotify", true)),
            cpuHistory = List(40) { Random.nextFloat() * 16 + 10 },
            gpuHistory = List(40) { Random.nextFloat() * 6 + 4 },
            lastSeenMs = System.currentTimeMillis(),
            screenPreviewAllowed = true,
            stats = if (startOn) PcStats(18f, 44f, 7f, 37f, 14f, 32f, 62f, 3200f, 400f, 3600L * 5 + 1234, disks) else null,
            powerDrawW = if (startOn) 128 else 2,
        ),
    )
    override val state = _state.asStateFlow()
    private var cpu = 18f; private var gpu = 7f; private var ram = 14f

    init {
        scope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
    }

    private fun tick() {
        val s = _state.value
        if (s.power != PcPower.ON) { _state.update { it.copy(stats = null, powerDrawW = if (it.power == PcPower.OFF) 2 else it.powerDrawW) }; return }
        val gaming = s.foreground == "Steam"
        cpu = walk(cpu, if (gaming) 52f else 16f, 6f, 2f, 99f)
        gpu = walk(gpu, if (gaming) 81f else 6f, 5f, 0f, 99f)
        ram = walk(ram, if (gaming) 21f else 14f, 0.3f, 6f, 31f)
        val media = s.media?.let { m ->
            if (!m.playing) m else {
                val pos = (m.positionSec ?: 0) + 1
                if (pos >= (m.durationSec ?: 200)) { track = (track + 1) % tracks.size; MediaState(tracks[track].first, tracks[track].second, "Spotify", true, 0, 180 + Random.nextInt(80)) }
                else m.copy(positionSec = pos)
            }
        }
        _state.update {
            it.copy(
                stats = PcStats(cpu, 36 + cpu * 0.45f, gpu, 34 + gpu * 0.42f, ram, 32f, 62f, 3200f + Random.nextFloat() * 900, 400f, 3600L * 5 + 1234, disks),
                cpuHistory = (it.cpuHistory + cpu).takeLast(60),
                gpuHistory = (it.gpuHistory + gpu).takeLast(60),
                powerDrawW = (95 + cpu * 0.9f + gpu * 2.4f).toInt(),
                media = media,
                lastSeenMs = System.currentTimeMillis(),
            )
        }
    }

    override suspend fun powerOn(): Result<Unit> {
        if (_state.value.power == PcPower.ON) return Result.success(Unit)
        val labels = listOf("Gửi Wake-on-LAN qua Home Assistant", "Gửi Wake-on-LAN từ tablet", "Khởi động Windows", "Nối agent Hearth")
        fun steps(done: Int, detail: String? = null) = labels.mapIndexed { i, l ->
            BootStep(l, when { i < done -> StepStatus.DONE; i == done -> StepStatus.RUNNING; else -> StepStatus.PENDING }, if (i == done - 1) detail else null)
        }
        _state.update { it.copy(power = PcPower.BOOTING, agent = Link.CONNECTING, bootSteps = steps(0)) }
        delay(900); _state.update { it.copy(bootSteps = steps(1), powerDrawW = 2) }
        delay(1400); _state.update { it.copy(bootSteps = steps(2, "68 W"), powerDrawW = 68) }
        delay(2600); _state.update { it.copy(bootSteps = steps(3), powerDrawW = 120) }
        delay(1600)
        _state.update { it.copy(power = PcPower.ON, agent = Link.CONNECTED, bootSteps = steps(4), foreground = "Desktop", foregroundProcess = "explorer.exe") }
        delay(2500)
        _state.update { it.copy(bootSteps = emptyList()) }
        return Result.success(Unit)
    }

    override suspend fun power(action: AgentPowerAction, delaySec: Int): Result<Unit> {
        if (!_state.value.isOn) return Result.failure(IllegalStateException("PC đang tắt"))
        when (action) {
            AgentPowerAction.SHUTDOWN, AgentPowerAction.RESTART -> {
                _state.update { it.copy(power = PcPower.SHUTTING_DOWN, agent = Link.OFFLINE) }
                scope.launch {
                    delay(3000)
                    _state.update { it.copy(power = PcPower.OFF, stats = null, powerDrawW = 2, media = it.media?.copy(playing = false)) }
                    if (action == AgentPowerAction.RESTART) { delay(1200); powerOn() }
                }
            }
            AgentPowerAction.SLEEP, AgentPowerAction.HIBERNATE -> _state.update { it.copy(power = PcPower.SLEEPING, agent = Link.OFFLINE, stats = null, powerDrawW = 6) }
            AgentPowerAction.LOCK, AgentPowerAction.LOGOFF, AgentPowerAction.MONITOR_OFF -> Unit
        }
        return Result.success(Unit)
    }

    override suspend fun shutdownIn(seconds: Int) = requireOn() ?: Result.success(_state.update { it.copy(shutdownAtMs = System.currentTimeMillis() + seconds * 1000L) })
    private val installed = listOf("Calculator", "Claude", "Discord", "Excel", "File Explorer", "Google Chrome", "Notepad", "Photoshop", "Spotify", "Steam", "Telegram", "Terminal", "VS Code", "Word", "Zalo").map { PcApp("app_" + it.lowercase().replace(' ', '_'), it) } + PcApp("app_web_youtube", "YouTube Music", web = true)
    override suspend fun apps() = requireOn()?.let { Result.failure(it.exceptionOrNull()!!) } ?: Result.success(installed.map { a -> a.copy(running = _state.value.openApps.orEmpty().any { it.id == a.id }) })
    override suspend fun openApp(id: String, name: String) = requireOn() ?: Result.success(_state.update { s -> s.inFront(name).copy(openApps = s.openApps.orEmpty().filter { it.id != id } + PcApp(id, name, true)) })
    override suspend fun closeApp(id: String, name: String) = requireOn() ?: Result.success(_state.update { s -> s.copy(openApps = s.openApps.orEmpty().filter { it.id != id }) })
    override suspend fun agentUpdate(check: Boolean) = requireOn()?.let { Result.failure(it.exceptionOrNull()!!) } ?: Result.success(dev.hearth.model.AgentUpdate("0.2.0"))
    override suspend fun installAgentUpdate() = requireOn() ?: Result.success(Unit)
    override suspend fun openLink(url: String) = requireOn() ?: Result.success(_state.update { it.inFront("Chrome") })
    override suspend fun cancelShutdown() = requireOn() ?: Result.success(_state.update { it.copy(shutdownAtMs = null) })

    private fun requireOn(): Result<Unit>? = if (_state.value.isOn) null else Result.failure(IllegalStateException("PC đang tắt"))

    override suspend fun setVolume(level: Int) = requireOn() ?: Result.success(_state.update { it.copy(audio = it.audio.copy(volume = level.coerceIn(0, 100), muted = false)) })
    override suspend fun setMuted(muted: Boolean) = requireOn() ?: Result.success(_state.update { it.copy(audio = it.audio.copy(muted = muted)) })
    override suspend fun setAudioDevice(id: String): Result<Unit> = requireOn() ?: runCatching {
        _state.update { s -> s.copy(audio = s.audio.copy(deviceId = id, device = s.audio.devices.first { it.id == id }.name)) }
    }
    override suspend fun media(cmd: MediaCmd) = requireOn() ?: Result.success(
        _state.update { s ->
            val m = s.media ?: return@update s
            when (cmd) {
                MediaCmd.PLAY_PAUSE -> s.copy(media = m.copy(playing = !m.playing))
                MediaCmd.NEXT, MediaCmd.PREV -> {
                    track = (track + if (cmd == MediaCmd.NEXT) 1 else tracks.size - 1) % tracks.size
                    s.copy(media = MediaState(tracks[track].first, tracks[track].second, "Spotify", true, 0, 200))
                }
                MediaCmd.STOP -> s.copy(media = m.copy(playing = false, positionSec = 0))
            }
        },
    )

    override suspend fun launch(id: String): Result<Unit> {
        requireOn()?.let { return it }
        delay(300)
        val name = launchNames()[id] ?: id
        _state.update { it.inFront(name) }
        return Result.success(Unit)
    }

    override suspend fun sendText(text: String) = requireOn() ?: Result.success(Unit)
    /** What was pressed, and for a knob how often. */
    val keys = mutableListOf<String>()
    override suspend fun sendKeys(combo: String, apps: List<String>) = requireOn() ?: Result.success(Unit).also { keys += combo }
    override fun turnKeys(combo: String, times: Int, apps: List<String>, at: PadSpot?) { keys += "$combo x$times" }
    override fun padHold(spot: PadSpot, keys: String?, button: String, regrip: Boolean, apps: List<String>) { this.keys += "hold ${keys.orEmpty()}+$button" }
    override fun padDrag(dx: Float, dy: Float) { if (dx != 0f || dy != 0f) keys += "drag" }
    override fun padDragTo(spot: PadSpot) { keys += "to ${"%.2f".format(java.util.Locale.ROOT, spot.x)}" }
    override fun padRelease() { keys += "release" }
    var mouseAt = PadSpot(0.2f, 0.7f)
    override suspend fun pointer() = Result.success((_state.value.foregroundProcess ?: "") to mouseAt)
    override suspend fun foregroundIcon(process: String): ByteArray? = null
    override suspend fun mediaArt(): ByteArray? = null
    private fun PcState.inFront(name: String) = copy(foreground = name, foregroundProcess = when (name) { "Excel" -> "EXCEL.EXE"; "Word" -> "WINWORD.EXE"; "Premiere Pro" -> "Adobe Premiere Pro.exe"; else -> "$name.exe" })
    override fun mouseMove(dx: Float, dy: Float) = Unit
    override fun click(button: MouseButton, double: Boolean) = Unit
    override fun scroll(dy: Float) = Unit
    override fun screenFrames(fps: Int): Flow<ByteArray> = emptyFlow()
    override suspend fun pair(host: String, port: Int, code: String, certSha256: String, deviceName: String): Result<Unit> {
        delay(800)
        return if (code.length == 6) Result.success(Unit) else Result.failure(IllegalArgumentException("Mã ghép nối gồm 6 chữ số"))
    }
    override suspend fun refresh() = Unit
    override suspend fun awaitAgent(timeoutSec: Int): Boolean =
        withTimeoutOrNull(timeoutSec * 1000L) { state.first { it.agent == Link.CONNECTED } } != null
}

/** Devices that respond instantly, with believable values. */
class FakeHomeRepository(config: () -> HearthConfig) : HomeRepository {
    override val link = MutableStateFlow(Link.CONNECTED).asStateFlow()
    private val _devices = MutableStateFlow(seed(config()))
    override val devices = _devices.asStateFlow()

    /** What a device reports, for tests. */
    fun set(id: String, change: (DeviceState) -> DeviceState) = _devices.update { m -> m + (id to change(m.getValue(id))) }

    private val list = listOf(
        HomeThing("person.an", "An", "home"), HomeThing("sensor.phone_battery", "iPhone Battery Level", "64", "%"), HomeThing("binary_sensor.front_door", "Cửa chính", "off"),
        HomeThing("sensor.bedroom_temperature", "Nhiệt độ phòng ngủ", "27.4", "°C"), HomeThing("sensor.bedroom_pm25", "PM2.5 phòng ngủ", "29", "µg/m³"), HomeThing("switch.porch", "Đèn cổng", "on"),
        HomeThing("script.water_plants", "Tưới cây", "off"), HomeThing("scene.movie", "Rạp phim", "unknown"), HomeThing("input_boolean.guest_mode", "Có khách", "off"), HomeThing("notify.iphone", "iPhone", "unknown"),
    )
    override val followed = MutableStateFlow(list.associate { it.id to it.state })
    /** What was run, for tests. */
    val ran = mutableListOf<String>()
    override suspend fun things() = Result.success(list.map { it.copy(state = followed.value[it.id] ?: it.state) })
    override suspend fun runThing(entityId: String, message: String?): Result<Unit> { ran += listOfNotNull(entityId, message).joinToString(" "); return Result.success(Unit) }

    private val _automations = MutableStateFlow(listOf(
        HaAutomation("automation.water_plants", "Tưới cây buổi sáng", true, lastRunMs = System.currentTimeMillis() - 9 * 3600_000L),
        HaAutomation("automation.goodnight", "Tắt hết đèn lúc đi ngủ", true, lastRunMs = System.currentTimeMillis() - 20 * 3600_000L),
        HaAutomation("automation.vacation", "Giả có người ở nhà", false),
    ))
    override val automations = _automations.asStateFlow()
    override suspend fun setAutomation(entityId: String, on: Boolean): Result<Unit> { _automations.update { l -> l.map { if (it.id == entityId) it.copy(enabled = on) else it } }; return Result.success(Unit) }

    private fun seed(c: HearthConfig): Map<String, DeviceState> = c.devices.associate { d ->
        val s = when (d.type) {
            DeviceType.LIGHT -> DeviceState(d.id, on = d.id in setOf("desk_lamp", "porch", "middle_light"), dimmable = (d.source as? DeviceSource.Ha)?.entityId?.startsWith("switch.") != true, brightness = if ((d.source as? DeviceSource.Ha)?.entityId?.startsWith("switch.") == true) null else 80, colorTempK = if (d.id == "porch") 2700 else 4200,
                controls = d.channels.mapIndexed { i, c -> DeviceControl(c.entityId, c.label, ControlKind.CHANNEL, if (i == 0) "on" else "off") })
            DeviceType.STRIP -> DeviceState(d.id, on = d.id == "desk_strip", brightness = 55, colorRgb = if (d.id == "desk_strip") 0xFF7A59 else 0x93B8FF,
                effect = "Solid", effects = listOf("Solid", "Breathe", "Rainbow", "Fire", "Candle"))
            DeviceType.PLUG -> DeviceState(d.id, on = d.id == "speaker_plug", powerW = if (d.id == "speaker_plug") 14.0 else 0.0)
            // The same readings and switches Xiaomi Home gives for a Smart Air Purifier 4 Pro and a Lumias F09.
            DeviceType.FAN -> DeviceState(d.id, on = true, speed = 37, speedLevels = 8, oscillating = false, mode = "Natural", modes = listOf("Natural", "Sleep", "Normal"),
                readings = listOf(Reading(ReadingKind.FAULT, "No Faults")),
                controls = listOf(
                    DeviceControl("light.nwt_lusf09_light", "Light", ControlKind.LIGHT, "off"),
                    DeviceControl("switch.nwt_lusf09_vertical", "Vertical", ControlKind.SWITCH, "off"),
                    DeviceControl("switch.nwt_lusf09_vertical_angle", "Vertical Angle", ControlKind.SELECT, "off", options = listOf("off", "on"), labels = listOf("45°", "90°"), gate = "switch.nwt_lusf09_vertical"),
                ))
            DeviceType.PURIFIER -> DeviceState(d.id, on = true, speed = 33, speedLevels = 3, mode = "Auto", modes = listOf("Auto", "Sleep", "Manual", "Level"), pm25 = 29, humidity = 41, currentTempC = 29.2,
                readings = listOf(
                    Reading(ReadingKind.PM25, "29", "µg/m³"), Reading(ReadingKind.PM10, "1", "µg/m³"), Reading(ReadingKind.AIR_QUALITY, "Good"), Reading(ReadingKind.TEMPERATURE, "29.2", "°C"), Reading(ReadingKind.HUMIDITY, "41", "%"),
                    Reading(ReadingKind.FILTER_LIFE, "99", "%"), Reading(ReadingKind.FILTER_DAYS, "291", "d"), Reading(ReadingKind.FILTER_USED, "15", "h"), Reading(ReadingKind.FAULT, "No Faults"),
                ),
                controls = listOf(
                    DeviceControl("number.vb4_favorite_level", "Favorite level", ControlKind.NUMBER, "11", max = 14.0),
                    DeviceControl("switch.vb4_negative_ion", "Negative ion", ControlKind.SWITCH, "on"),
                    DeviceControl("select.vb4_screen", "Screen Brightness", ControlKind.SELECT, "Dim", options = listOf("On", "Dim", "Off")),
                    DeviceControl("switch.vb4_alarm", "Alarm", ControlKind.SWITCH, "off"),
                    DeviceControl("switch.vb4_child_lock", "Physical Control Locked Child lock", ControlKind.SWITCH, "off"),
                    DeviceControl("select.vb4_unit", "Temperature Display Unit", ControlKind.SELECT, "Celsius", options = listOf("Celsius", "Fahrenheit")),
                ))
            DeviceType.CLIMATE -> DeviceState(d.id, on = false, targetTempC = 26.0, currentTempC = 29.5, humidity = 58, mode = "cool", modes = listOf("auto", "cool", "heat", "dry", "fan_only"),
                preset = "eco", presets = listOf("none", "home", "sleep", "eco", "comfort", "away"), fanMode = "medium", fanModes = listOf("auto", "low", "medium", "high"),
                controls = listOf("Auto", "Cool").map { DeviceControl("number.living_ac_${it.lowercase()}", it, ControlKind.NUMBER, "27", min = 16.0, max = 30.0, unit = "°C") })
            DeviceType.CAMERA -> DeviceState(d.id, available = d.id != "garage_cam", on = true, lastChangedMs = System.currentTimeMillis() - 4 * 60_000)
            DeviceType.SENSOR -> DeviceState(d.id, currentTempC = 27.4, humidity = 61)
            DeviceType.PHONE -> System.currentTimeMillis().let { now -> DeviceState(d.id, phone = PhoneState("home", 64, charging = true, focus = false, steps = 5_230, distanceM = 3_840, walkedAtMs = now, storageFreePercent = 49, heardAtMs = now - 6 * 60_000)) }
            DeviceType.SCENE_BUTTON -> DeviceState(d.id, on = false, mode = null)
        }
        d.id to s.copy(lastChangedMs = if (s.lastChangedMs == 0L) System.currentTimeMillis() - 30 * 60_000 else s.lastChangedMs)
    }

    override suspend fun send(deviceId: String, command: DeviceCommand): Result<Unit> {
        val cur = _devices.value[deviceId] ?: return Result.failure(IllegalArgumentException("Không có thiết bị"))
        if (!cur.available) return Result.failure(IllegalStateException("Thiết bị không phản hồi"))
        delay(120)
        val next = when (command) {
            is DeviceCommand.Power -> cur.withPower(command.on)
            DeviceCommand.Toggle -> cur.withPower(!cur.on)
            is DeviceCommand.Brightness -> cur.copy(on = command.percent > 0, brightness = command.percent)
            is DeviceCommand.ColorTemp -> cur.copy(on = true, colorTempK = command.kelvin, colorRgb = null)
            is DeviceCommand.Color -> cur.copy(on = true, colorRgb = command.rgb)
            is DeviceCommand.Effect -> cur.copy(on = true, effect = command.name)
            is DeviceCommand.Speed -> cur.copy(on = command.percent > 0, speed = command.percent)
            is DeviceCommand.Mode -> cur.copy(on = true, mode = command.name)
            is DeviceCommand.Preset -> cur.copy(preset = command.name)
            is DeviceCommand.FanMode -> cur.copy(fanMode = command.name)
            is DeviceCommand.Temperature -> cur.copy(on = true, targetTempC = command.celsius)
            is DeviceCommand.Press -> if (cur.modes.isNotEmpty()) cur.copy(lastPress = Pressed(command.buttonLabel, System.currentTimeMillis())) else cur.copy(on = !command.buttonLabel.contains("Tắt", true) && !command.buttonLabel.contains("off", true), mode = command.buttonLabel)
            is DeviceCommand.Oscillate -> cur.copy(oscillating = command.on)
            is DeviceCommand.Control -> cur.withControl(command.entityId, command.value)
        }.let { if (it.powerW != null) it.copy(powerW = if (it.on) 14.0 + Random.nextInt(4) else 0.0) else it }
        _devices.update { it + (deviceId to next.copy(lastChangedMs = System.currentTimeMillis())) }
        return Result.success(Unit)
    }

    override suspend fun refresh() = Unit
}

class FakeNetworkRepository(private val scope: CoroutineScope, config: () -> HearthConfig) : NetworkRepository {
    private val cfg = config
    private val _state = MutableStateFlow(
        NetState(
            internet = Health.UP, latencyMs = 17, latencyHistory = List(40) { 13 + Random.nextInt(9) },
            tailscale = Link.CONNECTED, atHome = true, wifiName = "Home-5G", publicIp = "203.0.113.x",
            peers = listOf(
                Peer("desktop-home", "100.101.4.12", "windows", true),
                Peer("hall-tablet", "100.88.20.3", "android", true, self = true),
                Peer("nas-01", "100.92.7.41", "linux", true),
                Peer("pixel-phone", "100.77.1.9", "android", true),
                Peer("old-laptop", "100.70.3.18", "windows", false, lastSeen = "3 ngày trước"),
            ),
            lan = listOf(
                LanDevice("Router", "192.168.1.1", null, true), LanDevice("DESKTOP-HOME", "192.168.1.20", null, true),
                LanDevice("nas-01", "192.168.1.30", null, true), LanDevice("Tablet", "192.168.1.41", null, true),
                LanDevice("ESP32 relay", "192.168.1.60", null, true), LanDevice("Camera nhà xe", "192.168.1.72", null, false),
            ),
            services = config().services.associate { s ->
                s.id to ServiceStatus(s.id, Health.UP, 6 + Random.nextInt(50), when (s.id) {
                    "adguard" -> "Chặn 18,4% hôm nay"; "syncthing" -> "4 thư mục đã đồng bộ"; "portainer" -> "14 container chạy"
                    "n8n" -> "9 workflow đang bật"; else -> null
                }, System.currentTimeMillis())
            },
            monitors = config().monitors.associate { m ->
                val hist = List(48) { Random.nextInt(60) != 0 }
                m.id to MonitorStatus(m.id, Health.UP, 140 + Random.nextInt(80), 0, hist, hist.count { it } * 100f / hist.size)
            },
            lastSpeed = SpeedResult(212.4, 96.1, 9, System.currentTimeMillis() - 3 * 3600_000),
        ),
    )
    override val state = _state.asStateFlow()

    init {
        scope.launch {
            while (isActive) {
                delay(2000)
                val l = 14 + Random.nextInt(8) + if (Random.nextInt(16) == 0) 20 + Random.nextInt(40) else 0
                _state.update { it.copy(latencyMs = l, latencyHistory = (it.latencyHistory + l).takeLast(60)) }
            }
        }
    }

    override fun speedTest(): Flow<SpeedProgress> = flow {
        var mbps = 0.0
        for (i in 1..20) { delay(150); mbps = 150 + Random.nextDouble(90.0); emit(SpeedProgress.Running("down", mbps, i / 40f)) }
        val down = mbps
        for (i in 1..20) { delay(150); mbps = 80 + Random.nextDouble(25.0); emit(SpeedProgress.Running("up", mbps, 0.5f + i / 40f)) }
        val r = SpeedResult(down, mbps, 9 + Random.nextInt(5), System.currentTimeMillis())
        _state.update { it.copy(lastSpeed = r) }
        emit(SpeedProgress.Done(r))
    }

    override suspend fun checkNow() { delay(400) }
}

class FakeActionRunner : ActionRunner {
    override suspend fun run(action: CustomAction): ActionResult {
        delay(450L + Random.nextInt(300))
        return ActionResult(true, 200, 312, action.successMessage, "{\"ok\":true}")
    }
    override fun curl(action: CustomAction, revealSecrets: Boolean) = CurlBuilder.build(action) { "<${it}>" }
}

class FakeWeatherRepository : WeatherRepository {
    override val weather = MutableStateFlow<Weather?>(Weather(31, 2, "Có mây", 33, 26, humidity = 68, feelsLikeC = 36, aqi = 58)).asStateFlow()
    override suspend fun refresh() = Unit
}

/** A believable week: meetings, a birthday, a trip over several days. */
class FakeCalendarRepository(now: java.time.LocalDateTime = dev.hearth.domain.calendarNow(System.currentTimeMillis())) : dev.hearth.domain.CalendarRepository {
    private val today = now.toLocalDate()
    private fun at(day: Long, from: String, to: String, cal: String, title: String, place: String? = null, text: String? = null) =
        dev.hearth.domain.CalendarEvent(cal, title, today.plusDays(day).atTime(java.time.LocalTime.parse(from)), today.plusDays(day).atTime(java.time.LocalTime.parse(to)), false, place, text, uid = "$cal/$day/$from")
    private fun days(day: Long, count: Long, cal: String, title: String, place: String? = null) =
        dev.hearth.domain.CalendarEvent(cal, title, today.plusDays(day).atStartOfDay(), today.plusDays(day + count).atStartOfDay(), true, place, uid = "$cal/$day/all")
    override val state = MutableStateFlow(
        dev.hearth.domain.CalendarState(
            // Two that do everything, one like Google through Home Assistant (added to and deleted from, not changed), and holidays only read.
            listOf("calendar.ca_nhan" to "Cá nhân", "calendar.cong_viec" to "Công việc").map { (id, n) -> dev.hearth.domain.CalendarInfo(id, n, canCreate = true, canUpdate = true, canDelete = true) } +
                dev.hearth.domain.CalendarInfo("calendar.gia_dinh", "Gia đình", canCreate = true, canDelete = true) + dev.hearth.domain.CalendarInfo("calendar.ngay_le", "Ngày lễ"),
            dev.hearth.domain.Calendars.merge(listOf(listOf(
                at(0, "23:00", "23:45", "calendar.ca_nhan", "Gọi video với Minh"),
                at(1, "09:00", "10:00", "calendar.cong_viec", "Họp tuần nhóm sản phẩm", "Phòng họp tầng 3", "Xem lại tiến độ tuần trước.\nMang theo bản mẫu mới."),
                at(1, "18:30", "20:00", "calendar.gia_dinh", "Ăn tối với gia đình", "Nhà bà ngoại"),
                days(2, 1, "calendar.gia_dinh", "Sinh nhật mẹ"),
                at(2, "14:00", "15:30", "calendar.cong_viec", "Duyệt thiết kế"),
                days(3, 3, "calendar.ca_nhan", "Đi Đà Lạt", "Đà Lạt"),
                at(6, "08:00", "08:30", "calendar.ca_nhan", "Khám răng", "Nha khoa Quận 3"),
                at(9, "10:00", "11:00", "calendar.cong_viec", "Gặp khách hàng"), days(11, 1, "calendar.ngay_le", "Ngày lễ"), at(-4, "10:00", "11:00", "calendar.cong_viec", "Báo cáo tháng"),
            ))),
            System.currentTimeMillis(),
        ),
    )
    override suspend fun refresh() = Unit
    private var made = 0
    private fun edit(f: (List<dev.hearth.domain.CalendarEvent>) -> List<dev.hearth.domain.CalendarEvent>) = state.update { it.copy(events = dev.hearth.domain.Calendars.merge(listOf(f(it.events)))) }
    override suspend fun create(calendarId: String, e: dev.hearth.domain.EventDraft): Result<Unit> {
        if (state.value.info(calendarId)?.canCreate != true) return Result.failure(IllegalStateException("Lịch này chỉ đọc"))
        val one = dev.hearth.domain.CalendarEvent(calendarId, e.title, e.start, e.end, e.allDay, e.location, e.description, uid = "new/${++made}")
        val from = e.start.toLocalDate()
        // A repeating event fills the year ahead.
        val all = e.repeat?.dates(from)?.takeWhile { it <= from.plusYears(1) }?.map { d ->
            val by = java.time.temporal.ChronoUnit.DAYS.between(from, d)
            one.copy(start = e.start.plusDays(by), end = e.end.plusDays(by), recurrenceId = d.toString(), repeats = true)
        }?.toList() ?: listOf(one)
        edit { it + all }
        return Result.success(Unit)
    }
    override suspend fun update(old: dev.hearth.domain.CalendarEvent, e: dev.hearth.domain.EventDraft): Result<Unit> {
        if (!state.value.canChange(old)) return Result.failure(IllegalStateException("Lịch này không cho sửa"))
        edit { l -> l.map { if (it.uid == old.uid && it.recurrenceId == old.recurrenceId) it.copy(title = e.title, start = e.start, end = e.end, allDay = e.allDay, location = e.location, description = e.description) else it } }
        return Result.success(Unit)
    }
    override suspend fun delete(e: dev.hearth.domain.CalendarEvent, series: Boolean): Result<Unit> {
        if (!state.value.canDelete(e)) return Result.failure(IllegalStateException("Lịch này không cho xóa"))
        edit { l -> l.filterNot { it.uid == e.uid && (series || it.recurrenceId == e.recurrenceId) } }
        return Result.success(Unit)
    }
}
