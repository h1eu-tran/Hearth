package dev.hearth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.dp
import dev.hearth.model.Health
import dev.hearth.model.Link
import dev.hearth.model.SpeedProgress
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.CardHeader
import dev.hearth.ui.components.Dot
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.HearthCard
import dev.hearth.ui.components.HearthPager
import dev.hearth.ui.components.Meter
import dev.hearth.ui.components.PageHeader
import dev.hearth.ui.components.Ring
import dev.hearth.ui.components.Sparkline
import dev.hearth.ui.components.Stat
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.Tone
import dev.hearth.ui.components.UptimeBar
import dev.hearth.ui.components.color
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthType
import kotlinx.coroutines.launch

@Composable
fun NetworkScreen() {
    HearthPager(
        listOf(tr("Tình trạng", "Status"), tr("Dịch vụ & giám sát", "Services & monitors"), tr("Thiết bị", "Devices")),
        header = { ind -> PageHeader(tr("Mạng nhà và Tailscale", "Home network and Tailscale"), tr("Mạng", "Network"), Modifier.padding(bottom = 18.dp)) { ind() } },
    ) { p ->
        when (p) {
            0 -> NetStatus()
            1 -> NetServices()
            else -> NetDevices()
        }
    }
}

@Composable
private fun NetStatus() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val ui = LocalUi.current
    val net by g.network.state.state()
    val home by g.home.link.state()
    val pc by g.pc.state.state()
    val scope = rememberCoroutineScope()
    var speed by remember { mutableStateOf<SpeedProgress?>(null) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1.2f).fillMaxHeight(), hero = net.internet == Health.UP) {
            CardHeader("globe", tr("Internet", "Internet"), net.internet.let { healthTone(it).color() }) {
                StatusPill(healthLabel(net.internet, lang), healthTone(net.internet))
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Stat(net.latencyMs?.let { "$it ms" } ?: "—", tr("Độ trễ", "Latency"))
                Stat(net.wifiName ?: "—", tr("Wi-Fi", "Wi-Fi"), big = false)
                Stat(if (net.atHome) tr("Ở nhà", "Home") else tr("Ra ngoài", "Away"), tr("Vị trí tablet", "Tablet is"), big = false)
            }
            Spacer(Modifier.height(14.dp))
            Sparkline(net.latencyHistory.map { it.toFloat() }, Modifier.fillMaxWidth().height(70.dp), color = HearthColors.Sky, min = 0f)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HButton(tr("Kiểm tra lại", "Check now"), { ui.run(lang.t("Đã kiểm tra", "Checked")) { g.network.checkNow(); Result.success(Unit) } }, icon = "refresh-cw", style = ButtonStyle.TONAL)
                net.publicIp?.let { Text(tr("IP công khai $it", "Public IP $it"), style = HearthType.Small, modifier = Modifier.align(Alignment.CenterVertically)) }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
            HearthCard(Modifier.fillMaxWidth().weight(1f)) {
                CardHeader("gauge", tr("Tốc độ", "Speed test"), HearthColors.Mint)
                Spacer(Modifier.height(10.dp))
                val s = speed
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    val (mbps, frac, label) = when (s) {
                        is SpeedProgress.Running -> Triple(s.mbps, s.fraction, s.phase)
                        is SpeedProgress.Done -> Triple(s.result.downMbps, 1f, lang.t("Tải xuống", "Download"))
                        else -> Triple(net.lastSpeed?.downMbps ?: 0.0, if (net.lastSpeed != null) 1f else 0f, lang.t("Lần đo trước", "Last test"))
                    }
                    Ring(frac, "%.0f".format(mbps), "Mbps", size = 110.dp, color = HearthColors.Mint)
                    Column {
                        Text(label, style = HearthType.Body)
                        val r = (s as? SpeedProgress.Done)?.result ?: net.lastSpeed
                        r?.upMbps?.let { Text(tr("Tải lên %.0f Mbps".format(it), "Upload %.0f Mbps".format(it)), style = HearthType.Small) }
                        r?.pingMs?.let { Text("Ping $it ms", style = HearthType.Small) }
                        if (s is SpeedProgress.Failed) Text(s.message, style = HearthType.Small, color = HearthColors.Rose)
                    }
                }
                Spacer(Modifier.weight(1f))
                HButton(if (speed is SpeedProgress.Running) tr("Đang đo…", "Testing…") else tr("Đo tốc độ", "Run test"), {
                    if (speed !is SpeedProgress.Running) scope.launch { g.network.speedTest().collect { speed = it } }
                }, icon = "gauge", enabled = speed !is SpeedProgress.Running)
            }
            HearthCard(Modifier.fillMaxWidth().weight(1f)) {
                CardHeader("network", tr("Kết nối", "Links"))
                Spacer(Modifier.height(8.dp))
                LinkRow("shield", "Tailscale", net.tailscale)
                LinkRow("house", tr("Home Assistant (Oracle Cloud)", "Home Assistant (Oracle Cloud)"), home)
                LinkRow("monitor", tr("Agent trên PC", "PC agent"), pc.agent, pc.route.name.lowercase().takeIf { pc.agent == Link.CONNECTED })
            }
        }
    }
}

