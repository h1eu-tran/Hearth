package dev.hearth.domain

import dev.hearth.model.Language

/**
 * Plain names for the modes, switches and choices Home Assistant hands over in English.
 * Anything not listed keeps the name it came with, so nothing is hidden or guessed at.
 */
object DeviceWords {
    private class Word(val vi: String, val en: String, val icon: String? = null)

    private val modes = mapOf(
        "auto" to Word("Tự động", "Auto"), "sleep" to Word("Ngủ", "Sleep"), "manual" to Word("Thủ công", "Manual"), "level" to Word("Theo mức", "By level"),
        "favorite" to Word("Yêu thích", "Favourite"), "favourite" to Word("Yêu thích", "Favourite"), "natural" to Word("Tự nhiên", "Natural"), "nature" to Word("Tự nhiên", "Natural"),
        "natural wind" to Word("Tự nhiên", "Natural"), "normal" to Word("Thường", "Normal"), "straight wind" to Word("Thường", "Normal"), "baby" to Word("Em bé", "Baby"),
        "smart" to Word("Thông minh", "Smart"), "silent" to Word("Yên tĩnh", "Silent"), "quiet" to Word("Yên tĩnh", "Quiet"), "strong" to Word("Mạnh", "Strong"), "turbo" to Word("Tối đa", "Turbo"),
        "eco" to Word("Tiết kiệm", "Eco"), "none" to Word("Không", "None"),
        "cool" to Word("Làm mát", "Cool"), "heat" to Word("Sưởi", "Heat"), "dry" to Word("Hút ẩm", "Dry"), "fan_only" to Word("Chỉ quạt", "Fan only"), "heat_cool" to Word("Tự động", "Auto"),
    )
    private val options = modes + mapOf(
        "on" to Word("Bật", "On"), "off" to Word("Tắt", "Off"), "dim" to Word("Mờ", "Dim"), "bright" to Word("Sáng", "Bright"), "low" to Word("Thấp", "Low"), "medium" to Word("Vừa", "Medium"),
        "high" to Word("Cao", "High"), "celsius" to Word("°C", "°C"), "fahrenheit" to Word("°F", "°F"),
    )

    /** Checked in order, so the more exact name comes first. The order is also the order on screen. */
    private val controls = listOf(
        listOf("vertical angle") to Word("Góc đảo dọc", "Vertical angle", "move-vertical"),
        listOf("vertical") to Word("Đảo gió dọc", "Vertical swing", "move-vertical"),
        listOf("horizontal angle", "swing angle") to Word("Góc đảo ngang", "Swing angle", "move-horizontal"),
        listOf("horizontal", "oscillat", "swing") to Word("Đảo gió ngang", "Swing", "move-horizontal"),
        listOf("favorite level", "favourite level", "favorite fan level") to Word("Mức thủ công", "Manual level", "gauge"),
        listOf("negative ion", "anion", "ionizer") to Word("Ion âm", "Negative ions", "sparkles"),
        listOf("screen", "display brightness") to Word("Màn hình máy", "Display", "sun-medium"),
        listOf("alarm", "buzzer", "beep") to Word("Âm báo", "Beeps", "volume-2"),
        listOf("child lock", "physical control") to Word("Khóa trẻ em", "Child lock", "lock"),
        listOf("indicator") to Word("Đèn báo", "Indicator light", "lightbulb"),
        listOf("temperature display", "temperature unit") to Word("Đơn vị nhiệt độ", "Temperature unit", "thermometer"),
    )

    /** An AC's modes, presets and fan speeds keep the English names that its remote and Home Assistant use. */
    private val acIcons = mapOf(
        "auto" to "refresh-cw", "heat_cool" to "refresh-cw", "cool" to "snowflake", "heat" to "flame", "dry" to "droplets", "fan_only" to "fan", "off" to "power",
        "none" to "circle-dot", "home" to "house", "sleep" to "bed", "eco" to "leaf", "comfort" to "sofa", "away" to "log-out", "boost" to "rocket", "activity" to "activity",
    )
    private val acModes = setOf("auto", "heat_cool", "cool", "heat", "dry", "fan_only")

    fun ac(raw: String): String = raw.trim().replace('_', ' ').replaceFirstChar { it.uppercase() }
    fun acIcon(raw: String): String? = acIcons[key(raw).replace(' ', '_')]
    /** Whether [raw] is the name of an AC mode, as in "Cool", the number that holds the temperature of that mode. */
    fun isAcMode(raw: String): Boolean = key(raw).replace(' ', '_') in acModes

    private val airQuality = mapOf(
        "excellent" to Word("Rất tốt", "Excellent"), "good" to Word("Tốt", "Good"), "moderate" to Word("Trung bình", "Moderate"), "fair" to Word("Trung bình", "Fair"),
        "poor" to Word("Kém", "Poor"), "bad" to Word("Kém", "Bad"), "unhealthy" to Word("Có hại", "Unhealthy"), "serious" to Word("Rất kém", "Serious"), "severe" to Word("Rất kém", "Severe"), "heavy pollution" to Word("Rất kém", "Very poor"), "hazardous" to Word("Nguy hại", "Hazardous"),
    )

    private fun Word.say(lang: Language) = if (lang == Language.VI) vi else en
    private fun key(raw: String) = raw.trim().lowercase()
    private fun find(raw: String) = controls.indexOfFirst { (words, _) -> words.any { it in key(raw).replace('_', ' ').replace('-', ' ') } }

    fun mode(raw: String, lang: Language): String = modes[key(raw)]?.say(lang) ?: raw
    fun option(raw: String, lang: Language): String = options[key(raw)]?.say(lang) ?: raw
    fun air(raw: String, lang: Language): String = airQuality[key(raw)]?.say(lang) ?: raw

    /** [light] is the lamp built into the device, which HA often just calls "Light". */
    fun control(raw: String, lang: Language, light: Boolean = false): String =
        if (light) (if (lang == Language.VI) "Đèn" else "Light") else find(raw).takeIf { it >= 0 }?.let { controls[it].second.say(lang) } ?: raw

    fun controlIcon(raw: String, light: Boolean = false): String = if (light) "lightbulb" else find(raw).takeIf { it >= 0 }?.let { controls[it].second.icon } ?: "sliders-horizontal"

    /** Where a control goes in a list: things used every day first, unknown ones after those we know. */
    fun order(raw: String, light: Boolean = false): Int = if (light) -1 else find(raw).let { if (it < 0) controls.size else it }

    /** PM2.5 in words, in the steps Xiaomi purifiers use (35 and under is good). US EPA is stricter: it calls 12 to 35 moderate. */
    fun pm25(v: Int, lang: Language): String = when {
        v <= 12 -> if (lang == Language.VI) "Rất tốt" else "Excellent"
        v <= 35 -> if (lang == Language.VI) "Tốt" else "Good"
        v <= 55 -> if (lang == Language.VI) "Trung bình" else "Moderate"
        v <= 150 -> if (lang == Language.VI) "Kém" else "Poor"
        else -> if (lang == Language.VI) "Rất kém" else "Very poor"
    }
}
