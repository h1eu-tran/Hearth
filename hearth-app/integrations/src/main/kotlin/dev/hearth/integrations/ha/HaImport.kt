package dev.hearth.integrations.ha

import dev.hearth.model.Device
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceType
import dev.hearth.model.SceneButton

/** One Home Assistant entity the user can add to a room, with the tile type Hearth would use for it. */
data class HaEntity(val entityId: String, val name: String, val state: String, val type: DeviceType)

/** Turns Home Assistant's entity list into devices for Hearth's rooms. Pure, so it is tested on the JVM. */
object HaImport {
    /** Domains that make a useful tile. Everything else (automations, updates, zones…) is left out. */
    private val domains = setOf("light", "switch", "fan", "climate", "camera", "sensor", "binary_sensor", "scene", "script", "button", "humidifier", "media_player")

    fun typeFor(s: HaState): DeviceType? {
        val domain = s.entity_id.substringBefore('.')
        val id = s.entity_id.lowercase()
        val name = (s.string("friendly_name") ?: "").lowercase()
        return when (domain) {
            "light" -> if ("strip" in id || "led" in id || "dây" in name) DeviceType.STRIP else DeviceType.LIGHT
            "switch" -> DeviceType.PLUG
            "fan" -> if ("purifier" in id || "air_purifier" in id || "lọc" in name || "purifier" in name) DeviceType.PURIFIER else DeviceType.FAN
            "humidifier" -> DeviceType.PURIFIER
            "climate" -> DeviceType.CLIMATE
            "camera" -> DeviceType.CAMERA
            "sensor" -> if (s.string("device_class") in setOf("temperature", "humidity", "pm25", "power", "energy") || s.string("unit_of_measurement") != null) DeviceType.SENSOR else null
            "binary_sensor" -> DeviceType.SENSOR
            "scene", "script", "button" -> DeviceType.SCENE_BUTTON
            else -> null
        }
    }

    /** Entities that could become tiles, minus those already in [existing], sorted by type then name. */
    fun candidates(states: List<HaState>, existing: List<Device>): List<HaEntity> {
        val taken = existing.mapNotNull { (it.source as? DeviceSource.Ha)?.entityId }.toSet() +
            existing.flatMap { d -> d.buttons.map { it.entityId } }.toSet()
        return states.asSequence()
            .filter { it.entity_id.substringBefore('.') in domains && it.entity_id !in taken }
            .mapNotNull { s -> typeFor(s)?.let { HaEntity(s.entity_id, s.string("friendly_name") ?: prettify(s.entity_id), s.state, it) } }
            .sortedWith(compareBy({ it.type.ordinal }, { it.name.lowercase() }))
            .toList()
    }

    fun toDevice(e: HaEntity, roomId: String, existingIds: Set<String>): Device {
        val base = e.entityId.substringAfter('.').replace(Regex("[^a-z0-9_]"), "_")
        var id = base
        var n = 2
        while (id in existingIds) id = "${base}_${n++}"
        return Device(
            id = id,
            name = e.name,
            roomId = roomId,
            type = e.type,
            source = DeviceSource.Ha(e.entityId),
            buttons = if (e.type == DeviceType.SCENE_BUTTON) listOf(SceneButton(e.name, e.entityId)) else emptyList(),
        )
    }

    fun prettify(entityId: String) = entityId.substringAfter('.').replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** What a fresh Home Assistant with Tuya and Xiaomi Home might list, for the demo build's device picker. */
object DemoHaStates {
    private fun s(id: String, name: String, vararg attrs: Pair<String, String>) = HaState(
        id, "off",
        kotlinx.serialization.json.buildJsonObject {
            put("friendly_name", kotlinx.serialization.json.JsonPrimitive(name))
            attrs.forEach { (k, v) -> put(k, kotlinx.serialization.json.JsonPrimitive(v)) }
        },
    )

    val list = listOf(
        s("light.ceiling_bedroom", "Đèn trần phòng ngủ"),
        s("switch.tuya_wall_switch_1", "Công tắc hành lang"),
        s("fan.xiaomi_smart_fan_2", "Quạt Xiaomi"),
        s("fan.xiaomi_air_purifier_4_lite", "Máy lọc không khí"),
        s("climate.tuya_ir_air_conditioner", "Điều hòa (IR)"),
        s("sensor.purifier_pm25", "PM2.5", "device_class" to "pm25"),
        s("scene.movie_night", "Xem phim"),
    )
}
