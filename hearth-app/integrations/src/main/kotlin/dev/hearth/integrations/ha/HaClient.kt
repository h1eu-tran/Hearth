package dev.hearth.integrations.ha

import dev.hearth.integrations.WireJson
import dev.hearth.integrations.pc.WolSender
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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

/** One entity as Home Assistant files it: which device it belongs to, and whether it is a setting or hidden. */
data class HaRegEntity(
    val entityId: String, val deviceId: String?, val areaId: String?, val name: String?, val category: String?, val hidden: Boolean,
    /** Its name was typed by someone in Home Assistant. */
    val renamed: Boolean = false,
)

data class HaRegDevice(
    val id: String, val name: String, val areaId: String?, val model: String?,
    /** The wall switch this is one channel of. Tuya files every channel as a device of its own. */
    val parentId: String? = null,
)

/** How Home Assistant groups entities into devices and rooms. Empty when it can't be read; everything then works by entity alone. */
data class HaRegistry(
    val entities: Map<String, HaRegEntity> = emptyMap(),
    val devices: Map<String, HaRegDevice> = emptyMap(),
    val areas: Map<String, String> = emptyMap(),
) {
    private val byDevice = entities.values.filter { it.deviceId != null }.groupBy { it.deviceId!! }
    fun device(entityId: String): HaRegDevice? = entities[entityId]?.deviceId?.let { devices[it] }
    fun ofDevice(deviceId: String): List<HaRegEntity> = byDevice[deviceId].orEmpty()
    fun siblings(entityId: String): List<HaRegEntity> = entities[entityId]?.deviceId?.let { id -> ofDevice(id).filter { it.entityId != entityId } }.orEmpty()
    fun area(entityId: String): String? = (entities[entityId]?.areaId ?: device(entityId)?.areaId)?.let { areas[it] }
}

/** Asks for the three registries over the WebSocket and puts the answers together. */
internal class RegistryReader(firstId: Int) {
    private var next = firstId
    private val wait = mutableMapOf<Int, String>()
    private val got = mutableMapOf<String, JsonArray>()
    val busy get() = wait.isNotEmpty()

    fun requests(): List<String> {
        wait.clear(); got.clear()
        return listOf("entity", "device", "area").map { kind ->
            val id = next++
            wait[id] = kind
            buildJsonObject { put("id", id); put("type", "config/${kind}_registry/list") }.toString()
        }
    }

    /** Returns the registry once all three have answered. A refused one counts as empty. */
    fun accept(msg: JsonObject): HaRegistry? {
        val kind = wait.remove(msg["id"]?.jsonPrimitive?.intOrNull ?: return null) ?: return null
        got[kind] = msg["result"] as? JsonArray ?: JsonArray(emptyList())
        if (wait.isNotEmpty()) return null
        fun rows(k: String) = got[k].orEmpty().filterIsInstance<JsonObject>()
        fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        fun ids(d: JsonObject) = (d["identifiers"] as? JsonArray).orEmpty().mapNotNull { i -> (i as? JsonArray)?.map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }?.takeIf { it.size == 2 } }
        val owner = rows("device").flatMap { d -> ids(d).map { it to d.s("id") } }.toMap()
        fun parent(d: JsonObject) = ids(d).firstNotNullOfOrNull { (from, id) -> channelEnd.find(id)?.let { owner[listOf(from, id.removeRange(it.range))] } }
        return HaRegistry(
            rows("entity").filter { it.s("disabled_by") == null }.mapNotNull { e ->
                e.s("entity_id")?.let { HaRegEntity(it, e.s("device_id"), e.s("area_id"), e.s("name") ?: e.s("original_name"), e.s("entity_category"), e.s("hidden_by") != null, e.s("name") != null) }
            }.associateBy { it.entityId },
            rows("device").mapNotNull { d -> d.s("id")?.let { HaRegDevice(it, d.s("name_by_user") ?: d.s("name") ?: it, d.s("area_id"), d.s("model"), parent(d)) } }.associateBy { it.id },
            rows("area").mapNotNull { a -> (a.s("area_id") ?: return@mapNotNull null) to (a.s("name") ?: return@mapNotNull null) }.toMap(),
        )
    }
}

