package dev.hearth.app.ui

import dev.hearth.ui.components.rememberCardListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.model.Health
import dev.hearth.model.Link
import dev.hearth.model.Route
import dev.hearth.model.SpeedProgress
import dev.hearth.model.liveServices
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import kotlinx.coroutines.launch

@Composable
fun NetworkScreen() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    HearthPager(
        listOf(tr("Tình trạng", "Status"), tr("Thiết bị và giám sát", "Devices and monitors")),
        state = rememberSectionPager(Section.NETWORK, 2), prevLabel = tr("Trang trước", "Previous page"), nextLabel = tr("Trang sau", "Next page"),
        end = { HButton(tr("Kiểm tra lại", "Check now"), { ui.run(lang.t("Đã kiểm tra lại", "Checked")) { g.network.checkNow(); Result.success(Unit) } }, icon = "refresh-cw", compact = true, style = ButtonStyle.GHOST) },
    ) { p -> if (p == 0) NetStatus() else NetDevices() }
}

@Composable
private fun NetStatus() {
    val gap = Arrangement.spacedBy(HearthDims.Gap)
    Column(Modifier.fillMaxSize(), verticalArrangement = gap) {
        Row(Modifier.height(190.dp).fillMaxWidth(), horizontalArrangement = gap) {
            val m = Modifier.weight(1f).fillMaxHeight()
            InternetCard(m)
            LatencyCard(m)
            SpeedCard(m)
            TailscaleCard(m)
        }
        ServicesCard(Modifier.weight(1f).fillMaxWidth())
    }
}

private val pad = PaddingValues(HearthDims.PadSmall)

@Composable
private fun InternetCard(m: Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val net by g.network.state.state()
    HearthCard(m, padding = pad) {
        CardHeader("globe", "Internet")
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(healthTone(net.internet).color(), 10.dp); Spacer(Modifier.width(10.dp))
            Text(healthLabel(net.internet, lang), style = HearthType.Big)
        }
        Spacer(Modifier.weight(1f))
        Text(net.wifiName?.let { tr("Wi-Fi $it", "Wi-Fi $it") } ?: if (net.atHome) tr("Tablet đang ở nhà", "Tablet is at home") else tr("Tablet ở ngoài mạng nhà", "Tablet is away from home"), style = HearthType.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(net.publicIp?.let { tr("IP công khai $it", "Public IP $it") } ?: tr("Kiểm tra liên tục", "Checked continuously"), style = HearthType.Small, maxLines = 1)
    }
}

@Composable
private fun LatencyCard(m: Modifier) {
    val g = LocalGraph.current
    val net by g.network.state.state()
    HearthCard(m, padding = pad) {
        CardHeader("activity", tr("Độ trễ", "Latency"))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(net.latencyMs?.toString() ?: "–", style = HearthType.Big)
            if (net.latencyMs != null) Text("ms", style = HearthType.Small, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
        }
        Spacer(Modifier.height(8.dp))
        Sparkline(net.latencyHistory.map { it.toFloat() }, Modifier.fillMaxWidth().weight(1f), min = 0f, max = maxOf(40f, net.latencyHistory.maxOrNull()?.toFloat() ?: 0f))
    }
}

