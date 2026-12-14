package dev.hearth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hearth.data.BackupManager
import dev.hearth.domain.AddressChange
import dev.hearth.domain.ConnectionKind
import dev.hearth.domain.ConnectionPart
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.Toggle
import dev.hearth.ui.components.Tone
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthType
import kotlinx.coroutines.launch

/** What a backup file would change, before it does. Every new address starts switched off and stays out unless it is switched on here. */
@Composable
internal fun ColumnScope.ImportSheet(pv: BackupManager.Preview, close: () -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val ui = LocalUi.current
    var confirmed by remember(pv) { mutableStateOf(emptySet<AddressChange>()) }
    Text(tr("Nhập file sao lưu", "Import a backup"), style = HearthType.Title)
    Spacer(Modifier.height(10.dp))
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        pv.error?.let { StatusPill(it, Tone.BAD, icon = "circle-x") }
        pv.config?.let { x -> Text(tr("${x.rooms.size} phòng, ${x.devices.size} thiết bị, ${x.scenes.size} cảnh, ${x.automations.size} tự động, ${x.actions.size} nút", "${x.rooms.size} rooms, ${x.devices.size} devices, ${x.scenes.size} scenes, ${x.automations.size} automations, ${x.actions.size} buttons"), style = HearthType.Body) }
        if (pv.paused.isNotEmpty()) Text(
            tr("Sẽ tắt sẵn để bạn xem lại trước khi bật: ${pv.paused.joinToString(", ")}. Chúng tự gõ phím, mở app, mở link trên PC, chạy script hoặc chạy nút.", "Comes in switched off, for you to check first: ${pv.paused.joinToString(", ")}. They press keys, open apps or links on the PC, or run scripts or buttons by themselves."),
            style = HearthType.Small, color = HearthColors.Amber,
        )
        pv.issues.take(5).forEach { i -> Text(i.message, style = HearthType.Small, color = if (i.error) HearthColors.Rose else HearthColors.Amber) }
        if (pv.addresses.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(tr("Địa chỉ khác với hiện tại", "Addresses that differ from now"), style = HearthType.Label)
            Text(
                tr("Khóa đã lưu trên tablet sẽ được gửi tới những nơi này. Chỉ bật địa chỉ bạn nhận ra. Không bật thì kết nối giữ như hiện tại, còn nút và dịch vụ vẫn được nhập nhưng không kèm khóa.", "Keys stored on this tablet would be sent to these places. Switch on only the ones you recognise. The others are left out: connections stay as they are, buttons and services come in without their key."),
                style = HearthType.Small, color = HearthColors.Amber,
            )
            pv.addresses.forEach { a -> AddressRow(a, a in confirmed) { on -> confirmed = if (on) confirmed + a else confirmed - a } }
        }
    }
    Spacer(Modifier.height(18.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
        HButton(tr("Hủy", "Cancel"), close, style = ButtonStyle.GHOST)
        HButton(tr("Thay cấu hình hiện tại", "Replace current config"), {
            g.scope.launch {
                val left = pv.addresses.size - confirmed.size
                when {
                    !g.backup.import(pv, confirmed) -> ui.say(lang.t("Đã nhập nhưng chưa lưu được vào tablet", "Imported, but not saved to the tablet"), Tone.BAD)
                    left > 0 -> ui.say(lang.t("Đã nhập. $left địa chỉ chưa bật nên bị bỏ qua; nhập lại file để bật.", "Imported. $left addresses were left out; import the file again to switch them on."), Tone.WARN)
                    else -> ui.say(lang.t("Đã nhập cấu hình", "Imported"), Tone.GOOD)
                }
            }
            close()
        }, enabled = pv.canImport, style = ButtonStyle.DANGER)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun AddressRow(a: AddressChange, on: Boolean, set: (Boolean) -> Unit) {
    val none = tr("chưa có", "none")
    val title = when (a) {
        is AddressChange.Connection -> when (a.kind) {
            ConnectionKind.HOME_ASSISTANT -> "Home Assistant"
            ConnectionKind.AGENT -> tr("Agent trên PC", "PC agent")
            ConnectionKind.BLYNK -> "Blynk"
        }
        is AddressChange.KeysSentTo -> tr("Gửi khóa tới ${a.to}", "Send keys to ${a.to}")
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = HearthType.Label)
            when (a) {
                is AddressChange.Connection -> a.parts.forEach { p -> Text("${name(p.part)}: ${p.from.ifBlank { none }} → ${p.to.ifBlank { none }}", style = HearthType.Small) }
                is AddressChange.KeysSentTo -> a.uses.forEach { u ->
                    val from = u.from.joinToString(", ").ifEmpty { none }
                    Text(tr("${u.usedBy}: khóa \"${u.key}\" tới ${u.address}. Hiện gửi tới: $from", "${u.usedBy}: key \"${u.key}\" to ${u.address}. Now sent to: $from"), style = HearthType.Small)
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Toggle(on, set, label = title)
    }
}

@Composable
private fun name(p: ConnectionPart) = when (p) {
    ConnectionPart.URL -> tr("Địa chỉ", "Address")
    ConnectionPart.HOME_HOST -> tr("Mạng nhà", "Home network")
    ConnectionPart.TAILSCALE_HOST -> "Tailscale"
    ConnectionPart.PORT -> tr("Cổng", "Port")
    ConnectionPart.CERTIFICATE -> tr("Vân tay chứng chỉ", "Certificate fingerprint")
    ConnectionPart.KEY_NAME -> tr("Tên khóa", "Key name")
}
