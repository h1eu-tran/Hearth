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
import dev.hearth.model.PcApp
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The real PC. Talks to the Hearth agent for everything once Windows is up, and to Blynk
 * (the ESP's V0 switch) and Wake-on-LAN to turn it on.
 *
 * Power state, in order of trust: agent heartbeat, Blynk V0 written back by the ESP,
 * smart-plug watts through Home Assistant, then a LAN reachability check.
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
                    stats = PcStats(s.cpu, s.cpuTemp, s.gpu, s.gpuTemp, s.ramUsedGb, s.ramTotalGb, s.diskPercent, s.netDownKbps, s.netUpKbps, s.uptimeSec),
                    cpuHistory = (it.cpuHistory + s.cpu).takeLast(60),
                    gpuHistory = (it.gpuHistory + (s.gpu ?: 0f)).takeLast(60),
                )
            }
            is AgentEvent.Foreground -> _state.update { it.copy(foreground = e.app) }
            is AgentEvent.Audio -> _state.update { it.copy(audio = AudioState(e.audio.volume, e.audio.muted, e.audio.device)) }
            is AgentEvent.Media -> _state.update { it.copy(media = e.media?.let { m -> MediaState(m.title, m.artist, m.app, m.playing, m.positionSec, m.durationSec) }) }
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

    private fun steps(labels: List<String>, done: Int, failedAt: Int? = null, detail: String? = null) = labels.mapIndexed { i, l ->
        BootStep(l, when {
            failedAt == i -> StepStatus.FAILED
            i < done -> StepStatus.DONE
            i == done -> StepStatus.RUNNING
            else -> StepStatus.PENDING
        }, if (i == (failedAt ?: (done - 1))) detail else null)
    }

    override suspend fun powerOn(): Result<Unit> {
        if (_state.value.agent == Link.CONNECTED) return Result.success(Unit)
        val labels = listOf("Gửi lệnh bật qua Blynk ${pcCfg.blynkPowerPin}", "Gửi Wake-on-LAN từ tablet", "Chờ PC có điện", "Chờ agent Hearth kết nối")
        booting = true
        try {
            _state.update { it.copy(power = PcPower.BOOTING, bootSteps = steps(labels, 0)) }
            var sent = false
            if (blynk.hasToken()) {
                val r = runCatching {
                    blynk.write(pcCfg.blynkPowerPin, "1")
                    if (pcCfg.blynkMethod == BlynkPowerMethod.RELAY_PULSE) { delay(pcCfg.pulseMs.toLong()); blynk.write(pcCfg.blynkPowerPin, "0") }
                }
                sent = r.isSuccess
                _state.update { it.copy(bootSteps = steps(labels, 1, detail = if (sent) "ESP đã nhận" else r.exceptionOrNull()?.message)) }
            } else _state.update { it.copy(bootSteps = steps(labels, 1, detail = "Chưa nhập token Blynk, bỏ qua")) }

            val mac = pcCfg.wolMac
            if (mac != null && atHome.value) {
                runCatching { WolSender.send(mac, pcCfg.wolBroadcast, pcCfg.wolPort) }.onSuccess { sent = true }
                _state.update { it.copy(bootSteps = steps(labels, 2, detail = "Đã gửi gói magic")) }
            } else _state.update { it.copy(bootSteps = steps(labels, 2, detail = if (mac == null) "Chưa nhập MAC" else "Không ở nhà, bỏ qua")) }

            if (!sent) {
                _state.update { it.copy(power = PcPower.OFF, bootSteps = steps(labels, 2, failedAt = 1, detail = "Không gửi được lệnh bật nào")) }
                return Result.failure(IllegalStateException("Không gửi được lệnh bật. Kiểm tra token Blynk hoặc MAC."))
            }

            val deadline = now() + pcCfg.bootTimeoutSec * 1000L
            // Wait for power: agent, Blynk V0 (polled every 10 s while booting) or the LAN.
            while (now() < deadline && _state.value.agent != Link.CONNECTED) {
                val up = (pcCfg.lanIp?.takeIf { atHome.value }?.let { Reach.hostUp(it, timeoutMs = 600) } == true) ||
                    runCatching { blynk.read(pcCfg.blynkPowerPin) == "1" }.getOrDefault(false) ||
                    (plugWatts()?.let { it >= pcCfg.plugOnWatts } == true)
                if (up) break
                delay(10_000)
            }
            _state.update { it.copy(bootSteps = steps(labels, 3, detail = plugWatts()?.let { w -> "${w.toInt()} W" })) }
            val ok = withTimeoutOrNull((deadline - now()).coerceAtLeast(5_000)) { state.first { it.agent == Link.CONNECTED } } != null
            return if (ok) {
                _state.update { it.copy(power = PcPower.ON, bootSteps = steps(labels, 4)) }
                scope.launch { delay(3_000); _state.update { it.copy(bootSteps = emptyList()) } }
                Result.success(Unit)
            } else {
                _state.update { it.copy(power = PcPower.UNKNOWN, bootSteps = steps(labels, 3, failedAt = 3, detail = "Agent chưa trả lời sau ${pcCfg.bootTimeoutSec}s")) }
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

    override suspend fun media(cmd: MediaCmd) = withAgent { it.media(cmd.name.lowercase()) }
    override suspend fun launch(id: String) = withAgent { it.launch(id) }
    override suspend fun apps(): Result<List<PcApp>> {
        var list = emptyList<PcApp>()
        return withAgent { c -> list = c.apps().map { PcApp(it.id, it.name, it.running) } }.map { list }
    }
    override suspend fun openApp(id: String, name: String) = withAgent { it.openApp(id, name) }
    override suspend fun closeApp(id: String, name: String) = withAgent { if (it.closeApp(id, name).stillOpen > 0) error("Không tắt được $name trên PC, có thể app đang chạy bằng quyền quản trị") }
    override suspend fun openLink(url: String) = withAgent { it.openLink(url) }
    override suspend fun sendText(text: String) = withAgent { it.text(text.take(2000)) }
    override suspend fun sendKeys(combo: String) = withAgent { it.keys(combo) }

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

    private companion object { const val OFF_AFTER_MS = 60_000L }
}
