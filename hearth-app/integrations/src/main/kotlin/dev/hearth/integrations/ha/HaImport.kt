package dev.hearth.integrations.ha

import dev.hearth.model.Device
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceType
import dev.hearth.model.SceneButton
import java.text.Normalizer

/** Something in Home Assistant the user can add to a room, with the tile type Hearth would use for it. */
data class HaEntity(
    val entityId: String, val name: String, val state: String, val type: DeviceType,
    /** The room Home Assistant has it in. */
    val area: String? = null,
    /** For a remote made of several scenes: every button on it. */
    val buttons: List<SceneButton> = emptyList(),
    /** A real device, not a loose sensor or scene. These are what "Add all" adds. */
    val main: Boolean = true,
)

/** Turns Home Assistant's entity list into devices for Hearth's rooms. Pure, so it is tested on the JVM. */
object HaImport {
    /** Domains that make a useful tile. Everything else (automations, updates, zones…) is left out. */
    private val domains = setOf("light", "switch", "fan", "climate", "camera", "sensor", "binary_sensor", "scene", "script", "button", "humidifier", "device_tracker")
    private val lightWords = listOf("đèn", "light", "lamp", "bulb")

    /** Vietnamese can be typed with its marks as separate characters, which looks the same and doesn't match. */
    private fun plain(name: String) = Normalizer.normalize(name, Normalizer.Form.NFC).lowercase()
    fun isLamp(name: String) = plain(name).let { n -> lightWords.any { it in n } }

    /** Xiaomi Home leaves double spaces in its names. */
    fun tidyName(name: String) = name.trim().replace(Regex("\\s+"), " ")

    fun typeFor(s: HaState, name: String = s.string("friendly_name").orEmpty()): DeviceType? {
        val domain = s.entity_id.substringBefore('.')
        val id = s.entity_id.lowercase()
        val low = plain(name)
        return when (domain) {
            "light" -> if ("strip" in id || Regex("(^|[^a-z])led([^a-z]|$)") in id.replace('_', ' ') || "dây" in low) DeviceType.STRIP else DeviceType.LIGHT
            // A wall switch named after a lamp is a lamp to the person tapping it.
            "switch" -> if (isLamp(low) || isLamp(id)) DeviceType.LIGHT else DeviceType.PLUG
            "fan" -> if ("purifier" in id || "airp" in id || "lọc" in low || "purifier" in low) DeviceType.PURIFIER else DeviceType.FAN
            "humidifier" -> DeviceType.PURIFIER
            "climate" -> DeviceType.CLIMATE
            "camera" -> DeviceType.CAMERA
            "device_tracker" -> DeviceType.PHONE
            "sensor" -> if (s.string("device_class") in setOf("temperature", "humidity", "pm25", "power", "energy") || s.string("unit_of_measurement") != null) DeviceType.SENSOR else null
            "binary_sensor" -> DeviceType.SENSOR
            "scene", "script", "button" -> DeviceType.SCENE_BUTTON
            else -> null
        }
    }

    private val ownerDomains = listOf("fan", "climate", "humidifier", "device_tracker")