@Composable
private fun LinkRow(icon: String, name: String, link: Link, extra: String? = null) {
    val lang = LocalLang.current
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        HIcon(icon, tint = HearthColors.Muted, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(name, style = HearthType.Body, modifier = Modifier.weight(1f))
        extra?.let { Text(it, style = HearthType.Tiny); Spacer(Modifier.width(8.dp)) }
        StatusPill(link.label(lang), link.tone())
    }
}

@Composable
private fun NetServices() {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val net by g.network.state.state()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("server", tr("Dịch vụ", "Services"))
            Spacer(Modifier.height(8.dp))
            if (cfg.services.isEmpty()) Text(tr("Chưa thêm dịch vụ nào (AdGuard, Jellyfin, n8n…).", "No services yet (AdGuard, Jellyfin, n8n…)."), style = HearthType.Small)
            LazyColumn {
                items(cfg.services, key = { it.id }) { s ->
                    val st = net.services[s.id]
                    val h = st?.health ?: Health.UNKNOWN
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        HIcon(s.icon, tint = healthTone(h).color(), size = 20.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = HearthType.Body)
                            Text(st?.detail ?: s.url, style = HearthType.Tiny, maxLines = 1)
                        }
                        st?.latencyMs?.let { Text("$it ms", style = HearthType.Small); Spacer(Modifier.width(10.dp)) }
                        Dot(healthTone(h).color(), 10.dp)
                    }
                }
            }
        }
        HearthCard(Modifier.weight(1.3f).fillMaxHeight()) {
            CardHeader("activity", tr("Giám sát", "Monitors"), HearthColors.Mint)
            Spacer(Modifier.height(8.dp))
            if (cfg.monitors.isEmpty()) Text(tr("Chưa có giám sát nào.", "No monitors yet."), style = HearthType.Small)
            LazyColumn {
                items(cfg.monitors, key = { it.id }) { m ->
                    val st = net.monitors[m.id]
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.name, style = HearthType.Body, modifier = Modifier.weight(1f))
                            st?.uptimePercent?.let { Text("%.1f%%".format(it), style = HearthType.Small); Spacer(Modifier.width(10.dp)) }
                            StatusPill(healthLabel(st?.health ?: Health.UNKNOWN, lang), healthTone(st?.health ?: Health.UNKNOWN))
                        }
                        Spacer(Modifier.height(6.dp))
                        UptimeBar(st?.history.orEmpty(), Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun NetDevices() {
    val g = LocalGraph.current
    val net by g.network.state.state()
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("shield", tr("Máy trong Tailscale", "Tailscale devices"))
            Spacer(Modifier.height(8.dp))
            if (net.peers.isEmpty()) Text(tr("Danh sách hiện khi agent trên PC đã ghép nối.", "Shows once the PC agent is paired."), style = HearthType.Small)
            LazyColumn {
                items(net.peers, key = { it.ip }) { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(if (p.online) Tone.GOOD.color() else HearthColors.Faint, 10.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name + if (p.self) tr(" (PC này)", " (this PC)") else "", style = HearthType.Body)
                            Text(listOfNotNull(p.ip, p.os, p.lastSeen).joinToString(" · "), style = HearthType.Tiny)
                        }
                    }
                }
            }
        }
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("router", tr("Máy trong mạng nhà", "On the home network"))
            Spacer(Modifier.height(8.dp))
            if (net.lan.isEmpty()) Text(tr("Chưa có dữ liệu.", "Nothing yet."), style = HearthType.Small)
            LazyColumn {
                items(net.lan, key = { it.ip }) { d ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(if (d.online) Tone.GOOD.color() else HearthColors.Faint, 10.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.name, style = HearthType.Body)
                            Text(listOfNotNull(d.ip, d.mac).joinToString(" · "), style = HearthType.Tiny)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Meter(net.lan.count { it.online }.toFloat() / net.lan.size.coerceAtLeast(1), Modifier.fillMaxWidth())
        }
    }
}
