package dev.hearth.integrations.pc

import dev.hearth.integrations.WireJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.websocket.Frame
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// ---- Wire contract of the Hearth PC agent (see hearth-agent/README.md) ----

@Serializable data class AgentHealth(val ok: Boolean, val name: String? = null, val version: String? = null)
@Serializable data class PairRequest(val code: String, val deviceName: String)
@Serializable data class PairResponse(val token: String, val name: String? = null)
@Serializable data class AgentLaunchItem(val id: String, val name: String, val kind: String = "app")
@Serializable data class AgentInfo(val hostname: String, val os: String? = null, val version: String? = null, val screenPreview: Boolean = false, val launch: List<AgentLaunchItem> = emptyList())
@Serializable data class AgentStats(
    val cpu: Float, val cpuTemp: Float? = null, val gpu: Float? = null, val gpuTemp: Float? = null,
    val ramUsedGb: Float, val ramTotalGb: Float, val diskPercent: Float? = null,
    val netDownKbps: Float = 0f, val netUpKbps: Float = 0f, val uptimeSec: Long = 0,
    val disks: List<AgentDisk> = emptyList(),
)
@Serializable data class AgentDisk(val kind: String, val totalGb: Float, val freeGb: Float)
@Serializable data class AgentAudio(val volume: Int, val muted: Boolean, val device: String? = null, val deviceId: String? = null, val devices: List<AgentAudioDevice>? = null)
@Serializable data class AgentAudioDevice(val id: String, val name: String)
@Serializable data class AgentAudioSet(val volume: Int? = null, val muted: Boolean? = null, val deviceId: String? = null)
@Serializable data class AgentMedia(val title: String, val artist: String? = null, val app: String? = null, val playing: Boolean, val positionSec: Int? = null, val durationSec: Int? = null, val art: String? = null)
@Serializable data class AgentPower(val action: String, val delaySec: Int = 0)
@Serializable data class AgentTimerSet(val inSec: Int)
@Serializable data class AgentTimer(val inSec: Int? = null)
@Serializable data class AgentCmd(val cmd: String)
@Serializable data class AgentLaunch(val id: String)
@Serializable data class AgentApp(val id: String, val name: String, val running: Boolean = false, val web: Boolean = false)
@Serializable data class AgentAppRef(val id: String, val name: String)
@Serializable data class AgentOpenApps(val running: List<AgentAppRef> = emptyList())
@Serializable data class AgentClosed(val asked: Int = 0, val stillOpen: Int = 0)
@Serializable data class AgentLink(val url: String)
@Serializable data class AgentText(val text: String)
@Serializable data class AgentPointer(val process: String, val x: Float, val y: Float)
@Serializable data class AgentKeys(val combo: String, val apps: List<String> = emptyList())
@Serializable data class AgentPeer(val name: String, val ip: String, val os: String? = null, val online: Boolean, val self: Boolean = false, val lastSeen: String? = null)
@Serializable data class AgentTailscale(val running: Boolean, val peers: List<AgentPeer> = emptyList())
@Serializable data class AgentError(val error: ErrorBody) { @Serializable data class ErrorBody(val code: String, val message: String) }

class AgentException(message: String, val status: Int? = null) : Exception(message)

/** Events pushed by the agent over the WebSocket. */
sealed interface AgentEvent {
    data class Hello(val hostname: String, val screenPreview: Boolean) : AgentEvent
    data class Stats(val stats: AgentStats) : AgentEvent
    data class Foreground(val app: String?, val process: String? = null, val locked: Boolean = false, val size: String? = null) : AgentEvent
    data class Audio(val audio: AgentAudio) : AgentEvent
    data class Media(val media: AgentMedia?) : AgentEvent
    data class Power(val state: String) : AgentEvent
    data class Timer(val inSec: Int?) : AgentEvent
    data class Apps(val open: List<AgentAppRef>) : AgentEvent
    data class Screen(val jpeg: ByteArray) : AgentEvent
}

class AgentClient(private val http: HttpClient, private val baseUrl: String, private val token: () -> String?) {
    private fun url(p: String) = baseUrl.trimEnd('/') + p

    private suspend fun check(r: HttpResponse): HttpResponse {
        if (r.status.isSuccess()) return r
        val msg = runCatching { WireJson.decodeFromString(AgentError.serializer(), r.bodyAsText()).error.message }.getOrNull()
        // The agent explains its own refusals. A bare 404 or 405 comes from one that doesn't know the request yet.
        throw AgentException(msg ?: if (r.status.value == 404 || r.status.value == 405) OLD_AGENT else "Agent trả lỗi ${r.status.value}", r.status.value)
    }

    private fun io.ktor.client.request.HttpRequestBuilder.auth() {
        token()?.let { header("Authorization", "Bearer $it") }
    }

    suspend fun health(): AgentHealth = WireJson.decodeFromString(check(http.get(url("/v1/health"))).bodyAsText())

    suspend fun pair(code: String, deviceName: String): PairResponse = WireJson.decodeFromString(
        check(http.post(url("/v1/pair")) { contentType(ContentType.Application.Json); setBody(WireJson.encodeToString(PairRequest.serializer(), PairRequest(code, deviceName))) }).bodyAsText(),
    )

    suspend fun info(): AgentInfo = WireJson.decodeFromString(check(http.get(url("/v1/info")) { auth() }).bodyAsText())