@Composable
private fun SpeedCard(m: Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val net by g.network.state.state()
    val scope = rememberCoroutineScope()
    var test by remember { mutableStateOf<SpeedProgress?>(null) }
    val running = test as? SpeedProgress.Running
    val last = (test as? SpeedProgress.Done)?.result ?: net.lastSpeed
    HearthCard(m, padding = pad) {
        CardHeader("gauge", tr("Tốc độ", "Speed"))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text((running?.mbps ?: last?.downMbps)?.let { "%.0f".format(it) } ?: "–", style = HearthType.Big)
            Text("Mbps", style = HearthType.Small, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
        }
        Text(
            when {
                running != null -> if (running.phase == "up") tr("Đang đo tải lên…", "Measuring upload…") else tr("Đang đo tải xuống…", "Measuring download…")
                test is SpeedProgress.Failed -> (test as SpeedProgress.Failed).message
                last != null -> last.upMbps?.let { lang.t("Tải lên %.0f, đo %s".format(it, ago(last.atMs, lang)), "Upload %.0f, tested %s".format(it, ago(last.atMs, lang))) } ?: ago(last.atMs, lang)
                else -> tr("Chưa đo lần nào", "Not tested yet")
            },
            style = HearthType.Small.copy(color = if (test is SpeedProgress.Failed) HearthColors.Rose else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        if (running != null) { Meter(running.fraction); Spacer(Modifier.height(20.dp)) }
        else HButton(if (last == null) tr("Đo tốc độ", "Test speed") else tr("Đo lại", "Test again"), { scope.launch { runCatching { g.network.speedTest().collect { test = it } }.onFailure { test = SpeedProgress.Failed(friendlyError(it, lang)) } } }, Modifier.fillMaxWidth(), icon = "gauge", compact = true)
    }
}

@Composable
private fun TailscaleCard(m: Modifier) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val net by g.network.state.state()
    HearthCard(m, padding = pad) {
        CardHeader(Logos.or("Tailscale", "shield"), "Tailscale")
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(net.tailscale.tone().color(), 10.dp); Spacer(Modifier.width(10.dp))
            Text(net.tailscale.label(lang), style = HearthType.Big, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f))
        val on = net.peers.count { it.online }
        Text(
            if (net.tailscale != Link.CONNECTED) tr("Mở app Tailscale trên tablet này để bật.", "Open the Tailscale app on this tablet to turn it on.")
            else if (net.peers.isEmpty()) tr("Danh sách máy lấy từ agent trên PC.", "The device list comes from the PC agent.")
            else tr("$on trên ${net.peers.size} máy đang online", "$on of ${net.peers.size} devices online"),
            style = HearthType.Small, maxLines = 2,
        )
    }
}

private data class Line(val name: String, val icon: String, val detail: String, val tone: Tone, val latency: Int?, val state: String, val onClick: (() -> Unit)?)

