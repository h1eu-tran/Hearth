package dev.hearth.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hearth.model.AudioDevicePref
import dev.hearth.model.PcAudioDevice
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.IconButtonH
import dev.hearth.ui.components.ListRow
import dev.hearth.ui.components.TextLink
import dev.hearth.ui.components.Toggle
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthType
import androidx.compose.material3.Text

fun ShellState.audioDevices() { sheet = SheetRequest(560.dp) { close -> AudioSheet(close) } }

/** Where the PC's sound goes. One tap switches; the pencil gives a device a name of its own or hides it. */
@Composable
private fun ColumnScope.AudioSheet(close: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val pc by g.pc.state.state()
    var editing by remember { mutableStateOf<PcAudioDevice?>(null) }
    var showHidden by remember { mutableStateOf(false) }
    editing?.let { d -> AudioDeviceForm(d) { editing = null }; return }

    Text(tr("Thiết bị âm thanh", "Sound device"), style = HearthType.Title)
    Text(tr("Chạm để chuyển tiếng của PC sang thiết bị đó.", "Tap one to send the PC's sound there."), style = HearthType.Small)
    Spacer(Modifier.height(12.dp))
    val all = pc.audio.devices
    // The one in use always shows, or the list would not say where the sound is now.
    val hidden = all.filter { cfg.pc.audioPref(it.id)?.hidden == true && it.id != pc.audio.deviceId }
    Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
        if (all.isEmpty()) Text(pc.blocked(lang) ?: tr("PC không có thiết bị âm thanh nào đang bật.", "The PC has no sound device turned on."), style = HearthType.Small)
        (if (showHidden) all else all - hidden.toSet()).forEach { d ->
            val name = cfg.pc.audioName(d.id, d.name)
            val used = d.id == pc.audio.deviceId
            val sub = listOfNotNull(tr("Đang dùng", "In use").takeIf { used }, tr("Đã ẩn", "Hidden").takeIf { cfg.pc.audioPref(d.id)?.hidden == true }, d.name.takeIf { it != name })
            ListRow(name, sub.joinToString(" · ").ifEmpty { null }, icon = "speaker", tint = if (used) HearthColors.Mint else null, onClick = {
                if (!used) ui.run(lang.t("Đã chuyển tiếng sang $name", "Sound now goes to $name")) { g.pc.setAudioDevice(d.id) }
                close()
            }) {
                IconButtonH("pencil", { editing = d }, size = 40.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Sửa $name", "Edit $name"))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (hidden.isNotEmpty()) TextLink(if (showHidden) tr("Giấu thiết bị đã ẩn", "Leave out hidden ones") else tr("Hiện ${hidden.size} thiết bị đã ẩn", "Show ${hidden.size} hidden"), { showHidden = !showHidden }, icon = if (showHidden) "eye-off" else "eye")
        Spacer(Modifier.weight(1f))
        HButton(tr("Đóng", "Close"), close, style = ButtonStyle.GHOST)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ColumnScope.AudioDeviceForm(d: PcAudioDevice, done: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val old = remember(d.id) { g.config.config.value.pc.audioPref(d.id) }
    var label by remember(d.id) { mutableStateOf(old?.label.orEmpty()) }
    var shown by remember(d.id) { mutableStateOf(old?.hidden != true) }
    Text(tr("Sửa thiết bị âm thanh", "Edit the sound device"), style = HearthType.Title)
    Text(tr("Tên trong Windows: ${d.name}", "Name in Windows: ${d.name}"), style = HearthType.Small)
    Spacer(Modifier.height(16.dp))
    Field(tr("Tên dễ nhớ", "Your name for it"), label, { label = it.take(40) }, hint = d.name)
    Spacer(Modifier.height(14.dp))
    ListRow(tr("Hiện trong danh sách", "Show in the list"), tr("Tắt đi nếu bạn không dùng thiết bị này.", "Turn off if you don't use this device.")) { Toggle(shown, { shown = it }) }
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
        HButton(tr("Quay lại", "Back"), done, style = ButtonStyle.GHOST)
        HButton(tr("Lưu", "Save"), {
            ui.save(g, lang.t("Đã lưu thiết bị âm thanh", "Sound device saved")) { it.copy(pc = it.pc.withAudio(AudioDevicePref(d.id, label.trim(), !shown))) }
            done()
        }, icon = "check", style = ButtonStyle.PRIMARY)
    }
    Spacer(Modifier.height(8.dp))
}