    private suspend inline fun <reified T> postJson(path: String, body: T) { post(path, body) }

    private suspend inline fun <reified T> post(path: String, body: T): HttpResponse =
        check(http.post(url(path)) { auth(); contentType(ContentType.Application.Json); setBody(WireJson.encodeToString(body)) })

    suspend fun power(action: String, delaySec: Int) = postJson("/v1/power", AgentPower(action, delaySec))
    suspend fun shutdownIn(seconds: Int) = postJson("/v1/power/timer", AgentTimerSet(seconds))
    suspend fun cancelShutdown() { check(http.delete(url("/v1/power/timer")) { auth() }) }
    suspend fun audio(set: AgentAudioSet): AgentAudio = WireJson.decodeFromString(post("/v1/audio", set).bodyAsText())
    suspend fun media(cmd: String) = postJson("/v1/media", AgentCmd(cmd))
    suspend fun launch(id: String) = postJson("/v1/launch", AgentLaunch(id))
    suspend fun apps(): List<AgentApp> = WireJson.decodeFromString(check(http.get(url("/v1/apps")) { auth() }).bodyAsText())
    suspend fun openApp(id: String, name: String) = postJson("/v1/apps/open", AgentAppRef(id, name))
    suspend fun closeApp(id: String, name: String): AgentClosed = WireJson.decodeFromString(post("/v1/apps/close", AgentAppRef(id, name)).bodyAsText())
    suspend fun update(): dev.hearth.model.AgentUpdate = WireJson.decodeFromString(check(http.get(url("/v1/update")) { auth() }).bodyAsText())
    suspend fun checkUpdate(): dev.hearth.model.AgentUpdate = WireJson.decodeFromString(check(http.post(url("/v1/update/check")) { auth(); timeout { requestTimeoutMillis = 40_000 } }).bodyAsText())
    suspend fun installUpdate() { check(http.post(url("/v1/update")) { auth() }) }
    suspend fun openLink(url: String) = postJson("/v1/open", AgentLink(url))
    suspend fun text(t: String) = postJson("/v1/input/text", AgentText(t))
    suspend fun keys(combo: String, apps: List<String>) = postJson("/v1/input/keys", AgentKeys(combo, apps))
    suspend fun pointer(): AgentPointer = WireJson.decodeFromString(check(http.get(url("/v1/pointer")) { auth() }).bodyAsText())
    suspend fun mediaArt(): ByteArray = check(http.get(url("/v1/media/art")) { auth() }).readRawBytes()
    suspend fun foregroundIcon(process: String): ByteArray = check(http.get(url("/v1/foreground/icon")) { auth(); parameter("process", process) }).readRawBytes()

    suspend fun tailscale(): AgentTailscale = WireJson.decodeFromString(check(http.get(url("/v1/tailscale")) { auth() }).bodyAsText())

    suspend fun screenshot(width: Int = 960, quality: Int = 60): ByteArray =
        check(http.get(url("/v1/screen.jpg")) { auth(); parameter("w", width); parameter("q", quality) }).readRawBytes()

    /**
     * Runs the WebSocket until it closes. [outgoing] carries JSON messages to the agent (mouse, keys, screen).
     */
    suspend fun stream(outgoing: Channel<String>, onEvent: suspend (AgentEvent) -> Unit) {
        val ws = url("/v1/ws").replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        http.webSocket(ws, request = { auth() }) {
            val sender = launch { for (m in outgoing) send(Frame.Text(m)) }
            try {
                for (frame in incoming) {
                    when (frame) {
                        is Frame.Binary -> onEvent(AgentEvent.Screen(frame.readBytes()))
                        is Frame.Text -> parse(frame.readText())?.let { onEvent(it) }
                        else -> Unit
                    }
                }
            } finally {
                sender.cancel()
            }
        }
    }

    private fun parse(text: String): AgentEvent? {
        val o = runCatching { WireJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        fun <T> dec(s: kotlinx.serialization.KSerializer<T>) = WireJson.decodeFromJsonElement(s, JsonObject(o - "t"))
        return when (o["t"]?.jsonPrimitive?.contentOrNull) {
            "hello" -> AgentEvent.Hello(o["hostname"]?.jsonPrimitive?.contentOrNull ?: "PC", o["screenPreview"]?.jsonPrimitive?.contentOrNull == "true")
            "stats" -> AgentEvent.Stats(dec(AgentStats.serializer()))
            "foreground" -> AgentEvent.Foreground(o["app"]?.jsonPrimitive?.contentOrNull, o["process"]?.jsonPrimitive?.contentOrNull, o["locked"]?.jsonPrimitive?.contentOrNull == "true", o["size"]?.jsonPrimitive?.contentOrNull)
            "audio" -> AgentEvent.Audio(dec(AgentAudio.serializer()))
            "media" -> AgentEvent.Media(if (o.containsKey("title")) dec(AgentMedia.serializer()) else null)
            "apps" -> AgentEvent.Apps(dec(AgentOpenApps.serializer()).running)
            "timer" -> AgentEvent.Timer(dec(AgentTimer.serializer()).inSec)
            "power" -> AgentEvent.Power(o["state"]?.jsonPrimitive?.contentOrNull ?: "")
            else -> null
        }
    }

    private companion object { const val OLD_AGENT = "Hearth Agent trên PC là bản cũ. Cập nhật agent rồi thử lại." }
}
