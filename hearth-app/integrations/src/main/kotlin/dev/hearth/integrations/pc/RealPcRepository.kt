package dev.hearth.integrations.pc

import dev.hearth.domain.AgentPowerAction
import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.MediaCmd
import dev.hearth.domain.MouseButton
import dev.hearth.domain.PcRepository
import dev.hearth.domain.SecretVault
import dev.hearth.integrations.Backoff
import dev.hearth.integrations.Http
import dev.hearth.model.AudioState
import dev.hearth.model.BlynkPowerMethod
import dev.hearth.model.BootStep
import dev.hearth.model.Link
import dev.hearth.model.MediaState
import dev.hearth.model.PadSpot
import dev.hearth.model.PcApp
import dev.hearth.model.PcAudioDevice
import dev.hearth.model.PcConfig
import dev.hearth.model.PcDisk
import dev.hearth.model.PcPower
import dev.hearth.model.PcState
import dev.hearth.model.PcStats
import dev.hearth.model.PowerSource
import dev.hearth.model.Route
import dev.hearth.model.StepStatus
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The real PC. Talks to the Hearth agent for everything once Windows is up. Wake-on-LAN turns it on, sent by
 * Home Assistant and, at home, by the tablet. Blynk (the ESP's V0 switch) is one more way, for those who set it up.
 *
 * Power state, in order: agent heartbeat, smart-plug watts through Home Assistant, a LAN reachability check,
 * then Blynk V0 written back by the ESP.
 */
class RealPcRepository(
    private val scope: CoroutineScope,
    private val config: ConfigRepository,
    private val vault: SecretVault,
    private val blynk: BlynkClient,
    private val atHome: StateFlow<Boolean>,
    private val plugWatts: () -> Double?,
    private val backoff: () -> Backoff,
    private val agentBuilder: (baseUrl: String, certSha256: String) -> HttpClient = { _, cert -> Http.pinnedClient(cert) },
    private val lanWake: suspend (PcConfig, mac: String) -> Unit = { p, mac -> WolSender.send(mac, p.wolBroadcast, p.wolPort) },
    /** Asks Home Assistant to wake the PC. Tried only once it has a token. */
    private val haWake: suspend (PcConfig, mac: String) -> Unit,
) : PcRepository {
    private val _state = MutableStateFlow(PcState())
    override val state: StateFlow<PcState> = _state.asStateFlow()
    private val outgoing = Channel<String>(64, BufferOverflow.DROP_OLDEST)
    private val frames = MutableSharedFlow<ByteArray>(replay = 1, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var client: AgentClient? = null
    private var clientKey: String? = null
    private var jobs = listOf<Job>()
    @Volatile private var booting = false

    private val conn get() = config.config.value.connections
    private val pcCfg get() = config.config.value.pc

    fun start() {
        stop()
        jobs = listOf(scope.launch { agentLoop() }, scope.launch { fallbackLoop() })
    }

    fun stop() { jobs.forEach { it.cancel() }; jobs = emptyList() }

    private fun hosts(): List<Pair<String, Route>> {
        val lan = conn.agentLanHost.takeIf { it.isNotBlank() }?.let { it to Route.LAN }
        val ts = conn.agentTailscaleHost.takeIf { it.isNotBlank() }?.let { it to Route.TAILSCALE }
        return if (atHome.value) listOfNotNull(lan, ts) else listOfNotNull(ts, lan)
    }

    private fun clientFor(host: String): AgentClient? {
        val cert = conn.agentCertSha256.takeIf { it.isNotBlank() } ?: return null
        val base = "https://$host:${conn.agentPort}"
        val key = "$base|$cert"
        if (key != clientKey) {
            client = AgentClient(agentBuilder(base, cert), base) { vault.get(conn.agentToken.name) }
            clientKey = key
        }
        return client
    }

    private fun paired() = conn.agentCertSha256.isNotBlank() && !vault.get(conn.agentToken.name).isNullOrBlank() && hosts().isNotEmpty()

    private suspend fun agentLoop() {
        val b = backoff()
        while (scope.isActive) {
            if (!paired()) { _state.update { it.copy(agent = Link.NOT_SET_UP) }; delay(5_000); continue }
            var connected = false
            for ((host, route) in hosts()) {
                val c = clientFor(host) ?: continue
                try {
                    _state.update { it.copy(agent = Link.CONNECTING) }
                    val info = c.info()
                    _state.update { it.copy(agent = Link.CONNECTED, power = PcPower.ON, route = route, hostname = info.hostname, screenPreviewAllowed = info.screenPreview, lastSeenMs = now()) }
                    connected = true; b.reset()
                    keepLaunchList(info.launch)
                    c.stream(outgoing) { onEvent(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                if (connected) break
            }
            if (_state.value.agent == Link.CONNECTED || _state.value.agent == Link.CONNECTING) {
                _state.update { it.copy(agent = Link.OFFLINE, stats = null, route = Route.NONE, shutdownAtMs = null, openApps = null) }
            }
            delay(if (booting) 2_000 else b.next())
        }
    }

    /** Saves the agent's launch list when it changed. A failed save must not drop the connection. */
    private suspend fun keepLaunchList(items: List<AgentLaunchItem>) {
        if (mergeLaunch(config.config.value.launch, items) == config.config.value.launch) return
        try {
            config.update { it.copy(launch = mergeLaunch(it.launch, items)) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun onEvent(e: AgentEvent) {
        val t = now()
        when (e) {
            is AgentEvent.Hello -> _state.update { it.copy(hostname = e.hostname, screenPreviewAllowed = e.screenPreview, lastSeenMs = t) }
            is AgentEvent.Stats -> _state.update {
                val s = e.stats
                it.copy(
                    power = PcPower.ON, lastSeenMs = t,
                    stats = PcStats(s.cpu, s.cpuTemp, s.gpu, s.gpuTemp, s.ramUsedGb, s.ramTotalGb, s.diskPercent, s.netDownKbps, s.netUpKbps, s.uptimeSec, s.disks.map { d -> PcDisk(d.kind, d.totalGb - d.freeGb, d.totalGb) }),
                    cpuHistory = (it.cpuHistory + s.cpu).takeLast(60),
                    gpuHistory = (it.gpuHistory + (s.gpu ?: 0f)).takeLast(60),
                )
            }
            is AgentEvent.Foreground -> _state.update { it.copy(foreground = e.app, foregroundProcess = e.process, foregroundLocked = e.locked, foregroundSize = e.size) }
            is AgentEvent.Audio -> _state.update { it.copy(audio = e.audio.toState()) }
            is AgentEvent.Media -> _state.update { it.copy(media = e.media?.let { m -> MediaState(m.title, m.artist, m.app, m.playing, m.positionSec, m.durationSec, positionAtMs = System.currentTimeMillis(), artKey = m.art) }) }
            is AgentEvent.Power -> if (e.state == "shutting_down") _state.update { it.copy(power = PcPower.SHUTTING_DOWN) } else if (e.state == "sleeping") _state.update { it.copy(power = PcPower.SLEEPING) }
            is AgentEvent.Timer -> _state.update { it.copy(shutdownAtMs = e.inSec?.let { s -> t + s * 1000L }) }
            is AgentEvent.Apps -> _state.update { it.copy(openApps = e.open.map { a -> PcApp(a.id, a.name, true) }) }
            is AgentEvent.Screen -> frames.tryEmit(e.jpeg)
        }
    }

    /** When the agent is silent, works out whether the PC is on from Blynk, the plug and the LAN. */
    private suspend fun fallbackLoop() {
        var lastBlynk = 0L
        var goneSince: Long? = null
        while (scope.isActive) {
            delay(if (booting) 5_000 else 15_000)
            val s = _state.value
            if (s.agent == Link.CONNECTED) { goneSince = null; continue }
            val sources = pcCfg.powerSources
            var on: Boolean? = null
            // Free sources first. Blynk Free allows 30k messages a month, so it is asked only when nothing else can tell.
            if (PowerSource.PLUG_WATTS in sources) on = plugWatts()?.let { it >= pcCfg.plugOnWatts }
            if (on == null && PowerSource.PING in sources && atHome.value) pcCfg.lanIp?.let { ip -> on = Reach.hostUp(ip) }
            if (on == null && PowerSource.BLYNK_STATE in sources && blynk.hasToken()) {
                val gap = if (booting) 10_000L else pcCfg.blynkPollSec * 1000L
                if (now() - lastBlynk >= gap) {
                    lastBlynk = now()
                    on = runCatching { blynk.read(pcCfg.blynkPowerPin) }.getOrNull()?.let { it == "1" }
                }
            }
            if (on == true) goneSince = null else if (on == false && goneSince == null) goneSince = now()
            // A restart is also off for a moment, so shutting down only becomes off once it lasts.
            val stayedOff = on == false && goneSince?.let { now() - it >= OFF_AFTER_MS } == true
            val w = plugWatts()?.toInt()
            _state.update { cur ->
                val power = when {
                    cur.power == PcPower.SHUTTING_DOWN && stayedOff -> PcPower.OFF
                    cur.power == PcPower.BOOTING || cur.power == PcPower.SHUTTING_DOWN -> cur.power
                    on == true -> PcPower.ON
                    on == false -> if (cur.power == PcPower.SLEEPING) PcPower.SLEEPING else PcPower.OFF
                    else -> cur.power
                }
                cur.copy(power = power, powerDrawW = w ?: cur.powerDrawW)
            }
        }
    }

    private class Wake(val label: String, val sent: String, val send: suspend () -> Unit)

    /** Every way to turn the PC on that is set up, in the order they are tried. */
    private fun wakes(): List<Wake> {
        val p = pcCfg
        val lan = p.wolMac?.let { mac ->
            listOfNotNull(
                Wake("Gửi Wake-on-LAN qua Home Assistant", "Home Assistant đã gửi") { haWake(p, mac) }.takeIf { !vault.get(conn.haToken.name).isNullOrBlank() },
                Wake("Gửi Wake-on-LAN từ tablet", "Đã gửi gói magic") { lanWake(p, mac) }.takeIf { atHome.value },
            )
        }.orEmpty()
        if (!blynk.hasToken()) return lan
        val pulse = p.blynkMethod == BlynkPowerMethod.RELAY_PULSE
        val esp = Wake("Gửi lệnh bật qua Blynk ${p.blynkPowerPin}", "ESP đã nhận") {
            blynk.write(p.blynkPowerPin, "1")
            if (pulse) { delay(p.pulseMs.toLong()); blynk.write(p.blynkPowerPin, "0") }
        }
        // A pulse presses the power button, which would turn off a PC that Wake-on-LAN has just started.
        return if (pulse) listOf(esp) + lan else lan + esp
    }

    override suspend fun powerOn(): Result<Unit> {
        if (_state.value.agent == Link.CONNECTED) return Result.success(Unit)
        val wakes = wakes()
        if (wakes.isEmpty()) return Result.failure(IllegalStateException(
            if (pcCfg.wolMac == null) "Chưa có cách bật PC. Nhập MAC của PC ở Thiết lập PC." else "Tablet đang ở ngoài. Cần token Home Assistant để bật PC từ xa."
        ))
        booting = true
        try {
            // One way failing doesn't matter while another gets through, so each keeps its own result.
            val tried = mutableListOf<BootStep>()
            fun show(vararg rest: BootStep) = _state.update { it.copy(power = PcPower.BOOTING, bootSteps = tried + rest) }
            val power = "Chờ PC có điện"
            val agent = "Chờ agent Hearth kết nối"
            var sent = false
            wakes.forEachIndexed { i, w ->
                show(BootStep(w.label, StepStatus.RUNNING), *wakes.drop(i + 1).map { BootStep(it.label, StepStatus.PENDING) }.toTypedArray(), BootStep(power, StepStatus.PENDING), BootStep(agent, StepStatus.PENDING))
                val why = try {
                    if (withTimeoutOrNull(WAKE_TIMEOUT_MS) { w.send(); true } == true) null else "Không trả lời"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.message ?: "Không gửi được"
                }
                if (why == null) sent = true
                tried += BootStep(w.label, if (why == null) StepStatus.DONE else StepStatus.FAILED, why ?: w.sent)
            }

            if (!sent) {
                _state.update { it.copy(power = PcPower.OFF, bootSteps = tried.toList()) }
                return Result.failure(IllegalStateException("Không gửi được lệnh bật. ${tried.first().detail}"))
            }
            show(BootStep(power, StepStatus.RUNNING), BootStep(agent, StepStatus.PENDING))

            val deadline = now() + pcCfg.bootTimeoutSec * 1000L
            // Wait for power: agent, the LAN, the plug, or Blynk V0 (read every 10 s while booting).
            while (now() < deadline && _state.value.agent != Link.CONNECTED) {
                val up = (pcCfg.lanIp?.takeIf { atHome.value }?.let { Reach.hostUp(it, timeoutMs = 600) } == true) ||
                    runCatching { blynk.read(pcCfg.blynkPowerPin) == "1" }.getOrDefault(false) ||
                    (plugWatts()?.let { it >= pcCfg.plugOnWatts } == true)
                if (up) break
                delay(10_000)
            }
            val powered = BootStep(power, StepStatus.DONE, plugWatts()?.let { w -> "${w.toInt()} W" })
            show(powered, BootStep(agent, StepStatus.RUNNING))
            val ok = withTimeoutOrNull((deadline - now()).coerceAtLeast(5_000)) { state.first { it.agent == Link.CONNECTED } } != null
            return if (ok) {
                _state.update { it.copy(power = PcPower.ON, bootSteps = tried + powered + BootStep(agent, StepStatus.DONE)) }
                scope.launch { delay(3_000); _state.update { it.copy(bootSteps = emptyList()) } }
                Result.success(Unit)
            } else {
                _state.update { it.copy(power = PcPower.UNKNOWN, bootSteps = tried + powered + BootStep(agent, StepStatus.FAILED, "Agent chưa trả lời sau ${pcCfg.bootTimeoutSec}s")) }
                Result.failure(IllegalStateException("PC không phản hồi sau ${pcCfg.bootTimeoutSec} giây"))
            }
        } finally {
            booting = false
        }
    }

    override suspend fun power(action: AgentPowerAction, delaySec: Int): Result<Unit> {
        val c = client
        if (c != null && _state.value.agent == Link.CONNECTED) {
            return runCatching { c.power(action.wire, delaySec) }.onSuccess {
                when (action) {
                    AgentPowerAction.SHUTDOWN, AgentPowerAction.RESTART -> _state.update { it.copy(power = PcPower.SHUTTING_DOWN) }
                    AgentPowerAction.SLEEP, AgentPowerAction.HIBERNATE -> _state.update { it.copy(power = PcPower.SLEEPING) }
                    else -> Unit
                }
            }
        }
        // Agent is unreachable: shutdown still works through the ESP (V0 = 0 sends its UDP shutdown packet).
        if (action == AgentPowerAction.SHUTDOWN && blynk.hasToken() && pcCfg.blynkMethod == BlynkPowerMethod.SWITCH) {
            return runCatching { blynk.write(pcCfg.blynkPowerPin, "0") }.onSuccess { _state.update { it.copy(power = PcPower.SHUTTING_DOWN) } }
        }
        return Result.failure(IllegalStateException("Agent trên PC chưa kết nối"))
    }

    private suspend fun withAgent(block: suspend (AgentClient) -> Unit): Result<Unit> {
        val c = client ?: return Result.failure(IllegalStateException("Chưa ghép nối PC"))
        if (_state.value.agent != Link.CONNECTED) return Result.failure(IllegalStateException("Agent trên PC chưa kết nối"))
        return runCatching { block(c) }
    }

    override suspend fun shutdownIn(seconds: Int) = withAgent { it.shutdownIn(seconds) }
        .onSuccess { _state.update { s -> s.copy(shutdownAtMs = now() + seconds * 1000L) } }

    override suspend fun cancelShutdown() = withAgent { it.cancelShutdown() }
        .onSuccess { _state.update { s -> s.copy(shutdownAtMs = null) } }

    override suspend fun setVolume(level: Int) = withAgent { it.audio(AgentAudioSet(volume = level.coerceIn(0, 100))) }
        .onSuccess { _state.update { s -> s.copy(audio = s.audio.copy(volume = level, muted = false)) } }

    override suspend fun setMuted(muted: Boolean) = withAgent { it.audio(AgentAudioSet(muted = muted)) }
        .onSuccess { _state.update { s -> s.copy(audio = s.audio.copy(muted = muted)) } }

    // Each device has a volume of its own, so the answer is taken whole.
    override suspend fun setAudioDevice(id: String) = withAgent { c ->
        val audio = c.audio(AgentAudioSet(deviceId = id)).toState()
        _state.update { s -> s.copy(audio = audio) }
    }

    private fun AgentAudio.toState() = AudioState(volume, muted, device, deviceId, devices.orEmpty().map { PcAudioDevice(it.id, it.name) })

    override suspend fun media(cmd: MediaCmd) = withAgent { it.media(cmd.name.lowercase()) }
    override suspend fun launch(id: String) = withAgent { it.launch(id) }
    override suspend fun apps(): Result<List<PcApp>> {
        var list = emptyList<PcApp>()
        return withAgent { c -> list = c.apps().map { PcApp(it.id, it.name, it.running, it.web) } }.map { list }
    }
    override suspend fun openApp(id: String, name: String) = withAgent { it.openApp(id, name) }
    override suspend fun closeApp(id: String, name: String) = withAgent { if (it.closeApp(id, name).stillOpen > 0) error("Không tắt được $name trên PC, có thể app đang hỏi lại, hoặc chạy bằng quyền quản trị") }
    override suspend fun agentUpdate(check: Boolean): Result<dev.hearth.model.AgentUpdate> {
        var got: dev.hearth.model.AgentUpdate? = null
        return withAgent { c -> got = if (check) c.checkUpdate() else c.update() }.map { got!! }
    }
    override suspend fun installAgentUpdate() = withAgent { it.installUpdate() }
    override suspend fun openLink(url: String) = withAgent { it.openLink(url) }
    override suspend fun sendText(text: String) = withAgent { it.text(text.take(2000)) }
    override suspend fun sendKeys(combo: String, apps: List<String>) = withAgent { it.keys(combo, apps) }
    override fun turnKeys(combo: String, times: Int, apps: List<String>, at: PadSpot?) =
        send(buildJsonObject { put("t", "keys"); put("combo", combo); put("times", times); put("apps", JsonArray(apps.map { JsonPrimitive(it) })); at?.let { put("x", it.x); put("y", it.y) } }.toString())
    override fun padHold(spot: PadSpot, keys: String?, button: String, regrip: Boolean, apps: List<String>) = send(buildJsonObject {
        put("t", "hold"); put("x", spot.x); put("y", spot.y); keys?.let { put("keys", it) }; put("button", button); put("regrip", regrip); put("apps", JsonArray(apps.map { JsonPrimitive(it) }))
    }.toString())
    override fun padDrag(dx: Float, dy: Float) = send(buildJsonObject { put("t", "drag"); put("dx", dx); put("dy", dy) }.toString())
    override fun padDragTo(spot: PadSpot) = send(buildJsonObject { put("t", "drag"); put("x", spot.x); put("y", spot.y) }.toString())
    override fun padRelease() = send(buildJsonObject { put("t", "release") }.toString())
    override suspend fun pointer(): Result<Pair<String, PadSpot>> {
        var at: Pair<String, PadSpot>? = null
        return withAgent { at = it.pointer().let { p -> p.process to PadSpot(p.x, p.y) } }.map { at!! }
    }
    override suspend fun mediaArt(): ByteArray? {
        var art: ByteArray? = null
        withAgent { art = it.mediaArt() }
        return art
    }
    override suspend fun foregroundIcon(process: String): ByteArray? {
        var png: ByteArray? = null
        withAgent { png = it.foregroundIcon(process) }
        return png
    }

    private fun send(json: String) { if (_state.value.agent == Link.CONNECTED) outgoing.trySend(json) }

    override fun mouseMove(dx: Float, dy: Float) = send(buildJsonObject { put("t", "mouse"); put("dx", dx); put("dy", dy) }.toString())
    override fun click(button: MouseButton, double: Boolean) = send(buildJsonObject { put("t", "click"); put("button", button.name.lowercase()); put("double", double) }.toString())
    override fun scroll(dy: Float) = send(buildJsonObject { put("t", "scroll"); put("dy", dy) }.toString())

    override fun screenFrames(fps: Int): Flow<ByteArray> = frames
        .onStart { send(buildJsonObject { put("t", "screen"); put("on", true); put("fps", fps.coerceIn(1, 2)) }.toString()) }
        .onCompletion { send(buildJsonObject { put("t", "screen"); put("on", false) }.toString()) }

    override suspend fun pair(host: String, port: Int, code: String, certSha256: String, deviceName: String): Result<Unit> = runCatching {
        val base = "https://$host:$port"
        val c = AgentClient(agentBuilder(base, certSha256), base) { null }
        val r = c.pair(code, deviceName)
        vault.put(conn.agentToken.name, r.token)
        config.update { cfg ->
            val isTs = host.startsWith("100.") || host.endsWith(".ts.net")
            cfg.copy(connections = cfg.connections.copy(
                agentCertSha256 = certSha256, agentPort = port,
                agentLanHost = if (!isTs) host else cfg.connections.agentLanHost,
                agentTailscaleHost = if (isTs) host else cfg.connections.agentTailscaleHost,
            ))
        }
        clientKey = null
    }

    /** Asks the agent again for what it only tells on connecting: its settings and launch list can change while connected. */
    override suspend fun refresh() {
        val info = try {
            client?.info()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return
        _state.update { it.copy(hostname = info.hostname, screenPreviewAllowed = info.screenPreview) }
        keepLaunchList(info.launch)
    }

    override suspend fun awaitAgent(timeoutSec: Int): Boolean =
        withTimeoutOrNull(timeoutSec * 1000L) { state.first { it.agent == Link.CONNECTED } } != null

    suspend fun tailscalePeers(): AgentTailscale? = if (_state.value.agent == Link.CONNECTED) runCatching { client?.tailscale() }.getOrNull() else null

    private fun now() = System.currentTimeMillis()

    private companion object { const val OFF_AFTER_MS = 60_000L; const val WAKE_TIMEOUT_MS = 8_000L }
}
