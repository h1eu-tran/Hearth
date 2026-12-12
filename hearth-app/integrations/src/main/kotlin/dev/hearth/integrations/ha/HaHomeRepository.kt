package dev.hearth.integrations.ha

import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.HomeRepository
import dev.hearth.domain.SecretResolver
import dev.hearth.integrations.Backoff
import dev.hearth.model.Device
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.model.Link
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.OffsetDateTime

/** Devices through Home Assistant: Tuya, Xiaomi Home, WLED, Zigbee and Frigate all arrive as HA entities. */
class HaHomeRepository(
    private val scope: CoroutineScope,
    private val client: HaClient,
    private val config: ConfigRepository,
    private val secrets: SecretResolver,
    private val backoff: () -> Backoff,
) : HomeRepository {
    private val _link = MutableStateFlow(Link.CONNECTING)
    override val link: StateFlow<Link> = _link.asStateFlow()
    private val _devices = MutableStateFlow<Map<String, DeviceState>>(emptyMap())
    override val devices: StateFlow<Map<String, DeviceState>> = _devices.asStateFlow()
    private val raw = mutableMapOf<String, HaState>()
    private var job: Job? = null

    fun start() {
        job?.cancel()
        job = scope.launch {
            val b = backoff()
            while (isActive) {
                if (secrets.get(config.config.value.connections.haToken.name).isNullOrBlank()) {
                    _link.value = Link.NOT_SET_UP; delay(5_000); continue
                }
                try {
                    _link.value = Link.CONNECTING
                    client.states().forEach { raw[it.entity_id] = it }
                    rebuild()
                    client.streamStates(
                        onConnected = { _link.value = Link.CONNECTED; b.reset() },
                        onState = { s -> raw[s.entity_id] = s; rebuild() },
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HaException) {
                    if (e.status == 401) { _link.value = Link.NOT_SET_UP; delay(30_000); continue }
                } catch (_: Exception) {
                }
                _link.value = Link.OFFLINE
                markAllUnavailable()
                delay(b.next())
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    private fun markAllUnavailable() = _devices.update { m -> m.mapValues { it.value.copy(available = false) } }

    private fun rebuild() {
        val cfg = config.config.value
        _devices.value = cfg.devices.mapNotNull { d ->
            val src = d.source as? DeviceSource.Ha ?: return@mapNotNull null
            d.id to map(d, raw[src.entityId])
        }.toMap()
    }

    private fun map(d: Device, s: HaState?): DeviceState {
        if (s == null) return DeviceState(d.id, available = false)
        val available = s.state != "unavailable"
        val changed = s.last_changed?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: 0L
        val base = DeviceState(d.id, available = available, on = s.state == "on", lastChangedMs = changed)
        return when (d.type) {
            DeviceType.LIGHT, DeviceType.STRIP -> base.copy(
                brightness = s.int("brightness")?.let { (it * 100 + 127) / 255 },
                colorTempK = s.int("color_temp_kelvin"),
                colorRgb = (s.attr("rgb_color") as? JsonArray)?.let { a ->
                    val c = a.mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() }
                    if (c.size == 3) (c[0] shl 16) or (c[1] shl 8) or c[2] else null
                },
                effect = s.string("effect"), effects = s.list("effect_list"),
            )
            DeviceType.FAN, DeviceType.PURIFIER -> base.copy(
                speed = s.int("percentage"), mode = s.string("preset_mode"), modes = s.list("preset_modes"),
                pm25 = s.int("pm25") ?: raw[pm25Entity(s.entity_id)]?.state?.toDoubleOrNull()?.toInt(),
            )
            DeviceType.CLIMATE -> base.copy(
                on = s.state != "off" && available,
                targetTempC = s.double("temperature"), currentTempC = s.double("current_temperature"),
                humidity = s.int("current_humidity"), mode = s.state, modes = s.list("hvac_modes").filter { it != "off" },
            )
            DeviceType.PLUG -> base.copy(powerW = s.double("current_power_w") ?: raw[powerEntity(s.entity_id)]?.state?.toDoubleOrNull())
            DeviceType.SENSOR -> base.copy(currentTempC = s.state.toDoubleOrNull(), humidity = raw[humidityEntity(s.entity_id)]?.state?.toDoubleOrNull()?.toInt())
            DeviceType.CAMERA -> {
                val person = raw[personEntity(s.entity_id)]
                base.copy(on = available, personDetected = person?.state == "on",
                    lastChangedMs = person?.last_changed?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: changed)
            }
            DeviceType.SCENE_BUTTON -> base.copy(on = false, mode = null)
        }
    }

    private fun objName(entity: String) = entity.substringAfter('.')
    private fun personEntity(cam: String) = "binary_sensor.${objName(cam)}_person_occupancy"
    private fun powerEntity(sw: String) = "sensor.${objName(sw)}_power"
    private fun humidityEntity(temp: String) = "sensor.${objName(temp).removeSuffix("_temperature")}_humidity"
    private fun pm25Entity(fan: String) = "sensor.${objName(fan)}_pm25"

    override suspend fun send(deviceId: String, command: DeviceCommand): Result<Unit> = runCatching {
        val d = config.config.value.device(deviceId) ?: error("Không có thiết bị $deviceId")
        val entity = (d.source as? DeviceSource.Ha)?.entityId ?: error("${d.name} không đi qua Home Assistant")
        val domain = entity.substringBefore('.')
        val (service, data) = serviceFor(d, domain, entity, command)
        client.callService(service.substringBefore('.'), service.substringAfter('.'), data)
        optimistic(deviceId, command)
    }

    /** Shows the change right away; the WebSocket confirms it a moment later. */
    private fun optimistic(id: String, c: DeviceCommand) = _devices.update { m ->
        val s = m[id] ?: return@update m
        val n = when (c) {
            is DeviceCommand.Power -> s.copy(on = c.on)
            DeviceCommand.Toggle -> s.copy(on = !s.on)
            is DeviceCommand.Brightness -> s.copy(on = c.percent > 0, brightness = c.percent)
            is DeviceCommand.ColorTemp -> s.copy(on = true, colorTempK = c.kelvin, colorRgb = null)
            is DeviceCommand.Color -> s.copy(on = true, colorRgb = c.rgb)
            is DeviceCommand.Effect -> s.copy(on = true, effect = c.name)
            is DeviceCommand.Speed -> s.copy(on = c.percent > 0, speed = c.percent)
            is DeviceCommand.Mode -> s.copy(on = true, mode = c.name)
            is DeviceCommand.Temperature -> s.copy(targetTempC = c.celsius)
            is DeviceCommand.Press -> s
        }
        m + (id to n)
    }

    private fun obj(entity: String, extra: JsonObject.() -> Map<String, kotlinx.serialization.json.JsonElement> = { emptyMap() }) =
        JsonObject(mapOf("entity_id" to JsonPrimitive(entity)) + JsonObject(emptyMap()).extra())

    internal fun serviceFor(d: Device, domain: String, entity: String, c: DeviceCommand): Pair<String, JsonObject> {
        val id = buildJsonObject { put("entity_id", entity) }
        fun with(vararg kv: Pair<String, Any>) = buildJsonObject {
            put("entity_id", entity)
            kv.forEach { (k, v) ->
                when (v) {
                    is Int -> put(k, v); is Double -> put(k, v); is String -> put(k, v)
                    is List<*> -> put(k, JsonArray(v.map { JsonPrimitive(it as Int) }))
                }
            }
        }
        return when (c) {
            is DeviceCommand.Power -> "$domain.${if (c.on) "turn_on" else "turn_off"}" to id
            DeviceCommand.Toggle -> when (domain) {
                "scene", "script" -> "$domain.turn_on" to id
                "button" -> "button.press" to id
                else -> "$domain.toggle" to id
            }
            is DeviceCommand.Brightness -> if (c.percent <= 0) "$domain.turn_off" to id else "light.turn_on" to with("brightness_pct" to c.percent)
            is DeviceCommand.ColorTemp -> "light.turn_on" to with("color_temp_kelvin" to c.kelvin)
            is DeviceCommand.Color -> "light.turn_on" to with("rgb_color" to listOf((c.rgb shr 16) and 255, (c.rgb shr 8) and 255, c.rgb and 255))
            is DeviceCommand.Effect -> "light.turn_on" to with("effect" to c.name)
            is DeviceCommand.Speed -> if (c.percent <= 0) "fan.turn_off" to id else "fan.set_percentage" to with("percentage" to c.percent)
            is DeviceCommand.Mode -> if (domain == "climate") "climate.set_hvac_mode" to with("hvac_mode" to c.name) else "fan.set_preset_mode" to with("preset_mode" to c.name)
            is DeviceCommand.Temperature -> "climate.set_temperature" to with("temperature" to c.celsius)
            is DeviceCommand.Press -> {
                val target = d.buttons.firstOrNull { it.label == c.buttonLabel }?.entityId ?: error("Không có nút ${c.buttonLabel}")
                val dom = target.substringBefore('.')
                (if (dom == "button") "button.press" else "$dom.turn_on") to buildJsonObject { put("entity_id", target) }
            }
        }
    }

    override suspend fun refresh() {
        runCatching { client.states().forEach { raw[it.entity_id] = it }; rebuild() }
    }

    /** Every entity Home Assistant knows, for adding devices to rooms. Fetched fresh so new devices show up. */
    suspend fun entities(): List<HaState> = client.states().also { list -> list.forEach { raw[it.entity_id] = it }; rebuild() }

    suspend fun snapshot(deviceId: String): ByteArray? {
        val d = config.config.value.device(deviceId) ?: return null
        val e = (d.source as? DeviceSource.Ha)?.entityId ?: return null
        return client.cameraSnapshot(e)
    }
}
