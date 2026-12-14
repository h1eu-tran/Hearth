package dev.hearth.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hearth.model.AmbientTheme
import dev.hearth.model.ClockStyle
import dev.hearth.model.IdleSettings
import dev.hearth.ui.components.*
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType

/** Tablet → Rest screen: the background behind the whole app, and what the rest screen shows. Changes apply at once. */
@Composable
internal fun IdleSettingsPage() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val weather by g.weather.weather.state()
    val s = cfg.tablet.idle
    fun set(f: (IdleSettings) -> IdleSettings) = g.scope.launchUpdate(g) { it.copy(tablet = it.tablet.copy(idle = f(it.tablet.idle))) }
    val themes = listOf(
        AmbientTheme.AUTO to lang.t("Tự động", "Auto"), AmbientTheme.DAWN to lang.t("Bình minh", "Dawn"), AmbientTheme.DAY to lang.t("Ban ngày", "Day"),
        AmbientTheme.DUSK to lang.t("Hoàng hôn", "Dusk"), AmbientTheme.NIGHT to lang.t("Đêm", "Night"),
    )
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1.15f).fillMaxHeight()) {
            CardHeader("palette", tr("Nền chuyển động", "Moving background"), sub = tr("cho cả app", "for the whole app"))
            Spacer(Modifier.height(14.dp))
            // The one live preview: the chosen light, moving at the chosen speed, with a clock to judge contrast by.
            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(22.dp)).border(1.dp, HearthColors.Border2, RoundedCornerShape(22.dp))) {
                AmbientBackground(theme = s.background, weatherCode = weather?.code, speed = s.motion)
                Column(Modifier.align(Alignment.CenterStart).padding(start = 28.dp)) {
                    Text(clock(rememberNow(10_000), cfg.tablet.use24h), style = HearthType.Clock.copy(fontSize = 64.sp, lineHeight = 68.sp, fontWeight = if (s.clockStyle == ClockStyle.THIN) FontWeight.Light else FontWeight.SemiBold))
                    Text(longDate(lang), style = HearthType.Title.copy(fontWeight = FontWeight.Normal))
                }
                Row(Modifier.align(Alignment.BottomEnd).padding(16.dp).glass(RoundedCornerShape(18.dp), HearthColors.Card).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(HearthColors.Mint); Spacer(Modifier.width(8.dp)); Text(tr("Kính trên nền này", "Glass on this light"), style = HearthType.Small.copy(color = HearthColors.Text))
                }
            }
            Spacer(Modifier.height(14.dp))
            // Each time of day as a still thumbnail; only the big preview moves, so this page stays light.
            Row(Modifier.fillMaxWidth().height(74.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                themes.forEach { (theme, name) ->
                    val on = s.background == theme
                    Box(
                        Modifier.weight(1f).fillMaxHeight().pressable({ set { it.copy(background = theme) } }, shape = RoundedCornerShape(16.dp))
                            .clip(RoundedCornerShape(16.dp)).border(if (on) 2.dp else 1.dp, if (on) HearthColors.Mint else HearthColors.Border2, RoundedCornerShape(16.dp)),
                    ) {
                        AmbientBackground(theme = theme, weatherCode = weather?.code, speed = 0f)
                        Text(name, style = HearthType.Tiny.copy(color = HearthColors.Text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium), modifier = Modifier.align(Alignment.BottomStart).padding(10.dp), maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Column(Modifier.weight(1.4f)) {
                    Text(tr("Chuyển động", "Motion"), style = HearthType.Label)
                    Spacer(Modifier.height(8.dp))
                    Segmented(listOf(0f to lang.t("Đứng yên", "Still"), 0.5f to lang.t("Chậm", "Slow"), 1f to lang.t("Vừa", "Normal"), 2f to lang.t("Nhanh", "Lively")), s.motion, { v -> set { it.copy(motion = v) } }, Modifier.fillMaxWidth(), fill = true)
                }
                Column(Modifier.weight(1f)) {
                    Text(tr("Kiểu đồng hồ", "Clock style"), style = HearthType.Label)
                    Spacer(Modifier.height(8.dp))
                    Segmented(listOf(ClockStyle.THIN to lang.t("Mảnh", "Thin"), ClockStyle.BOLD to lang.t("Đậm", "Bold")), s.clockStyle, { v -> set { it.copy(clockStyle = v) } }, Modifier.fillMaxWidth(), fill = true)
                }
            }
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("moon", tr("Màn hình chờ", "Rest screen")) { TextLink(tr("Xem ngay", "Show now"), { shell.resting = true }, icon = null) }
            Spacer(Modifier.height(6.dp))
            @Composable fun Item(title: String, sub: String?, on: Boolean, change: (IdleSettings, Boolean) -> IdleSettings) {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = HearthType.Label)
                        sub?.let { Text(it, style = HearthType.Tiny) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Toggle(on, { v -> set { change(it, v) } }, label = title)
                }
            }
            Item(tr("Lịch tháng", "Month calendar"), tr("Có chấm cho ngày có sự kiện", "Dots mark days with events"), s.showCalendar) { x, v -> x.copy(showCalendar = v) }
            Item(tr("Thời tiết và trong nhà", "Weather and indoors"), tr("Cảm giác, độ ẩm, AQI, cảm biến trong nhà", "Feels-like, humidity, AQI, indoor sensors"), s.showWeather) { x, v -> x.copy(showWeather = v) }
            Item(tr("Thông báo", "Notifications"), tr("Ba thông báo quan trọng nhất", "The three that matter most"), s.showAlerts) { x, v -> x.copy(showAlerts = v) }
            Item(tr("Thanh trạng thái", "Status strip"), tr("An ninh, Wi-Fi, Home Assistant, PC, pin", "Security, Wi-Fi, Home Assistant, PC, battery"), s.showStatus) { x, v -> x.copy(showStatus = v) }
            Item(tr("Âm lịch", "Lunar date"), null, s.showLunar) { x, v -> x.copy(showLunar = v) }
            Item(tr("Ban đêm chỉ hiện đồng hồ", "Clock only at night"), tr("Theo giờ Ban đêm của Độ sáng theo giờ, nền tối hơn", "Follows the night hours of the brightness schedule, darker"), s.nightMinimal) { x, v -> x.copy(nightMinimal = v) }
            Spacer(Modifier.weight(1f))
            Text(tr("Màn hình chờ dịch vài điểm ảnh mỗi phút để màn hình không bị lưu ảnh.", "The rest screen shifts a few pixels each minute so the panel doesn't burn in."), style = HearthType.Tiny)
        }
    }
}