    /**
     * What could become tiles, minus what is already in [existing]. With a registry, a purifier is one line instead of
     * twenty: its sensors and switches come along on their own.
     */
    fun candidates(states: List<HaState>, existing: List<Device>, reg: HaRegistry = HaRegistry()): List<HaEntity> {
        val taken = existing.mapNotNull { (it.source as? DeviceSource.Ha)?.entityId }.toSet() + existing.flatMap { d -> d.buttons.map { it.entityId } + d.channels.map { it.entityId } }.toSet()
        // A router lists everything on the Wi-Fi as a tracker. Only a phone with the Home Assistant app also tells its battery.
        val byId = states.filter { !it.entity_id.startsWith("device_tracker.") || isPhone(it.entity_id, states) }.associateBy { it.entity_id }
        fun domain(id: String) = id.substringBefore('.')
        /** The entity that stands for the whole device, if it has one. */
        val owners = reg.devices.keys.associateWith { d -> ownerDomains.firstNotNullOfOrNull { dom -> reg.ofDevice(d).firstOrNull { domain(it.entityId) == dom && !it.hidden && it.entityId in byId } }?.entityId }
        val ac = acRemotes(states.filter { it.entity_id !in taken })
        val inRemote = ac.flatMap { r -> r.buttons.map { it.entityId } }.toSet()
        val single = byId.values.asSequence()
            .filter { domain(it.entity_id) in domains && it.entity_id !in taken && it.entity_id !in inRemote }
            .filter { s -> !HaDetails.isDebug(s.string("friendly_name").orEmpty()) && !HaDetails.isDebug(reg.entities[s.entity_id]?.name.orEmpty()) }
            .mapNotNull { s ->
                val e = reg.entities[s.entity_id]
                if (e?.hidden == true) return@mapNotNull null
                val owner = e?.deviceId?.let { owners[it] }
                // Only hide what the owner's tile really shows. A camera or a second fan on the same device stays its own tile.
                if (owner != null && owner != s.entity_id && domain(s.entity_id) !in ownerDomains && domain(s.entity_id) != "camera") return@mapNotNull null
                if (e?.category != null && owner != s.entity_id) return@mapNotNull null
                val device = reg.device(s.entity_id)?.name
                // One switch on a device is the device, so it takes the name given to it in Home Assistant.
                val alone = e?.deviceId?.let { d -> reg.ofDevice(d).count { domain(it.entityId) == domain(s.entity_id) && it.category == null && !it.hidden } == 1 } == true
                val name = if (device != null && (owner == s.entity_id || (alone && domain(s.entity_id) in setOf("light", "switch")))) device else s.string("friendly_name") ?: prettify(s.entity_id)
                typeFor(s, name)?.let { t -> HaEntity(s.entity_id, tidyName(name), s.state, t, reg.area(s.entity_id), main = t != DeviceType.SENSOR && t != DeviceType.SCENE_BUTTON) }
            }
            .toList()
        return (single + ac).sortedWith(compareBy({ !it.main }, { it.type.ordinal }, { it.name.lowercase() }))
    }

    private fun isPhone(tracker: String, states: List<HaState>) = "sensor.${tracker.substringAfter('.')}_battery_level".let { id -> states.any { it.entity_id == id } }

    /** Whether this tile is the remote that [acRemotes] makes: nothing but scenes named after an AC. */
    fun isAcRemote(d: Device, states: Map<String, HaState>): Boolean = d.type == DeviceType.SCENE_BUTTON && d.buttons.size > 1 &&
        d.buttons.all { b -> b.entityId.startsWith("scene.") && states[b.entityId]?.let { acName.containsMatchIn(it.string("friendly_name") ?: prettify(it.entity_id)) } == true }

    private val acName = Regex("(^|\\s)(ac|a/c|aircon|air conditioner|điều hòa|điều hoà|máy lạnh)(\\s|$)", RegexOption.IGNORE_CASE)

    /**
     * An infrared AC has no entity of its own, only scenes such as "AC On" and "AC 1 hour timer".
     * Together they make one remote, named after whatever the scenes share.
     */
    private fun acRemotes(states: List<HaState>): List<HaEntity> {
        val scenes = states.filter { it.entity_id.startsWith("scene.") }.mapNotNull { s ->
            val full = (s.string("friendly_name") ?: prettify(s.entity_id)).trim()
            if (acName.containsMatchIn(full)) SceneButton(acLabel(acName.replace(full, " ").trim()), s.entity_id) else null
        }.distinctBy { it.label }.sortedBy { acOrder(it.label) }
        if (scenes.size < 2 || scenes.none { it.label == "Bật" || it.label == "Tắt" }) return emptyList()
        return listOf(HaEntity(scenes.first().entityId, "Điều hòa", "", DeviceType.SCENE_BUTTON, buttons = scenes))
    }

