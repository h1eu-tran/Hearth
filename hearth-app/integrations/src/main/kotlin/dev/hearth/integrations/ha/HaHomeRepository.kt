package dev.hearth.integrations.ha

import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.HomeRepository
import dev.hearth.domain.SecretResolver
import dev.hearth.integrations.Backoff
import dev.hearth.model.ControlKind
import dev.hearth.model.Device
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceControl
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceState
import dev.hearth.model.DeviceType
import dev.hearth.model.FanLevels
import dev.hearth.model.HaAutomation
import dev.hearth.model.HomeThing
import dev.hearth.model.Link
import dev.hearth.model.Trigger
import dev.hearth.model.PhoneState
import dev.hearth.model.Pressed
import dev.hearth.model.ReadingKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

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
    private val raw = ConcurrentHashMap<String, HaState>()
    @Volatile private var registry = HaRegistry()
    /** The last infrared command sent to each remote. The machine never answers, so this is all there is to show. */
    private val lastPress = ConcurrentHashMap<String, Pressed>()
    /** Entities the tiles read. A change to any other one doesn't redraw anything. */
    @Volatile private var watched: Set<String> = emptySet()
    private val looked = mutableSetOf<String>()
    private val _followed = MutableStateFlow<Map<String, String>>(emptyMap())
    override val followed: StateFlow<Map<String, String>> = _followed.asStateFlow()
    private val _automations = MutableStateFlow<List<HaAutomation>>(emptyList())
    override val automations: StateFlow<List<HaAutomation>> = _automations.asStateFlow()
    private var job: Job? = null
    /** False from the moment the connection drops. Old states are kept for later, but must not look current. */
    @Volatile private var live = false

    fun start() {
        job?.cancel()
        job = scope.launch {
            // A device added on the tablet shows its state at once, without waiting for it to change.
            launch { config.config.map { it.devices }.distinctUntilChanged().collect { if (raw.isNotEmpty()) rebuild(); if (live) tidy() } }
            launch { config.config.map { it.automations }.distinctUntilChanged().collect { follow() } }
            val b = backoff()
            while (isActive) {
                if (secrets.get(config.config.value.connections.haToken.name).isNullOrBlank()) {
                    _link.value = Link.NOT_SET_UP; delay(5_000); continue
                }
                try {
                    _link.value = Link.CONNECTING
                    val all = client.states()
                    // Ones deleted while the connection was down.
                    raw.keys.removeAll(raw.keys.filter { it.startsWith(AUTOMATION) }.toSet() - all.map { it.entity_id }.toSet())
                    all.forEach { raw[it.entity_id] = it }
                    live = true
                    rebuild()
                    client.streamStates(
                        onConnected = { _link.value = Link.CONNECTED; b.reset() },
                        onRegistry = { registry = it; rebuild(); tidy() },
                        onState = { s -> raw[s.entity_id] = s; if (s.entity_id in watched) rebuild() else if (s.entity_id in _followed.value) follow(); if (s.entity_id.startsWith(AUTOMATION)) listAutomations() },
                        onGone = ::forget,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HaException) {
                    if (e.status == 401) { live = false; markAllUnavailable(); _link.value = Link.NOT_SET_UP; delay(30_000); continue }
                } catch (_: Exception) {
                }
                live = false
                _link.value = Link.OFFLINE
                markAllUnavailable()
                delay(b.next())
            }
        }
    }

    /** Puts the parts of one device into one tile, see [HaTidy]. The change comes back through the config and redraws. */
    internal suspend fun tidy() {
        try {
            if (HaTidy.tidy(config.config.value, registry, raw) != config.config.value) config.update { HaTidy.tidy(it, registry, raw) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Couldn't be written. The tiles stay as they were and the next change tries again.
        }
    }

    fun stop() { job?.cancel(); job = null }

    private fun markAllUnavailable() { _devices.update { m -> m.mapValues { it.value.copy(available = false) } }; follow(); listAutomations() }

    /** Keeps [followed] to what automations wait for, so the rest of Home Assistant's chatter costs nothing. */
    @Synchronized
    private fun follow() {
        val ids = if (live) config.config.value.automations.mapNotNull { (it.trigger as? Trigger.HaState)?.entityId } else emptyList()
        // Missing ones stay in as "unknown", so they are picked up when they appear.
        _followed.value = ids.associateWith { raw[it]?.state ?: "unknown" }
    }

    @Synchronized
    private fun rebuild() {
        val cfg = config.config.value
        looked.clear()
        _devices.value = cfg.devices.mapNotNull { d ->
            val src = d.source as? DeviceSource.Ha ?: return@mapNotNull null
            d.id to withDetails(d, src.entityId, if (d.channels.isEmpty()) map(d, look(src.entityId)) else lamps(d)).let { if (live) it else it.copy(available = false) }
        }.toMap()
        watched = looked.toSet()
        follow()
        listAutomations()
    }

    /** Only automations are dropped: other things come and go while Home Assistant restarts, and their tiles wait for them. */
    internal fun forget(entityId: String) { if (entityId.startsWith(AUTOMATION) && raw.remove(entityId) != null) listAutomations() }

    @Synchronized
    private fun listAutomations() {
        _automations.value = raw.values.filter { it.entity_id.startsWith(AUTOMATION) && registry.entities[it.entity_id]?.hidden != true }.map { s ->
            HaAutomation(
                s.entity_id, s.string("friendly_name") ?: HaImport.prettify(s.entity_id), s.state == "on", available = live && (s.state == "on" || s.state == "off"),
                lastRunMs = s.string("last_triggered")?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() },
            )
        }.sortedBy { it.name.lowercase() }
    }

    private fun look(entity: String): HaState? { looked += entity; return raw[entity] }

    /** Adds what the device's other entities say: readings, the child lock, the screen, a built-in lamp. */
    private fun withDetails(d: Device, entity: String, s: DeviceState): DeviceState {
        if (d.type == DeviceType.SCENE_BUTTON || d.type == DeviceType.CAMERA || d.type == DeviceType.PHONE || d.channels.isNotEmpty()) return s
        val tiles = config.config.value.devices.mapNotNull { (it.source as? DeviceSource.Ha)?.entityId }.toSet()
        // A strip of sockets is one device with many switches. Only a fan or an AC owns everything beside it.
        val owner = d.type == DeviceType.FAN || d.type == DeviceType.PURIFIER || d.type == DeviceType.CLIMATE
        val near = registry.siblings(entity).filter { !it.hidden && (it.entityId.startsWith("sensor.") || (it.entityId !in tiles && (owner || it.category != null))) }.mapNotNull { look(it.entityId) }
        if (d.type == DeviceType.SENSOR) {
            // A sensor tile is about its own number. Only a thermometer borrows the humidity beside it.
            val own = HaDetails.readings(listOfNotNull(raw[entity]), registry)
            val all = if (own.any { it.kind == ReadingKind.TEMPERATURE }) (own + HaDetails.readings(near, registry)).distinctBy { it.kind } else own
            fun of(k: ReadingKind) = all.firstOrNull { it.kind == k }?.number
            return s.copy(readings = all, pm25 = of(ReadingKind.PM25)?.roundToInt(), humidity = s.humidity ?: of(ReadingKind.HUMIDITY)?.roundToInt(), currentTempC = s.currentTempC ?: of(ReadingKind.TEMPERATURE), powerW = of(ReadingKind.POWER))
        }
        if (near.isEmpty()) return s
        val readings = HaDetails.readings(near, registry)
        fun num(k: ReadingKind) = readings.firstOrNull { it.kind == k }?.number
        return s.copy(
            readings = readings, controls = HaDetails.controls(near, registry).filter { !repeats(it, s) },
            pm25 = s.pm25 ?: num(ReadingKind.PM25)?.roundToInt(),
            humidity = s.humidity ?: num(ReadingKind.HUMIDITY)?.roundToInt(),
            currentTempC = s.currentTempC ?: num(ReadingKind.TEMPERATURE),
            powerW = s.powerW ?: num(ReadingKind.POWER),
        )
    }

    /** Some ACs file their mode and fan speed a second time, as choices beside the AC. */
    private fun repeats(c: DeviceControl, s: DeviceState) = c.kind == ControlKind.SELECT && c.options.isNotEmpty() &&
        listOf(s.modes, s.fanModes, s.presets).any { l -> l.isNotEmpty() && (c.options - "off").toSet() == (l - "off").toSet() }

    /** A wall switch with several lamps: on while any lamp is. */
    private fun lamps(d: Device): DeviceState {
        val controls = d.channels.map { c ->
            val s = look(c.entityId)
            DeviceControl(c.entityId, c.label, ControlKind.CHANNEL, s?.state, available = s != null && s.state != "unavailable")
        }
        return DeviceState(
            d.id, available = controls.any { it.available }, on = controls.any { it.on }, unsure = controls.none { it.on } && controls.any { it.value == null || it.value == "unknown" || it.value == "unavailable" }, dimmable = false, hasWhite = false, hasColor = false,
            lastChangedMs = d.channels.maxOf { changedAt(raw[it.entityId]) }, controls = controls,
        )
    }

    private fun changedAt(s: HaState?): Long = s?.last_changed?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: 0L

    private fun map(d: Device, s: HaState?): DeviceState {
        if (s == null) return DeviceState(d.id, available = false)
        val available = s.state != "unavailable"
        val changed = changedAt(s)
        val base = DeviceState(d.id, available = available, on = s.state == "on", unsure = s.state == "unknown", lastChangedMs = changed)
        return when (d.type) {
            DeviceType.LIGHT, DeviceType.STRIP -> base.copy(
                dimmable = s.entity_id.startsWith("light.") && s.list("supported_color_modes").let { it.isEmpty() || it.any { m -> m != "onoff" } },
                hasWhite = s.list("supported_color_modes").let { it.isEmpty() || "color_temp" in it },
                hasColor = s.list("supported_color_modes").let { m -> m.isEmpty() || m.any { it in setOf("hs", "xy", "rgb", "rgbw", "rgbww") } },
                brightness = s.int("brightness")?.let { (it * 100 + 127) / 255 },
                colorTempK = s.int("color_temp_kelvin"),
                colorRgb = (s.attr("rgb_color") as? JsonArray)?.let { a ->
                    val c = a.mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() }
                    if (c.size == 3) (c[0] shl 16) or (c[1] shl 8) or c[2] else null
                },
                effect = s.string("effect"), effects = s.list("effect_list"),
            )
            DeviceType.FAN, DeviceType.PURIFIER -> base.copy(
                speed = s.int("percentage"), speedLevels = d.speedLevels?.takeIf { it > 1 } ?: FanLevels.count(s.double("percentage_step")),
                oscillating = s.attr("oscillating")?.let { (it as? JsonPrimitive)?.booleanOrNull }, mode = s.string("preset_mode"), modes = s.list("preset_modes"),
                pm25 = s.int("pm25") ?: look(pm25Entity(s.entity_id))?.state?.toDoubleOrNull()?.toInt(),
            )
            DeviceType.CLIMATE -> base.copy(
                on = s.state != "off" && available,
                targetTempC = s.double("temperature"), currentTempC = s.double("current_temperature"),
                humidity = s.int("current_humidity"), mode = s.state, modes = s.list("hvac_modes").filter { it != "off" },
                preset = s.string("preset_mode"), presets = s.list("preset_modes"), fanMode = s.string("fan_mode"), fanModes = s.list("fan_modes"), lastPress = lastPress[d.id],
            )
            DeviceType.PLUG -> base.copy(powerW = s.double("current_power_w") ?: look(powerEntity(s.entity_id))?.state?.toDoubleOrNull())
            DeviceType.SENSOR -> base.copy(mode = s.state.takeUnless { it == "unknown" || it == "unavailable" }?.let { v -> when (v) { "on" -> "Có"; "off" -> "Không"; else -> listOfNotNull(v, s.string("unit_of_measurement")).joinToString(" ") } }, currentTempC = s.state.toDoubleOrNull()?.takeIf { s.string("device_class") == "temperature" || s.string("unit_of_measurement") == "°C" }, humidity = look(humidityEntity(s.entity_id))?.state?.toDoubleOrNull()?.toInt())
            DeviceType.CAMERA -> {
                val person = look(personEntity(s.entity_id))
                base.copy(on = available, personDetected = person?.state == "on",
                    lastChangedMs = person?.last_changed?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: changed)
            }
            DeviceType.PHONE -> phone(s).let { p -> base.copy(on = false, phone = p, lastChangedMs = p.heardAtMs) }
            DeviceType.SCENE_BUTTON -> base.copy(on = false, mode = lastPress[d.id]?.label)
        }
    }

    /** The app names every sensor after the phone, so they are found by name. */
    private fun phone(s: HaState): PhoneState {
        fun part(name: String, domain: String = "sensor") = look("$domain.${objName(s.entity_id)}_$name")
        fun HaState?.value() = this?.state?.takeUnless { it == "unknown" || it == "unavailable" || it.isBlank() }
        val level = part("battery_level"); val power = part("battery_state"); val steps = part("steps"); val distance = part("distance"); val focus = part("focus", "binary_sensor")
        return PhoneState(
            place = s.value(), battery = level.value()?.toDoubleOrNull()?.roundToInt(),
            // iPhones say "Charging", "Not Charging" or "Full"; Android says "charging", "discharging" or "full".
            charging = power.value()?.lowercase() in setOf("charging", "full"),
            focus = focus.value()?.let { it == "on" },
            steps = steps.value()?.toDoubleOrNull()?.roundToInt(), distanceM = distance.value()?.toDoubleOrNull()?.roundToInt(), walkedAtMs = changedAt(steps),
            storageFreePercent = part("storage").value()?.toDoubleOrNull()?.roundToInt(),
            heardAtMs = listOf(s, level, power, steps, distance, focus).maxOf { changedAt(it) },
        )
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
        // Home Assistant reports the new state before this call returns, so decide what "toggle" means first.
        val shown = if (command == DeviceCommand.Toggle) DeviceCommand.Power(_devices.value[deviceId]?.on != true) else command
        val (service, data) = serviceFor(d, domain, entity, if (d.channels.isEmpty()) command else shown)
        client.callService(service.substringBefore('.'), service.substringAfter('.'), data)
        if (command is DeviceCommand.Press) lastPress[deviceId] = Pressed(command.buttonLabel, System.currentTimeMillis())
        optimistic(deviceId, shown)
    }

    /** Shows the change right away; the WebSocket confirms it a moment later. */
    private fun optimistic(id: String, c: DeviceCommand) = _devices.update { m ->
        val s = m[id] ?: return@update m
        val n = when (c) {
            is DeviceCommand.Power -> s.withPower(c.on)
            DeviceCommand.Toggle -> s.withPower(!s.on)
            is DeviceCommand.Brightness -> s.copy(on = c.percent > 0, brightness = c.percent)
            is DeviceCommand.ColorTemp -> s.copy(on = true, colorTempK = c.kelvin, colorRgb = null)
            is DeviceCommand.Color -> s.copy(on = true, colorRgb = c.rgb)
            is DeviceCommand.Effect -> s.copy(on = true, effect = c.name)
            is DeviceCommand.Speed -> s.copy(on = c.percent > 0, speed = c.percent)
            is DeviceCommand.Mode -> s.copy(on = true, mode = c.name)
            is DeviceCommand.Temperature -> s.copy(targetTempC = c.celsius)
            is DeviceCommand.Preset -> s.copy(preset = c.name)
            is DeviceCommand.FanMode -> s.copy(fanMode = c.name)
            // A remote only knows what it sent last. An AC has a real mode, and a timer doesn't change it.
            is DeviceCommand.Press -> if (s.modes.isEmpty()) s.copy(mode = c.buttonLabel) else s.copy(lastPress = lastPress[id])
            is DeviceCommand.Oscillate -> s.copy(oscillating = c.on)
            is DeviceCommand.Control -> s.withControl(c.entityId, c.value)
        }
        // Until the device says so itself, an automation mustn't take this for a change, nor the old state coming back for another.
        m + (id to n.copy(unsure = s.unsure || n.on != s.on))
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
            is DeviceCommand.Power -> "$domain.${if (c.on) "turn_on" else "turn_off"}" to
                if (d.channels.isEmpty()) id else buildJsonObject { put("entity_id", JsonArray(d.channels.map { JsonPrimitive(it.entityId) })) }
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
            is DeviceCommand.Preset -> "climate.set_preset_mode" to with("preset_mode" to c.name)
            is DeviceCommand.FanMode -> "climate.set_fan_mode" to with("fan_mode" to c.name)
            is DeviceCommand.Oscillate -> "fan.oscillate" to buildJsonObject { put("entity_id", entity); put("oscillating", c.on) }
            is DeviceCommand.Control -> {
                val dom = c.entityId.substringBefore('.')
                when (dom) {
                    "select" -> "select.select_option" to buildJsonObject { put("entity_id", c.entityId); put("option", c.value) }
                    "number" -> "number.set_value" to buildJsonObject { put("entity_id", c.entityId); put("value", c.value.toDoubleOrNull() ?: error("${c.value} không phải là số")) }
                    "button" -> "button.press" to buildJsonObject { put("entity_id", c.entityId) }
                    "switch", "light" -> "$dom.${if (c.value == "on") "turn_on" else "turn_off"}" to buildJsonObject { put("entity_id", c.entityId) }
                    else -> error("Không điều khiển được ${c.entityId}")
                }
            }
            is DeviceCommand.Temperature -> "climate.set_temperature" to with("temperature" to c.celsius)
            is DeviceCommand.Press -> {
                val target = d.buttons.firstOrNull { it.label == c.buttonLabel }?.entityId ?: error("Không có nút ${c.buttonLabel}")
                val dom = target.substringBefore('.')
                (if (dom == "button") "button.press" else "$dom.turn_on") to buildJsonObject { put("entity_id", target) }
            }
        }
    }

    /** Puts states in place without a connection, for tests. */
    internal fun load(states: List<HaState>, reg: HaRegistry) { states.forEach { raw[it.entity_id] = it }; registry = reg; live = true; rebuild() }

    /** Something may have changed while the list was on its way, and that is newer. */
    private fun keep(list: List<HaState>) = list.forEach { s -> if (changedAt(raw[s.entity_id]) <= changedAt(s)) raw[s.entity_id] = s }

    override suspend fun refresh() {
        runCatching { keep(client.states()); live = true; rebuild() }
    }

    /** Every entity Home Assistant knows, for adding devices to rooms. Fetched fresh so new devices show up. */
    suspend fun entities(): Pair<List<HaState>, HaRegistry> {
        val list = client.states()
        keep(list)
        // Without the registry the picker still lists every entity, only not grouped by device.
        runCatching { client.registry() }.onSuccess { registry = it }.onFailure { if (it is CancellationException) throw it }
        live = true
        rebuild()
        return list to registry
    }

    override suspend fun things(): Result<List<HomeThing>> = runCatching {
        val (list, reg) = entities()
        list.filter { reg.entities[it.entity_id]?.hidden != true }.map { HomeThing(it.entity_id, HaImport.tidyName(it.string("friendly_name") ?: HaImport.prettify(it.entity_id)), it.state, it.string("unit_of_measurement")) }
            .filterNot { HaDetails.isDebug(it.name) }.sortedBy { it.name.lowercase() }
    }.onFailure { if (it is CancellationException) throw it }

    override suspend fun runThing(entityId: String, message: String?): Result<Unit> = runCatching {
        val (service, data) = runCall(entityId, message)
        client.callService(service.substringBefore('.'), service.substringAfter('.'), data)
    }.onFailure { if (it is CancellationException) throw it }

    override suspend fun setAutomation(entityId: String, on: Boolean): Result<Unit> = runCatching {
        client.callService("automation", if (on) "turn_on" else "turn_off", buildJsonObject { put("entity_id", entityId) })
    }.onFailure { if (it is CancellationException) throw it }

    internal fun runCall(entityId: String, message: String?): Pair<String, JsonObject> {
        val service = when (val domain = entityId.substringBefore('.')) {
            "script", "scene" -> "$domain.turn_on"
            "automation" -> "automation.trigger"
            "button", "input_button" -> "$domain.press"
            "input_boolean" -> "input_boolean.toggle"
            "notify" -> "notify.send_message"
            else -> error("Không chạy được $entityId")
        }
        return service to buildJsonObject { put("entity_id", entityId); if (service == "notify.send_message") put("message", message?.takeIf { it.isNotBlank() } ?: error("Thông báo chưa có nội dung")) }
    }

    suspend fun snapshot(deviceId: String): ByteArray? {
        val d = config.config.value.device(deviceId) ?: return null
        val e = (d.source as? DeviceSource.Ha)?.entityId ?: return null
        return client.cameraSnapshot(e)
    }

    private companion object { const val AUTOMATION = "automation." }
}
