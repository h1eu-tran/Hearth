package dev.hearth.integrations.ha

import dev.hearth.integrations.WireJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
data class HaState(
    val entity_id: String,
    val state: String,
    val attributes: JsonObject = JsonObject(emptyMap()),
    val last_changed: String? = null,
) {
    fun attr(name: String): JsonElement? = attributes[name]
    fun int(name: String): Int? = (attr(name) as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
    fun double(name: String): Double? = (attr(name) as? JsonPrimitive)?.doubleOrNull
    fun string(name: String): String? = (attr(name) as? JsonPrimitive)?.contentOrNull
    fun list(name: String): List<String> = (attr(name) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
}

class HaException(message: String, val status: Int? = null) : Exception(message)

/** Home Assistant REST and WebSocket API. Token is a long-lived access token from the HA profile page. */
class HaClient(
    private val http: HttpClient,
    private val baseUrl: () -> String,
    private val token: () -> String?,
) {
    private fun url(path: String) = baseUrl().trimEnd('/') + path

    private fun requireToken() = token()?.takeIf { it.isNotBlank() } ?: throw HaException("Chưa nhập token Home Assistant")

    suspend fun ping(): Boolean = runCatching {
        http.get(url("/api/")) { header("Authorization", "Bearer ${requireToken()}") }.status.isSuccess()
    }.getOrDefault(false)

    suspend fun states(): List<HaState> {
        val r = http.get(url("/api/states")) { header("Authorization", "Bearer ${requireToken()}") }
        if (r.status.value == 401) throw HaException("Token Home Assistant không đúng", 401)
        if (!r.status.isSuccess()) throw HaException("Home Assistant trả lỗi ${r.status.value}", r.status.value)
        return WireJson.decodeFromString(r.bodyAsText())
    }

    suspend fun callService(domain: String, service: String, data: JsonObject) {
        val r = http.post(url("/api/services/$domain/$service")) {
            header("Authorization", "Bearer ${requireToken()}")
            contentType(ContentType.Application.Json)
            setBody(data.toString())
        }
        if (!r.status.isSuccess()) throw HaException("Home Assistant từ chối $domain.$service (${r.status.value})", r.status.value)
    }

    suspend fun cameraSnapshot(entityId: String): ByteArray? = runCatching {
        val r = http.get(url("/api/camera_proxy/$entityId")) { header("Authorization", "Bearer ${requireToken()}") }
        if (r.status.isSuccess()) r.readRawBytes() else null
    }.getOrNull()

    /**
     * Opens the WebSocket, authenticates, subscribes to state changes and calls [onState] for each.
     * Returns when the socket closes. [onConnected] runs once auth succeeds.
     */
    suspend fun streamStates(onConnected: suspend () -> Unit, onState: suspend (HaState) -> Unit) {
        val wsUrl = url("/api/websocket").replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        http.webSocket(wsUrl) {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val msg = WireJson.parseToJsonElement(frame.readText()).jsonObject
                when (msg["type"]?.jsonPrimitive?.contentOrNull) {
                    "auth_required" -> send(Frame.Text(buildJsonObject { put("type", "auth"); put("access_token", requireToken()) }.toString()))
                    "auth_invalid" -> throw HaException("Token Home Assistant không đúng", 401)
                    "auth_ok" -> {
                        send(Frame.Text(buildJsonObject { put("id", 1); put("type", "subscribe_events"); put("event_type", "state_changed") }.toString()))
                        onConnected()
                    }
                    "event" -> {
                        val newState = msg["event"]?.jsonObject?.get("data")?.jsonObject?.get("new_state")
                        if (newState is JsonObject) onState(WireJson.decodeFromJsonElement(HaState.serializer(), newState))
                    }
                }
            }
        }
    }
}
