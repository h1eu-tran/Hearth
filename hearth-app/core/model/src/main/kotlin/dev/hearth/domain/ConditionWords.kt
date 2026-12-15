package dev.hearth.domain

import dev.hearth.model.Condition
import dev.hearth.model.HearthConfig
import dev.hearth.model.Language
import dev.hearth.model.Measure

/** Conditions in plain words, written to fit in the middle of a sentence: "PC is on and it's 17:00 to 02:00". */
object ConditionWords {
    fun text(c: Condition, cfg: HearthConfig, lang: Language): String {
        fun t(vi: String, en: String) = if (lang == Language.VI) vi else en
        fun at(m: Int) = "%02d:%02d".format(m / 60, m % 60)
        return when (c) {
            is Condition.PcIs -> if (c.on) t("PC đang bật", "PC is on") else t("PC đang tắt", "PC is off")
            is Condition.AtHome -> if (c.home) t("tablet ở nhà", "tablet is home") else t("tablet không ở nhà", "tablet is away")
            is Condition.InternetUp -> if (c.up) t("có Internet", "internet is up") else t("mất Internet", "internet is down")
            is Condition.TimeBetween -> t("từ ${at(c.fromMinute)} đến ${at(c.toMinute)}", "${at(c.fromMinute)} to ${at(c.toMinute)}")
            is Condition.DeviceIs -> (cfg.device(c.deviceId)?.name ?: c.deviceId) + if (c.on) t(" đang bật", " is on") else t(" đang tắt", " is off")
            is Condition.ReadingIs -> {
                val who = cfg.device(c.deviceId)?.name ?: c.deviceId
                val side = if (c.above) t("trên", "above") else t("dưới", "below")
                t("${word(c.measure, lang)} $who", "$who ${word(c.measure, lang)}") + " $side " + amount(c.measure, c.value, lang)
            }
        }
    }

    /** "nhiệt độ", "độ ẩm", "PM2.5". */
    fun word(m: Measure, lang: Language): String {
        fun t(vi: String, en: String) = if (lang == Language.VI) vi else en
        return when (m) {
            Measure.TEMPERATURE -> t("nhiệt độ", "temperature")
            Measure.HUMIDITY -> t("độ ẩm", "humidity")
            Measure.PM25 -> "PM2.5"
        }
    }

    /** "28,5°C", "70%", "50 µg/m³". */
    fun amount(m: Measure, v: Double, lang: Language): String {
        val n = if (v % 1.0 == 0.0) v.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, v).let { if (lang == Language.VI) it.replace('.', ',') else it }
        return n + when (m) { Measure.TEMPERATURE -> "°C"; Measure.HUMIDITY -> "%"; Measure.PM25 -> " µg/m³" }
    }

    fun all(list: List<Condition>, cfg: HearthConfig, lang: Language): String = list.joinToString(if (lang == Language.VI) " và " else " and ") { text(it, cfg, lang) }
}