@Composable
private fun ServicesCard(m: Modifier) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val net by g.network.state.state()
    val home by g.home.link.state()
    val pc by g.pc.state.state()
    val setUp = { shell.open(Section.TABLET, TABLET_CONNECTIONS_PAGE) }
    // The two links the app itself needs come first, then the services. Anything broken rises to the top.
    val core = buildList {
        if (cfg.services.none { it.kind == dev.hearth.model.ServiceKind.HOME_ASSISTANT }) add(Line("Home Assistant", Logos.or("Home Assistant", "house"), tr("Điều khiển thiết bị trong nhà", "Controls the devices at home"), home.tone(), null, home.label(lang), setUp))
        add(Line(tr("Agent trên PC", "PC agent"), "monitor", when (pc.route) { Route.LAN -> tr("Qua mạng nhà", "Over the home network"); Route.TAILSCALE -> tr("Qua Tailscale", "Over Tailscale"); Route.NONE -> tr("Điều khiển và đọc số liệu PC", "Controls the PC and reads its stats") }, pc.agent.tone(), null, pc.agent.label(lang), setUp))
    }
    val services = cfg.liveServices().map { s ->
        val st = net.services[s.id]
        val h = st?.health ?: Health.UNKNOWN
        Line(s.name, Logos.or(s.name, s.icon), st?.detail ?: s.url.substringAfter("://"), healthTone(h), st?.latencyMs?.takeIf { h != Health.DOWN }, healthLabel(h, lang), null)
    }
    val lines = (core + services).sortedBy { when (it.tone) { Tone.BAD -> 0; Tone.WARN -> 1; else -> 2 } }
    val bad = lines.count { it.tone == Tone.BAD }
    HearthCard(m) {
        CardHeader("server", tr("Kết nối và dịch vụ", "Links and services")) {
            Text(if (bad == 0) tr("Tất cả đang chạy", "Everything is running") else tr("$bad cần xem lại", "$bad need a look"), style = HearthType.Small.copy(color = if (bad == 0) HearthColors.Muted else HearthColors.Rose))
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.weight(1f), state = rememberCardListState()) {
            items(lines.chunked(2)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                    row.forEach { l ->
                        Column(Modifier.weight(1f)) {
                            ListRow(l.name, l.detail, Modifier.height(72.dp), icon = l.icon, tint = if (l.tone == Tone.BAD) HearthColors.Rose else null, onClick = l.onClick) {
                                l.latency?.let { Text("$it ms", style = HearthType.Small) }
                                StatusPill(l.state, l.tone)
                            }
                            Divider()
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (cfg.services.isEmpty()) Text(tr("Chưa có dịch vụ nào. Thêm vào mục services trong file sao lưu rồi nhập lại.", "No services yet. Add them under services in a backup file, then import it."), style = HearthType.Small)
    }
}

@Composable
private fun NetDevices() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val net by g.network.state.state()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f)) {
            CardHeader("shield", tr("Máy trong Tailscale", "Tailscale devices"))
            Spacer(Modifier.height(8.dp))
            if (net.peers.isEmpty()) Text(tr("Danh sách hiện sau khi ghép nối agent trên PC.", "The list shows once the PC agent is paired."), style = HearthType.Small)
            LazyColumn(state = rememberCardListState()) {
                items(net.peers.sortedByDescending { it.online }, key = { it.ip }) { p ->
                    ListRow(p.name, p.ip, dot = if (p.online) HearthColors.Mint else HearthColors.Border2) {
                        Text(if (p.self) tr("Máy này", "This one") else if (p.online) "Online" else p.lastSeen ?: "Offline", style = HearthType.Tiny)
                    }
                }
            }
        }
        if (net.lan.isNotEmpty()) HearthCard(Modifier.weight(1f)) {
            CardHeader("router", tr("Máy trong mạng nhà", "On the home network"))
            Spacer(Modifier.height(8.dp))
            LazyColumn(state = rememberCardListState()) {
                items(net.lan.sortedByDescending { it.online }, key = { it.ip }) { d ->
                    ListRow(d.name, d.ip, dot = if (d.online) HearthColors.Mint else HearthColors.Border2) { Text(if (d.online) "Online" else "Offline", style = HearthType.Tiny) }
                }
            }
        }
        HearthCard(Modifier.weight(1.15f)) {
            CardHeader("activity", tr("Trang web đang theo dõi", "Watched websites"))
            Spacer(Modifier.height(14.dp))
            if (cfg.monitors.isEmpty()) Text(tr("Chưa theo dõi trang nào. Thêm vào mục monitors trong file sao lưu rồi nhập lại.", "Nothing watched yet. Add entries under monitors in a backup file, then import it."), style = HearthType.Small)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(26.dp), state = rememberCardListState()) {
                items(cfg.monitors, key = { it.id }) { mo ->
                    val st = net.monitors[mo.id]
                    val h = st?.health ?: Health.UNKNOWN
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(mo.name, style = HearthType.Label, maxLines = 1)
                                Text(mo.url.substringAfter("://").substringBefore('/'), style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            StatusPill(healthLabel(h, lang), healthTone(h))
                        }
                        Spacer(Modifier.height(12.dp))
                        UptimeBar(st?.history.orEmpty(), Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Row {
                            Text(st?.uptimePercent?.let { tr("%.1f%% hoạt động".format(it), "%.1f%% up".format(it)) } ?: tr("Chưa đủ dữ liệu", "Not enough data yet"), style = HearthType.Tiny, modifier = Modifier.weight(1f))
                            st?.latencyMs?.let { Text("$it ms", style = HearthType.Tiny) }
                        }
                    }
                }
            }
        }
    }
}