private val channelEnd = Regex("_channel_\\d+$")

class HaException(message: String, val status: Int? = null) : Exception(message)

/** Home Assistant REST and WebSocket API. Token is a long-lived access token from the HA profile page. */
class HaClient(
    private val http: HttpClient,
    private val baseUrl: () -> String,
    private val token: () -> String?,
) {
    private fun url(path: String) = baseUrl().trimEnd('/') + path

    private fun wsUrl() = url("/api/websocket").replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")

    /** Reads the registries on a short connection of its own, for the device picker. */
    suspend fun registry(): HaRegistry {
        val reg = RegistryReader(firstId = 1)
        var result: HaRegistry? = null
        withTimeoutOrNull(10_000) {
            http.webSocket(wsUrl()) {
                for (frame in incoming) {
                    if (frame !is Frame.Text) continue
                    val msg = WireJson.parseToJsonElement(frame.readText()).jsonObject
                    when (msg["type"]?.jsonPrimitive?.contentOrNull) {
                        "auth_required" -> send(Frame.Text(buildJsonObject { put("type", "auth"); put("access_token", requireToken()) }.toString()))
                        "auth_invalid" -> throw HaException("Token Home Assistant không đúng", 401)
                        "auth_ok" -> reg.requests().forEach { send(Frame.Text(it)) }
                        "result" -> { result = reg.accept(msg); if (result != null) break }
                    }
                }
            }
        }
        return result ?: throw HaException("Home Assistant không trả danh sách thiết bị")
    }

    /** Sends one WebSocket command on a short connection of its own, for what the REST API can't do. Fails with Home Assistant's own reason. */
    suspend fun command(body: JsonObject): JsonObject {
        var result: JsonObject? = null
        withTimeoutOrNull(15_000) {
            http.webSocket(wsUrl()) {
                for (frame in incoming) {
                    if (frame !is Frame.Text) continue
                    val msg = WireJson.parseToJsonElement(frame.readText()).jsonObject
                    when (msg["type"]?.jsonPrimitive?.contentOrNull) {
                        "auth_required" -> send(Frame.Text(buildJsonObject { put("type", "auth"); put("access_token", requireToken()) }.toString()))
                        "auth_invalid" -> throw HaException("Token Home Assistant không đúng", 401)
                        "auth_ok" -> send(Frame.Text(JsonObject(body + ("id" to JsonPrimitive(1))).toString()))
                        "result" -> { result = msg; break }
                    }
                }
            }
        }
        val r = result ?: throw HaException("Home Assistant không trả lời")
        if ((r["success"] as? JsonPrimitive)?.booleanOrNull != true) {
            val why = (r["error"] as? JsonObject)?.get("message")?.let { (it as? JsonPrimitive)?.contentOrNull }
            throw HaException("Home Assistant từ chối" + (why?.let { ": $it" } ?: ""))
        }
        return r
    }

    /** One entity's state, or null when Home Assistant doesn't have it. */
    suspend fun state(entityId: String): HaState? {
        val r = http.get(url("/api/states/$entityId")) { header("Authorization", "Bearer ${requireToken()}") }
        if (r.status.value == 404) return null
        if (!r.status.isSuccess()) throw HaException("Home Assistant trả lỗi ${r.status.value}", r.status.value)
        return WireJson.decodeFromString(r.bodyAsText())
    }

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

    /** The calendars Home Assistant has, as JSON. None when its calendar part isn't in use. */
    suspend fun calendars(): String = calendarGet("/api/calendars") ?: "[]"

    /** The events of one calendar that touch [from]..[to], as JSON. */
    suspend fun calendarEvents(entityId: String, from: java.time.Instant, to: java.time.Instant): String =
        calendarGet("/api/calendars/$entityId?start=$from&end=$to") ?: throw HaException("Không có lịch $entityId", 404)

    private suspend fun calendarGet(path: String): String? {
        val r = http.get(url(path)) { header("Authorization", "Bearer ${requireToken()}") }
        if (r.status.value == 404) return null
        if (r.status.value == 401) throw HaException("Token Home Assistant không đúng", 401)
        if (!r.status.isSuccess()) throw HaException("Home Assistant trả lỗi ${r.status.value}", r.status.value)
        return r.bodyAsText()
    }

    suspend fun callService(domain: String, service: String, data: JsonObject) {
        val r = http.post(url("/api/services/$domain/$service")) {
            header("Authorization", "Bearer ${requireToken()}")
            contentType(ContentType.Application.Json)
            setBody(data.toString())
        }
        if (!r.status.isSuccess()) throw HaException("Home Assistant từ chối $domain.$service (${r.status.value})", r.status.value)
    }

    /** Has Home Assistant wake a machine on its own network. Needs its Wake on LAN integration. */
    suspend fun wake(mac: String, broadcast: String? = null, port: Int? = null) {
        val clean = WolSender.parseMac(mac).joinToString(":") { "%02X".format(it) }
        try {
            callService("wake_on_lan", "send_magic_packet", buildJsonObject {
                put("mac", clean)
                broadcast?.let { put("broadcast_address", it) }
                port?.let { put("broadcast_port", it) }
            })
        } catch (e: HaException) {
            // What it answers for an action it doesn't know.
            if (e.status == 400 || e.status == 404) throw HaException("Home Assistant chưa có tích hợp Wake on LAN", e.status)
            throw e
        }
    }

    suspend fun cameraSnapshot(entityId: String): ByteArray? = runCatching {
        val r = http.get(url("/api/camera_proxy/$entityId")) { header("Authorization", "Bearer ${requireToken()}") }
        if (r.status.isSuccess()) r.readRawBytes() else null
    }.getOrNull()

    /**
     * Opens the WebSocket, authenticates, subscribes to state changes and calls [onState] for each, or [onGone] when an entity was removed.
     * Also reads which entities belong to the same device, and again when that changes.
     * Returns when the socket closes. [onConnected] runs once auth succeeds.
     */
    suspend fun streamStates(onConnected: suspend () -> Unit, onRegistry: suspend (HaRegistry) -> Unit = {}, onGone: suspend (String) -> Unit = {}, onState: suspend (HaState) -> Unit) {
        val reg = RegistryReader(firstId = 10)
        var stale = false
        http.webSocket(wsUrl()) {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val msg = WireJson.parseToJsonElement(frame.readText()).jsonObject
                when (msg["type"]?.jsonPrimitive?.contentOrNull) {
                    "auth_required" -> send(Frame.Text(buildJsonObject { put("type", "auth"); put("access_token", requireToken()) }.toString()))
                    "auth_invalid" -> throw HaException("Token Home Assistant không đúng", 401)
                    "auth_ok" -> {
                        send(Frame.Text(buildJsonObject { put("id", 1); put("type", "subscribe_events"); put("event_type", "state_changed") }.toString()))
                        send(Frame.Text(buildJsonObject { put("id", 2); put("type", "subscribe_events"); put("event_type", "entity_registry_updated") }.toString()))
                        listOf("device_registry_updated", "area_registry_updated").forEachIndexed { i, e ->
                            send(Frame.Text(buildJsonObject { put("id", 3 + i); put("type", "subscribe_events"); put("event_type", e) }.toString()))
                        }
                        reg.requests().forEach { send(Frame.Text(it)) }
                        onConnected()
                    }
                    "result" -> reg.accept(msg)?.let {
                        onRegistry(it)
                        // Adding a device sends a burst of changes; the ones that came during this read need another.
                        if (stale) { stale = false; reg.requests().forEach { r -> send(Frame.Text(r)) } }
                    }
                    "event" -> {
                        if (msg["id"]?.jsonPrimitive?.intOrNull in 2..4) { if (reg.busy) stale = true else reg.requests().forEach { send(Frame.Text(it)) }; continue }
                        val data = msg["event"]?.jsonObject?.get("data")?.jsonObject
                        val newState = data?.get("new_state")
                        if (newState is JsonObject) onState(WireJson.decodeFromJsonElement(HaState.serializer(), newState))
                        // Deleted or renamed: there is no new state.
                        else (data?.get("entity_id") as? JsonPrimitive)?.contentOrNull?.let { onGone(it) }
                    }
                }
            }
        }
    }
}
