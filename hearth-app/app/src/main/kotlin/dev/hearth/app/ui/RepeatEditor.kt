package dev.hearth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hearth.domain.CalendarZone
import dev.hearth.domain.EventDraft
import dev.hearth.domain.Repeat
import dev.hearth.domain.RepeatUnit
import dev.hearth.domain.onFirstRepeat
import dev.hearth.model.Language
import dev.hearth.ui.components.Chip
import dev.hearth.ui.theme.HearthType
import java.time.DayOfWeek
import java.time.LocalDate

private const val MOST_TIMES = 730

/** "thứ 3 lần thứ 3" or "thứ 3 cuối cùng": which weekday of its month [day] is. */
private fun nthWeekday(day: LocalDate, lang: Language): String {
    val n = Repeat.nth(day)
    val name = weekday(day, lang)
    return if (lang == Language.VI) name.lowercase() + if (n < 0) " cuối cùng" else " lần thứ $n"
    else (if (n < 0) "last" else listOf("first", "second", "third", "fourth")[n - 1]) + " $name"
}

private fun dayMonth(day: LocalDate) = "%02d/%02d".format(day.dayOfMonth, day.monthValue)

/** The usual ways to repeat, worded for the day the event starts on, and a custom one. */
@Composable
internal fun RepeatEditor(d: EventDraft, set: (Repeat?) -> Unit) {
    val lang = LocalLang.current
    val day = d.start.toLocalDate()
    var custom by remember { mutableStateOf(false) }
    val usual = listOf(
        null to tr("Không lặp lại", "Does not repeat"),
        Repeat(RepeatUnit.DAY) to tr("Hằng ngày", "Daily"),
        Repeat(RepeatUnit.WEEK) to tr("Hằng tuần vào ${weekday(day, lang).lowercase()}", "Weekly on ${weekday(day, lang)}"),
        Repeat(RepeatUnit.MONTH, byWeekday = true) to tr("Hằng tháng vào ${nthWeekday(day, lang)}", "Monthly on the ${nthWeekday(day, lang)}"),
        Repeat(RepeatUnit.YEAR) to tr("Hằng năm vào ${dayMonth(day)}", "Annually on ${dayMonth(day)}"),
        Repeat.WORKDAYS to tr("Thứ 2 đến thứ 6", "Every weekday (Monday to Friday)"),
    )
    Column {
        Text(tr("Lặp lại", "Repeat"), style = HearthType.Small)
        Spacer(Modifier.height(8.dp))
        ChipFlow {
            usual.forEach { (r, text) -> Chip(text, !custom && d.repeat == r, { custom = false; set(r) }) }
            Chip(tr("Tùy chỉnh…", "Custom…"), custom, {
                if (!custom) {
                    custom = true
                    // Goes on from what was picked; from nothing, weekly.
                    val r = d.repeat ?: Repeat(RepeatUnit.WEEK)
                    set(if (r.unit == RepeatUnit.WEEK && r.days.isEmpty()) r.copy(days = setOf(day.dayOfWeek)) else r)
                }
            })
        }
    }
    val r = d.repeat ?: return
    if (custom) CustomRepeat(r, day, set)
    val first = d.onFirstRepeat().start.toLocalDate()
    if (first != day) Text(tr("Lần đầu tiên: ", "First time: ") + dayName(first, LocalDate.now(CalendarZone), lang), style = HearthType.Tiny)
}

@Composable
private fun CustomRepeat(r: Repeat, day: LocalDate, set: (Repeat) -> Unit) {
    val lang = LocalLang.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Pick(RepeatUnit.entries, r.unit, { u ->
            when (u) { RepeatUnit.DAY -> lang.t("Theo ngày", "By day"); RepeatUnit.WEEK -> lang.t("Theo tuần", "By week"); RepeatUnit.MONTH -> lang.t("Theo tháng", "By month"); RepeatUnit.YEAR -> lang.t("Theo năm", "By year") }
        }) { u -> if (u != r.unit) set(r.copy(unit = u, days = if (u == RepeatUnit.WEEK) setOf(day.dayOfWeek) else emptySet(), byWeekday = false)) }
        EditRow(tr("Lặp lại mỗi", "Repeat every")) {
            val n = r.every
            val text = when (r.unit) {
                RepeatUnit.DAY -> tr("$n ngày", if (n == 1) "1 day" else "$n days")
                RepeatUnit.WEEK -> tr("$n tuần", if (n == 1) "1 week" else "$n weeks")
                RepeatUnit.MONTH -> tr("$n tháng", if (n == 1) "1 month" else "$n months")
                RepeatUnit.YEAR -> tr("$n năm", if (n == 1) "1 year" else "$n years")
            }
            Stepper(text, { set(r.copy(every = (n - 1).coerceAtLeast(1))) }, { set(r.copy(every = (n + 1).coerceAtMost(99))) }, label = tr("khoảng lặp", "repeat interval"))
        }
        if (r.unit == RepeatUnit.WEEK) ChipFlow {
            // At least one day stays on.
            DayOfWeek.entries.forEach { w -> Chip(dayShort(w.value, lang), w in r.days, { (if (w in r.days) r.days - w else r.days + w).let { if (it.isNotEmpty()) set(r.copy(days = it)) } }) }
        }
        if (r.unit == RepeatUnit.MONTH) {
            Pick(listOf(false, true), r.byWeekday, { if (it) nthWeekday(day, lang).replaceFirstChar { c -> c.uppercase() } else lang.t("Ngày ${day.dayOfMonth}", "Day ${day.dayOfMonth}") }) { set(r.copy(byWeekday = it)) }
            if (!r.byWeekday && day.dayOfMonth > 28) Text(tr("Tháng không có ngày ${day.dayOfMonth} sẽ được bỏ qua.", "Months without a day ${day.dayOfMonth} are skipped."), style = HearthType.Tiny)
        }
        Column {
            Text(tr("Kết thúc", "Ends"), style = HearthType.Small)
            Spacer(Modifier.height(8.dp))
            Pick(listOf(false, true), r.times != null, { if (it) lang.t("Sau số lần", "After a number of times") else lang.t("Không bao giờ", "Never") }) { ends -> if (ends != (r.times != null)) set(r.copy(times = if (ends) 10 else null)) }
        }
        r.times?.let { n ->
            // Zero stands for a number that can't be used, and keeps Save off.
            fun read(s: String) = s.trim().toIntOrNull()?.takeIf { it in 1..MOST_TIMES } ?: 0
            Field(tr("Số lần", "Times"), "$n", { set(r.copy(times = read(it))) }, number = true, key = "times", autosave = false, error = { if (read(it) == 0) lang.t("Nhập số từ 1 đến $MOST_TIMES", "Enter a number from 1 to $MOST_TIMES") else null })
            if (n > 0) r.dates(day).last().let { Text(tr("Lần cuối: ", "Last time: ") + "${dayMonth(it)}/${it.year}", style = HearthType.Tiny) }
        }
    }
}
