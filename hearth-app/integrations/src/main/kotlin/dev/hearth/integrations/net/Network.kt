package dev.hearth.integrations.net

import dev.hearth.domain.AlertCenter
import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.CurlBuilder
import dev.hearth.domain.MonitorHistory
import dev.hearth.domain.NetworkRepository
import dev.hearth.domain.SecretResolver
import dev.hearth.integrations.WireJson
import dev.hearth.integrations.pc.AgentTailscale
import dev.hearth.integrations.pc.Reach
import dev.hearth.model.AlertLevel
import dev.hearth.model.Health
import dev.hearth.model.Link
import dev.hearth.model.Monitor
import dev.hearth.model.MonitorStatus
import dev.hearth.model.NetState
import dev.hearth.model.Peer
import dev.hearth.model.Service
import dev.hearth.model.ServiceKind
import dev.hearth.model.ServiceStatus
import dev.hearth.model.SpeedProgress
import dev.hearth.model.SpeedResult
import dev.hearth.model.liveServices
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Health checks for self-hosted services. Deep adapters add a short detail line; anything else is a plain HTTP check. */
class ServiceProbe(private val http: HttpClient, private val secrets: SecretResolver) {
    suspend fun check(s: Service): ServiceStatus {
        val t0 = System.currentTimeMillis()
        val headers = CurlBuilder.headers(dev.hearth.model.CustomAction("probe", s.name, url = s.url, auth = s.auth)) { secrets.get(it) }
        val (path, detail) = when (s.kind) {
            ServiceKind.ADGUARD -> "/control/stats" to { body: String ->
                val o = WireJson.parseToJsonElement(body).jsonObject
                val q = o["num_dns_queries"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val b = o["num_blocked_filtering"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                if (q > 0) "Chặn %.1f%%".format(b * 100 / q) else null
            }
            ServiceKind.SYNCTHING -> "/rest/noauth/health" to { _: String -> null }
            ServiceKind.JELLYFIN -> "/System/Info/Public" to { body: String ->
                WireJson.parseToJsonElement(body).jsonObject["Version"]?.jsonPrimitive?.contentOrNull?.let { "Phiên bản $it" }
            }
            ServiceKind.PORTAINER -> "/api/status" to { body: String ->
                WireJson.parseToJsonElement(body).jsonObject["Version"]?.jsonPrimitive?.contentOrNull?.let { "Portainer $it" }
            }
            ServiceKind.N8N -> "/healthz" to { _: String -> null }
            ServiceKind.HOME_ASSISTANT -> "/manifest.json" to { _: String -> null }
            ServiceKind.FRIGATE -> "/api/version" to { body: String -> "Frigate ${body.trim().trim('"')}" }
            ServiceKind.GENERIC -> "" to { _: String -> null }
        }
        return try {
            val r = http.get(s.url.trimEnd('/') + path) { headers.forEach { (k, v) -> header(k, v) } }
            val ms = (System.currentTimeMillis() - t0).toInt()
            val code = r.status.value
            when {
                code in 200..299 -> ServiceStatus(s.id, Health.UP, ms, runCatching { detail(r.bodyAsText()) }.getOrNull(), System.currentTimeMillis())
                code == 401 || code == 403 -> ServiceStatus(s.id, Health.DEGRADED, ms, "Đang chạy, nhưng sai thông tin đăng nhập", System.currentTimeMillis())
                else -> ServiceStatus(s.id, Health.DEGRADED, ms, "Trả lỗi $code", System.currentTimeMillis())
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            ServiceStatus(s.id, Health.DOWN, null, "Không phản hồi", System.currentTimeMillis())
        }
    }

    suspend fun checkMonitor(m: Monitor): Pair<Boolean, Int?> {
        val t0 = System.currentTimeMillis()
        return try {
            val r = http.request(m.url) { method = HttpMethod.parse(m.method.name) }
            (r.status.value == m.expectStatus) to (System.currentTimeMillis() - t0).toInt()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { false to null }
    }
}

/** Speed test against Cloudflare's public endpoints, no key needed. */
class SpeedTest(private val http: HttpClient) {
    fun run(): Flow<SpeedProgress> = flow {
        try {
            val ping = Reach.tcpLatency("speed.cloudflare.com", 443)
            val downBytes = 25_000_000L
            val t0 = System.nanoTime()
            var got = 0L
            val r = http.get("https://speed.cloudflare.com/__down?bytes=$downBytes")
            val ch = r.bodyAsChannel()
            val buf = ByteArray(64 * 1024)
            var lastEmit = 0L
            while (!ch.isClosedForRead) {
                val n = ch.readAvailable(buf, 0, buf.size)
                if (n <= 0) { if (n < 0) break else continue }
                got += n
                val el = (System.nanoTime() - t0) / 1e9
                if (System.nanoTime() - lastEmit > 150_000_000) {
                    lastEmit = System.nanoTime()
                    emit(SpeedProgress.Running("down", got * 8 / el / 1e6, (got.toFloat() / downBytes) * 0.5f))
                }
            }
            val down = got * 8 / ((System.nanoTime() - t0) / 1e9) / 1e6
            val upBytes = 8_000_000
            val payload = ByteArray(upBytes)
            emit(SpeedProgress.Running("up", 0.0, 0.55f))
            val u0 = System.nanoTime()
            http.post("https://speed.cloudflare.com/__up") { setBody(payload) }
            val up = upBytes * 8 / ((System.nanoTime() - u0) / 1e9) / 1e6
            emit(SpeedProgress.Running("up", up, 1f))
            emit(SpeedProgress.Done(SpeedResult(down, up, ping, System.currentTimeMillis())))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            emit(SpeedProgress.Failed(e.message ?: "Không đo được"))
        }
    }
}

class RealNetworkRepository(
    private val scope: CoroutineScope,
    private val config: ConfigRepository,
    private val probe: ServiceProbe,
    private val speed: SpeedTest,
    private val history: MonitorHistory,
    private val alerts: AlertCenter,
    private val atHome: StateFlow<Boolean>,
    private val wifiName: StateFlow<String?>,
    private val tailscale: suspend () -> AgentTailscale?,
) : NetworkRepository {
    private val _state = MutableStateFlow(NetState())
    override val state: StateFlow<NetState> = _state.asStateFlow()
    private var jobs = listOf<Job>()
    private val lastMonitorCheck = mutableMapOf<String, Long>()

    fun start() {
        jobs.forEach { it.cancel() }
        jobs = listOf(
            scope.launch { while (isActive) { pingOnce(); delay(5_000) } },
            scope.launch { watchServices() },
            scope.launch { while (isActive) { monitorsOnce(); delay(10_000) } },
            scope.launch { while (isActive) { peersOnce(); delay(30_000) } },
        )
    }

    fun stop() { jobs.forEach { it.cancel() }; jobs = emptyList() }

    private var downStreak = 0

    private suspend fun pingOnce() {
        val host = config.config.value.connections.pingHost
        val l = Reach.tcpLatency(host, 443, 2500) ?: Reach.tcpLatency("8.8.8.8", 443, 2500)
        downStreak = if (l == null) downStreak + 1 else 0
        val internet = when { l != null -> Health.UP; downStreak >= 2 -> Health.DOWN; else -> _state.value.internet }
        _state.update {
            it.copy(
                internet = internet, latencyMs = l, atHome = atHome.value, wifiName = wifiName.value,
                latencyHistory = if (l != null) (it.latencyHistory + l).takeLast(60) else it.latencyHistory,
            )
        }
    }

    /** Checks every minute, and again soon after an address changes. Addresses save on every key, so it waits for the typing to stop. */
    internal suspend fun watchServices() {
        var first = true
        config.config.map { it.liveServices() }.distinctUntilChanged().collectLatest {
            if (!first) delay(1_500)
            first = false
            while (true) { servicesOnce(); delay(60_000) }
        }
    }

    private suspend fun servicesOnce() = coroutineScope {
        val list = config.config.value.liveServices()
        val results = list.map { s -> async { probe.check(s) } }.awaitAll()
        val prev = _state.value.services
        results.forEach { r ->
            if (r.health == Health.DOWN && prev[r.id]?.health == Health.UP) {
                list.firstOrNull { it.id == r.id }?.let { alerts.raise("${it.name} không phản hồi", AlertLevel.ERROR, source = "network") }
            }
        }
        _state.update { it.copy(services = results.associateBy { r -> r.id }) }
    }

    private suspend fun monitorsOnce() {
        val now = System.currentTimeMillis()
        for (m in config.config.value.monitors.filter { it.enabled }) {
            if (now - (lastMonitorCheck[m.id] ?: 0) < m.intervalSec * 1000L) continue
            lastMonitorCheck[m.id] = now
            val (ok, ms) = probe.checkMonitor(m)
            history.record(m.id, ok, ms, now)
            val prev = _state.value.monitors[m.id]
            val streak = if (ok) 0 else (prev?.failStreak ?: 0) + 1
            if (streak == m.alertAfter) alerts.raise("${m.name} lỗi $streak lần liên tiếp", AlertLevel.ERROR, m.url, "monitor")
            if (ok && (prev?.failStreak ?: 0) >= m.alertAfter) alerts.raise("${m.name} đã hoạt động lại", AlertLevel.INFO, source = "monitor")
            val st = MonitorStatus(
                m.id, if (ok) Health.UP else Health.DOWN, ms, streak,
                history.recent(m.id, 48), history.uptimePercent(m.id, now - 30L * 24 * 3600_000),
            )
            _state.update { it.copy(monitors = it.monitors + (m.id to st)) }
        }
    }

    private suspend fun peersOnce() {
        val ts = tailscale()
        _state.update {
            if (ts == null) it.copy(tailscale = if (it.peers.isEmpty()) Link.NOT_SET_UP else Link.OFFLINE)
            else it.copy(
                tailscale = if (ts.running) Link.CONNECTED else Link.OFFLINE,
                peers = ts.peers.map { p -> Peer(p.name, p.ip, p.os, p.online, p.self, p.lastSeen) },
            )
        }
    }

    override fun speedTest(): Flow<SpeedProgress> = flow {
        speed.run().collect { p ->
            if (p is SpeedProgress.Done) _state.update { it.copy(lastSpeed = p.result) }
            emit(p)
        }
    }

    override suspend fun checkNow() {
        pingOnce(); servicesOnce(); lastMonitorCheck.clear(); monitorsOnce(); peersOnce()
    }
}
