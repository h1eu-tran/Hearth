package dev.hearth.domain

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sin

/** A day in the Vietnamese lunar calendar. [leap] marks a day in a leap month. */
data class LunarDate(val day: Int, val month: Int, val year: Int, val leap: Boolean) {
    /** "Ất Tỵ", the year's name in the sixty-year cycle. */
    val yearName: String get() = STEMS[(year + 6) % 10] + " " + BRANCHES[(year + 8) % 12]

    companion object {
        private val STEMS = listOf("Giáp", "Ất", "Bính", "Đinh", "Mậu", "Kỷ", "Canh", "Tân", "Nhâm", "Quý")
        private val BRANCHES = listOf("Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ", "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi")
    }
}

/**
 * Solar to lunar, after Hồ Ngọc Đức's well-known algorithm (astronomical new moons and solar terms),
 * computed for Vietnam's time zone, UTC+7. Good for the years 1900 to 2100.
 */
object Lunar {
    private const val TZ = 7.0

    private fun jd(d: LocalDate): Int {
        val a = (14 - d.monthValue) / 12
        val y = d.year + 4800 - a
        val m = d.monthValue + 12 * a - 3
        return d.dayOfMonth + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
    }

    private fun newMoon(k: Int): Double {
        val t = k / 1236.85; val t2 = t * t; val t3 = t2 * t; val dr = PI / 180
        var jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * t2 - 0.000000155 * t3
        jd1 += 0.00033 * sin((166.56 + 132.87 * t - 0.009173 * t2) * dr)
        val m = 359.2242 + 29.10535608 * k - 0.0000333 * t2 - 0.00000347 * t3
        val mpr = 306.0253 + 385.81691806 * k + 0.0107306 * t2 + 0.00001236 * t3
        val f = 21.2964 + 390.67050646 * k - 0.0016528 * t2 - 0.00000239 * t3
        var c1 = (0.1734 - 0.000393 * t) * sin(m * dr) + 0.0021 * sin(2 * dr * m)
        c1 = c1 - 0.4068 * sin(mpr * dr) + 0.0161 * sin(dr * 2 * mpr)
        c1 -= 0.0004 * sin(dr * 3 * mpr)
        c1 = c1 + 0.0104 * sin(dr * 2 * f) - 0.0051 * sin(dr * (m + mpr))
        c1 = c1 - 0.0074 * sin(dr * (m - mpr)) + 0.0004 * sin(dr * (2 * f + m))
        c1 = c1 - 0.0004 * sin(dr * (2 * f - m)) - 0.0006 * sin(dr * (2 * f + mpr))
        c1 = c1 + 0.0010 * sin(dr * (2 * f - mpr)) + 0.0005 * sin(dr * (2 * mpr + m))
        val deltat = if (t < -11) 0.001 + 0.000839 * t + 0.0002261 * t2 - 0.00000845 * t3 - 0.000000081 * t * t3
        else -0.000278 + 0.000265 * t + 0.000262 * t2
        return jd1 + c1 - deltat
    }

    private fun sunLongitude(jdn: Double): Double {
        val t = (jdn - 2451545.0) / 36525; val t2 = t * t; val dr = PI / 180
        val m = 357.52910 + 35999.05030 * t - 0.0001559 * t2 - 0.00000048 * t * t2
        val l0 = 280.46645 + 36000.76983 * t + 0.0003032 * t2
        var dl = (1.914600 - 0.004817 * t - 0.000014 * t2) * sin(dr * m)
        dl = dl + (0.019993 - 0.000101 * t) * sin(dr * 2 * m) + 0.000290 * sin(dr * 3 * m)
        var l = (l0 + dl) * dr
        l -= PI * 2 * floor(l / (PI * 2))
        return l
    }

    private fun newMoonDay(k: Int) = floor(newMoon(k) + 0.5 + TZ / 24).toInt()
    private fun sunSector(dayNumber: Int) = floor(sunLongitude(dayNumber - 0.5 - TZ / 24) / PI * 6).toInt()

    private fun month11(year: Int): Int {
        val off = jd(LocalDate.of(year, 12, 31)) - 2415021
        val k = floor(off / 29.530588853).toInt()
        var nm = newMoonDay(k)
        if (sunSector(nm) >= 9) nm = newMoonDay(k - 1)
        return nm
    }

    private fun leapOffset(a11: Int): Int {
        val k = floor((a11 - 2415021.076998695) / 29.530588853 + 0.5).toInt()
        var i = 1
        var arc = sunSector(newMoonDay(k + i))
        var last: Int
        do { last = arc; i++; arc = sunSector(newMoonDay(k + i)) } while (arc != last && i < 14)
        return i - 1
    }

    fun of(date: LocalDate): LunarDate {
        val dayNumber = jd(date)
        val k = floor((dayNumber - 2415021.076998695) / 29.530588853).toInt()
        var monthStart = newMoonDay(k + 1)
        if (monthStart > dayNumber) monthStart = newMoonDay(k)
        var a11 = month11(date.year)
        var b11 = a11
        val lunarYear: Int
        if (a11 >= monthStart) { lunarYear = date.year; a11 = month11(date.year - 1) }
        else { lunarYear = date.year + 1; b11 = month11(date.year + 1) }
        val day = dayNumber - monthStart + 1
        val diff = floor((monthStart - a11) / 29.0).toInt()
        var leap = false
        var month = diff + 11
        if (b11 - a11 > 365) {
            val leapDiff = leapOffset(a11)
            if (diff >= leapDiff) { month = diff + 10; if (diff == leapDiff) leap = true }
        }
        if (month > 12) month -= 12
        val year = if (month >= 11 && diff < 4) lunarYear - 1 else lunarYear
        return LunarDate(day, month, year, leap)
    }
}

/** A day worth naming on the rest screen. */
data class Holiday(val date: LocalDate, val name: String)

object Holidays {
    private val solar = listOf(
        (1 to 1) to "Tết Dương lịch", (2 to 14) to "Lễ Tình nhân", (3 to 8) to "Quốc tế Phụ nữ", (4 to 30) to "Ngày Thống nhất",
        (5 to 1) to "Quốc tế Lao động", (6 to 1) to "Quốc tế Thiếu nhi", (9 to 2) to "Quốc khánh", (10 to 20) to "Phụ nữ Việt Nam",
        (11 to 20) to "Nhà giáo Việt Nam", (12 to 24) to "Đêm Giáng sinh", (12 to 25) to "Giáng sinh",
    )
    private val lunar = listOf(
        (1 to 1) to "Tết Nguyên đán", (1 to 15) to "Rằm tháng Giêng", (3 to 10) to "Giỗ Tổ Hùng Vương", (4 to 15) to "Lễ Phật đản",
        (5 to 5) to "Tết Đoan ngọ", (7 to 15) to "Lễ Vu lan", (8 to 15) to "Tết Trung thu", (12 to 23) to "Ông Công Ông Táo",
    )

    fun on(d: LocalDate): String? {
        solar.firstOrNull { it.first == d.monthValue to d.dayOfMonth }?.let { return it.second }
        val l = Lunar.of(d)
        if (l.leap) return null
        return lunar.firstOrNull { it.first == l.month to l.day }?.second
    }

    /** The next named day within [days], today included. */
    fun next(from: LocalDate, days: Int = 45): Holiday? =
        (0 until days).asSequence().map { from.plusDays(it.toLong()) }.firstNotNullOfOrNull { d -> on(d)?.let { Holiday(d, it) } }
}
