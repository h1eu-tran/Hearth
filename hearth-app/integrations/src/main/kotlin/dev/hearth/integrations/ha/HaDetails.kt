package dev.hearth.integrations.ha

import dev.hearth.domain.DeviceWords
import dev.hearth.model.ControlKind
import dev.hearth.model.DeviceControl
import dev.hearth.model.Reading
import dev.hearth.model.ReadingKind

/**
 * Reads the other entities of a device. A purifier is one fan entity in Home Assistant, with its PM2.5, filter,
 * child lock and screen as separate entities beside it. Pure, so it is tested on the JVM.
 */
object HaDetails {
    /** Xiaomi Home marks the maker's private, undocumented values with a star. They mean nothing on a wall. */
    fun isDebug(name: String) = name.trimStart().startsWith("*") || " * " in name

    /** The entity's own name, without the device's name in front. */
    fun shortName(s: HaState, reg: HaRegistry): String {
        val own = reg.entities[s.entity_id]?.name?.trim()
        val full = s.string("friendly_name")?.trim()
        val device = reg.device(s.entity_id)?.name?.trim()
        val cut = full?.let { f -> if (device != null && f.length > device.length && f.startsWith(device, true)) f.drop(device.length).trim() else f }
        return own ?: cut ?: HaImport.prettify(s.entity_id)
    }

    private fun blank(v: String) = v == "unknown" || v == "unavailable" || v.isBlank()

    private fun kindOf(s: HaState, name: String): ReadingKind? {
        val cls = s.string("device_class")
        val unit = s.string("unit_of_measurement").orEmpty()
        val n = "${s.entity_id.substringAfter('.')} $name".lowercase().replace('_', ' ').replace('-', ' ')
        return when {
            cls == "pm25" || "pm2.5" in n || "pm2 5" in n || "pm25" in n -> ReadingKind.PM25
            cls == "pm10" || "pm10" in n -> ReadingKind.PM10
            "filter" in n -> when {
                "used" in n -> if (unit.lowercase() in setOf("d", "day", "days", "h", "hour", "hours")) ReadingKind.FILTER_USED else null
                unit == "%" -> ReadingKind.FILTER_LIFE
                unit.lowercase() in setOf("d", "day", "days", "h", "hour", "hours") || (unit.isEmpty() && "left" in n) -> ReadingKind.FILTER_DAYS
                else -> null
            }
            cls == "temperature" -> ReadingKind.TEMPERATURE
            cls == "humidity" -> ReadingKind.HUMIDITY
            cls == "carbon_dioxide" -> ReadingKind.CO2
            cls != null && cls.startsWith("volatile_organic") -> ReadingKind.TVOC
            cls == "power" -> ReadingKind.POWER
            "air quality" in n -> ReadingKind.AIR_QUALITY
            "fault" in n -> ReadingKind.FAULT
            unit == "°C" || unit == "°F" -> ReadingKind.TEMPERATURE
            "humidity" in n && unit == "%" -> ReadingKind.HUMIDITY
            else -> null
        }
    }

    private class FixedAngle(val part: String, val gate: String, val off: String, val on: String)

    /**
     * A choice between two angles that the maker files as a plain on/off, by model. The Lumias F09's vertical swing covers
     * 45° or 90°, and the angle only shows while that swing is on. Its public spec doesn't say which is which; this order was checked on the fan itself.
     */
    private val fixedAngles = mapOf("nwt.fan.lusf09" to FixedAngle("_vertical_angle", "_vertical_swing", "45°", "90°"))

    /** One reading per kind, in the order of [ReadingKind]. */
    fun readings(states: List<HaState>, reg: HaRegistry): List<Reading> = states.asSequence()
        .filter { it.entity_id.startsWith("sensor.") && !blank(it.state) }
        .mapNotNull { s ->
            val name = shortName(s, reg)
            if (isDebug(name) || isDebug(s.string("friendly_name").orEmpty())) return@mapNotNull null
            kindOf(s, name)?.let { k ->
                val unit = s.string("unit_of_measurement")
                val hours = s.state.toDoubleOrNull()?.takeIf { k == ReadingKind.FILTER_DAYS && unit?.lowercase() in setOf("h", "hour", "hours") }
                // Days left are kept in days; time used is kept in hours, the unit Xiaomi counts it in.
                val usedDays = s.state.toDoubleOrNull()?.takeIf { k == ReadingKind.FILTER_USED && unit?.lowercase() in setOf("d", "day", "days") }
                when {
                    hours != null -> Reading(k, (hours / 24).toInt().toString(), "d")
                    usedDays != null -> Reading(k, (usedDays * 24).toInt().toString(), "h")
                    else -> Reading(k, s.state, unit)
                }
            }
        }
        .distinctBy { it.kind }.sortedBy { it.kind.ordinal }.toList()

    /** Switches, choices, numbers and lamps that belong to the device. Its own on/off is left out, since the tile already has it. */
    fun controls(states: List<HaState>, reg: HaRegistry): List<DeviceControl> = states.mapNotNull { s ->
        val name = shortName(s, reg)
        if (isDebug(name) || isDebug(s.string("friendly_name").orEmpty())) return@mapNotNull null
        val kind = when (s.entity_id.substringBefore('.')) {
            "switch" -> ControlKind.SWITCH
            "light" -> ControlKind.LIGHT
            "select" -> ControlKind.SELECT
            "number" -> ControlKind.NUMBER
            "button" -> ControlKind.BUTTON
            else -> return@mapNotNull null
        }
        val low = name.lowercase()
        if (kind == ControlKind.BUTTON && ("toggle" in low || "on/off" in low || "identify" in low || "restart" in low || "info" in low)) return@mapNotNull null
        val angle = fixedAngles[reg.device(s.entity_id)?.model]?.takeIf { kind == ControlKind.SWITCH && it.part in s.entity_id }
        if (angle != null) return@mapNotNull DeviceControl(
            s.entity_id, name, ControlKind.SELECT, s.state.takeUnless { blank(it) }, options = listOf("off", "on"), labels = listOf(angle.off, angle.on),
            gate = states.firstOrNull { it.entity_id.startsWith("switch.") && angle.gate in it.entity_id }?.entity_id, available = s.state != "unavailable",
        )
        DeviceControl(
            s.entity_id, name, kind, s.state.takeUnless { blank(it) || kind == ControlKind.BUTTON },
            options = s.list("options"), min = s.double("min") ?: 0.0, max = s.double("max") ?: 100.0, step = s.double("step") ?: 1.0,
            unit = s.string("unit_of_measurement"), available = s.state != "unavailable",
        )
    }.sortedBy { DeviceWords.order(it.name, it.kind == ControlKind.LIGHT) }
}