    private fun acLabel(rest: String): String {
        val low = rest.lowercase()
        val hours = Regex("(\\d+(?:[.,]\\d+)?)\\s*(?:hours?|h|giờ)").find(low)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        return when {
            low == "on" || low == "turn on" || low == "bật" -> "Bật"
            low == "off" || low == "turn off" || low == "tắt" -> "Tắt"
            "cancel" in low || "hủy" in low || "huỷ" in low -> "Hủy hẹn giờ"
            hours != null && hours < 1 -> "Hẹn ${(hours * 60).toInt()} phút"
            hours != null -> "Hẹn ${if (hours % 1.0 == 0.0) hours.toInt().toString() else hours.toString().replace('.', ',')} giờ"
            else -> rest.replaceFirstChar { it.uppercase() }
        }
    }

    private fun acOrder(label: String): Double = when {
        label == "Bật" -> 0.0
        label == "Tắt" -> 1.0
        label.startsWith("Hẹn") -> Regex("[\\d,]+").find(label)!!.value.replace(',', '.').toDouble().let { if ("phút" in label) 2 + it / 100 else 3 + it }
        label.startsWith("Hủy") -> 900.0
        else -> 500.0
    }

    fun toDevice(e: HaEntity, roomId: String, existingIds: Set<String>): Device {
        val base = (if (e.buttons.size > 1) "ac_remote" else e.entityId.substringAfter('.')).replace(Regex("[^a-z0-9_]"), "_")
        var id = base
        var n = 2
        while (id in existingIds) id = "${base}_${n++}"
        return Device(
            id = id,
            name = e.name,
            roomId = roomId,
            type = e.type,
            source = DeviceSource.Ha(e.entityId),
            buttons = e.buttons.ifEmpty { if (e.type == DeviceType.SCENE_BUTTON) listOf(SceneButton(e.name, e.entityId)) else emptyList() },
            favourite = e.main,
        )
    }

    fun prettify(entityId: String) = entityId.substringAfter('.').replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** What Home Assistant with Tuya and Xiaomi Home might still have to offer, for the demo build's device picker. */
object DemoHaStates {
    private fun s(id: String, name: String, vararg attrs: Pair<String, String>) = HaState(
        id, "off",
        kotlinx.serialization.json.buildJsonObject {
            put("friendly_name", kotlinx.serialization.json.JsonPrimitive(name))
            attrs.forEach { (k, v) -> put(k, kotlinx.serialization.json.JsonPrimitive(v)) }
        },
    )

    val list = listOf(
        s("switch.tuya_hallway_light", "Đèn hành lang"),
        s("switch.tuya_balcony_light", "Đèn ban công"),
        s("fan.living_tower_fan", "Quạt tháp"),
        s("scene.living_ac_on", "AC On"), s("scene.living_ac_off", "AC Off"), s("scene.living_ac_1h", "AC 1 hour timer"), s("scene.living_ac_2h", "AC 2 hours timer"), s("scene.living_ac_cancel", "AC cancel timer"),
        s("sensor.kitchen_temperature", "Nhiệt độ bếp", "device_class" to "temperature"),
        s("scene.all_lights_off", "Tắt hết đèn"),
    )
    private fun dev(id: String, name: String, area: String) = HaRegDevice(id, name, area, null)
    val registry = HaRegistry(
        entities = listOf("switch.tuya_hallway_light" to "d1", "switch.tuya_balcony_light" to "d2", "fan.living_tower_fan" to "d3").associate { (e, d) -> e to HaRegEntity(e, d, null, null, null, false) },
        devices = listOf(dev("d1", "Đèn hành lang", "a1"), dev("d2", "Đèn ban công", "a1"), dev("d3", "Quạt tháp", "a2")).associateBy { it.id },
        areas = mapOf("a1" to "Hành lang", "a2" to "Phòng khách"),
    )
}
