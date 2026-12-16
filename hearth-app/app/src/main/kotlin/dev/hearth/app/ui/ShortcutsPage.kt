package dev.hearth.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hearth.app.AppGraph
import dev.hearth.model.DeckKey
import dev.hearth.model.DeckKnob
import dev.hearth.model.KeyDeck
import dev.hearth.model.KeyDecks
import dev.hearth.model.PcState
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color

/** The shortcuts of the app in front on the PC. They change with it, unless a set was picked by hand. */
@Composable
fun PcShortcuts() {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val pc by g.pc.state.state()
    val cfg by g.config.config.state()
    val decks = remember(cfg.pc.keyDecks) { KeyDecks.all(cfg.pc.keyDecks) }
    var picked by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    val deck = decks.firstOrNull { it.id == picked } ?: KeyDecks.forProcess(decks, pc.foregroundProcess)
    val generic = deck.processes.isEmpty()
    fun name(d: KeyDeck) = d.name.ifEmpty { lang.t("Chung", "General") }

    /** Why a key of this set would not do what it says right now. The agent checks again, as this can be a moment behind. */
    fun why(): String? = pc.blocked(lang) ?: when {
        pc.foregroundLocked -> lang.t("${pc.foreground} đang chạy bằng quyền quản trị nên Windows chặn phím từ Hearth", "${pc.foreground} runs as administrator, so Windows blocks keys from Hearth")
        generic || deck.runsAs(pc.foregroundProcess) -> null
        pc.agentIsOld -> lang.t("Cập nhật Hearth Agent trên PC để dùng phím tắt theo app", "Update Hearth Agent on the PC to use shortcuts by app")
        else -> lang.t("${name(deck)} chưa ở phía trước trên PC, nên phím chưa được gửi", "${name(deck)} isn't in front on the PC, so the key wasn't sent")
    }
    fun press(combo: String) { why()?.let { ui.say(it, Tone.WARN) } ?: ui.run { g.pc.sendKeys(combo, deck.processes) } }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(deck, pc, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.width(270.dp)) {
                Text(if (generic && picked == null) pc.foreground ?: name(deck) else name(deck), style = HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    why() ?: when {
                        pc.agentIsOld -> tr("Agent trên PC là bản cũ, chưa báo app đang mở", "The agent on the PC is old and can't tell the open app")
                        generic && picked == null -> tr("Đang dùng bộ phím chung", "Using the general keys")
                        else -> tr("Đang mở trên PC", "In front on the PC").takeIf { !generic } ?: tr("Dùng được với mọi app", "Works with any app")
                    },
                    style = HearthType.Small.copy(color = if (why() == null) HearthColors.Muted else HearthColors.Amber), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(16.dp))
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(tr("Theo PC", "Follow the PC"), picked == null, { picked = null }, icon = "monitor")
                decks.forEach { d -> Chip(name(d), picked == d.id, { picked = d.id }, icon = Logos.or(d.name, d.icon)) }
            }
            Spacer(Modifier.width(12.dp))
            val process = pc.foregroundProcess
            if (generic && picked == null && process != null && !editing) {
                HButton(tr("Tạo bộ riêng", "Make a set"), {
                    val new = KeyDecks.newFor(process, pc.foreground ?: process.substringBeforeLast('.'), deck)
                    ui.save(g, lang.t("Đã tạo bộ phím cho ${new.name}", "Made a set for ${new.name}")) { it.copy(pc = it.pc.withDeck(new)) }
                    editing = true
                }, icon = "plus", compact = true)
                Spacer(Modifier.width(8.dp))
            }
            HButton(if (editing) tr("Xong", "Done") else tr("Sửa", "Edit"), { editing = !editing }, icon = if (editing) "check" else "pencil", style = if (editing) ButtonStyle.PRIMARY else ButtonStyle.TONAL, compact = true)
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
            val knob: @Composable (Int, Modifier) -> Unit = { i, m ->
                val k = deck.knobs[i]
                key(deck.id, i) {
                    KnobCard(k, editing, why() == null, m,
                            onTurn = { up, times, fast ->
                                val quick = if (up) k.fastUp else k.fastDown
                                val combo = if (fast && quick != null) quick else if (up) k.up else k.down
                                val no = why()
                                if (no == null) g.pc.turnKeys(combo, times, deck.processes)
                                no
                            },
                            onPress = { press(it) }, onEdit = { shell.editKnob(deck, i) })
                    }
            }
            if (deck.pads.isEmpty()) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                deck.knobs.indices.forEach { knob(it, Modifier.weight(1f, fill = false).heightIn(max = 170.dp).fillMaxWidth()) }
            } else key(deck.id) { PadCard(deck, Modifier.weight(1f).fillMaxHeight(), { why() }, { press(it) }) }
            Column(Modifier.weight(if (deck.pads.isEmpty()) 1.9f else 1.35f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (deck.pads.isNotEmpty()) deck.knobs.indices.chunked(2).forEach { row ->
                Row(Modifier.height(98.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { knob(it, Modifier.weight(1f).fillMaxHeight()) }
                }
            }
            val perRow = if (deck.pads.isEmpty()) 4 else 3
            HearthCard(Modifier.weight(1f).fillMaxWidth()) {
                key(deck.id) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        deck.groups.forEachIndexed { gi, group ->
                            if (group.keys.isEmpty() && !editing) return@forEachIndexed
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(group.label(lang), style = HearthType.Small)
                                // The last cell of a group adds one to it, while editing.
                                (group.keys.indices.toList<Int?>() + (if (editing) listOf<Int?>(null) else emptyList())).chunked(perRow).forEach { row ->
                                    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { ki ->
                                            val k = ki?.let { group.keys[it] }
                                            KeyTile(k, editing, Modifier.weight(1f).fillMaxHeight()) { if (editing || k == null) shell.editKey(deck, gi, ki) else press(k.combo) }
                                        }
                                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                        if (editing && cfg.pc.keyDecks.any { it.id == deck.id }) {
                            val own = !KeyDecks.isBuiltIn(deck.id)
                            HButton(if (own) tr("Xóa bộ phím này", "Delete this set") else tr("Về mặc định", "Back to the original"), {
                                val old = g.config.config.value.pc.keyDecks
                                ui.change(g, if (own) lang.t("Đã xóa bộ phím ${name(deck)}", "${name(deck)} set deleted") else lang.t("Đã về bộ phím mặc định", "Back to the original set"), undo = { c -> c.copy(pc = c.pc.copy(keyDecks = old)) }) { c -> c.copy(pc = c.pc.withoutDeck(deck.id)) }
                                editing = false
                            }, icon = if (own) "trash" else "rotate-ccw", style = ButtonStyle.GHOST)
                        }
                    }
                }
            }
            }
        }
    }
}

/** The app's real icon when it is the one in front, read from the PC. Otherwise the set's own. */
@Composable
private fun AppIcon(deck: KeyDeck, pc: PcState, size: Dp) {
    val g = LocalGraph.current
    val icons = remember { mutableStateMapOf<String, ImageBitmap>() }
    val process = pc.foregroundProcess?.takeIf { deck.processes.isEmpty() || deck.runsAs(it) }
    LaunchedEffect(process) {
        if (process != null && process !in icons) g.pc.foregroundIcon(process)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()?.let { icons[process] = it } }
    }
    val img = process?.let { icons[it] }
    if (img != null) Image(img, null, Modifier.size(size)) else IconBadge(Logos.or(deck.name.ifEmpty { pc.foreground.orEmpty() }, deck.icon), deck.tint.color(), size)
}

@Composable
private fun KeyTile(k: DeckKey?, editing: Boolean, m: Modifier, onClick: () -> Unit) {
    Row(
        m.heightIn(min = 60.dp).pressable(onClick, shape = HearthShapeSmall).clip(HearthShapeSmall).background(if (k == null) HearthColors.Bg else HearthColors.Card2)
            .border(1.dp, if (editing) HearthColors.Mint.copy(alpha = 0.4f) else HearthColors.Border2, HearthShapeSmall).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (k?.icon?.isEmpty() == true) Arrangement.Center else Arrangement.Start,
    ) {
        val lang = LocalLang.current
        if (k == null) { HIcon("plus", tint = HearthColors.Mint, size = 18.dp); Spacer(Modifier.width(10.dp)); Text(tr("Thêm phím", "Add a key"), style = HearthType.Label, maxLines = 1); return@Row }
        // Digits and percentages say enough by themselves.
        if (k.icon.isEmpty()) { Text(k.label(lang), style = HearthType.Title, maxLines = 1, overflow = TextOverflow.Ellipsis); return@Row }
        HIcon(k.icon, tint = HearthColors.Text, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(k.label(lang), style = HearthType.TileLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(k.combo, style = HearthType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val Notch = 18.dp

/** [onTurn] answers with the reason when nothing was sent. */
@Composable
private fun KnobCard(k: DeckKnob, editing: Boolean, ready: Boolean, m: Modifier, onTurn: (up: Boolean, times: Int, fast: Boolean) -> String?, onPress: (String) -> Unit, onEdit: () -> Unit) {
    val ui = LocalUi.current
    val lang = LocalLang.current
    val haptic = LocalHapticFeedback.current
    val turn by rememberUpdatedState(onTurn)
    var at by remember { mutableFloatStateOf(0f) }
    fun step(up: Boolean) { turn(up, 1, false)?.let { ui.say(it, Tone.WARN) } ?: haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    HearthCard(m, padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
        CardHeader(k.icon, k.label(lang)) {
            if (editing) IconButtonH("pencil", onEdit, size = 36.dp, bare = true, tint = HearthColors.Mint, contentDescription = tr("Sửa ${k.label(lang)}", "Edit ${k.label(lang)}"))
            else k.press?.let { p -> TextLink(k.pressLabel(lang).ifEmpty { p }, { onPress(p) }, icon = null) }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButtonH("minus", { step(false) }, contentDescription = "${k.label(lang)} −")
            Canvas(
                Modifier.weight(1f).fillMaxHeight().clip(HearthShapeTile).background(HearthColors.Bg).border(1.dp, HearthColors.Border2, HearthShapeTile)
                    .graphicsLayer { alpha = if (ready) 1f else 0.5f }
                    .pointerInput(Unit) {
                        val notch = Notch.toPx()
                        var left = 0f
                        var told = false
                        detectHorizontalDragGestures(onDragStart = { left = 0f; told = false }) { ch, d ->
                            ch.consume()
                            at += d; left += d
                            val n = (left / notch).toInt()
                            if (n == 0) return@detectHorizontalDragGestures
                            left -= n * notch
                            val ms = (ch.uptimeMillis - ch.previousUptimeMillis).coerceAtLeast(1)
                            val no = turn(n > 0, kotlin.math.abs(n), kotlin.math.abs(d) / density / ms > 1.2f)
                            if (no == null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) else if (!told) { told = true; ui.say(no, Tone.WARN) }
                        }
                    },
            ) {
                val notch = Notch.toPx()
                var x = (size.width / 2 + at).mod(notch)
                while (x < size.width) {
                    // Fades toward the ends, like the edge of a wheel.
                    val edge = 1f - kotlin.math.abs(x / size.width - 0.5f) * 2f
                    drawLine(HearthColors.Text.copy(alpha = 0.10f + 0.40f * edge), Offset(x, size.height * 0.32f), Offset(x, size.height * 0.68f), 2.dp.toPx())
                    x += notch
                }
                drawLine(HearthColors.Mint, Offset(size.width / 2, size.height * 0.18f), Offset(size.width / 2, size.height * 0.82f), 3.dp.toPx())
            }
            IconButtonH("plus", { step(true) }, contentDescription = "${k.label(lang)} +")
        }
    }
}

// ---------- Editing ----------

private val keyIcons = listOf(
    "keyboard", "play", "pause", "scissors", "copy", "clipboard", "undo-2", "redo-2", "plus", "minus", "trash", "x", "check", "search",
    "zoom-in", "mouse-pointer-2", "hand", "move", "crop", "brush", "eraser", "pencil", "pipette", "palette", "type", "bold", "layers", "blend",
    "wand-sparkles", "film", "audio-lines", "volume-2", "bookmark", "diamond", "link", "eye", "lock", "table", "presentation", "download", "upload", "settings",
)

private fun ShellState.editKey(deck: KeyDeck, group: Int, index: Int?) { sheet = SheetRequest(640.dp) { close -> KeyForm(deck, group, index, close) } }
private fun ShellState.editKnob(deck: KeyDeck, index: Int) { sheet = SheetRequest(640.dp) { close -> KnobForm(deck, index, close) } }

/** Applies a change to the set as it is now, so two changes after one another both stay. */
private fun Ui.saveDeck(g: AppGraph, deck: KeyDeck, done: String, edit: (KeyDeck) -> KeyDeck) =
    save(g, done) { c -> c.copy(pc = c.pc.withDeck(edit(KeyDecks.all(c.pc.keyDecks).firstOrNull { it.id == deck.id } ?: deck))) }

@Composable
private fun ComboField(label: String, value: String, onChange: (String) -> Unit, m: Modifier = Modifier, optional: Boolean = false) {
    val lang = LocalLang.current
    Field(label, value, { onChange(it.take(60)) }, m, hint = if (optional) tr("Không bắt buộc", "Optional") else "Ctrl+Shift+K", mono = true, error = {
        if (it.isBlank() || KeyDecks.canSend(it)) null else lang.t("Viết như Ctrl+Shift+K, F5, PageUp hoặc U U", "Write it like Ctrl+Shift+K, F5, PageUp or U U")
    })
}

@Composable
private fun ColumnScope.KeyForm(deck: KeyDeck, group: Int, index: Int?, close: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val old = index?.let { deck.groups[group].keys[it] }
    var name by remember { mutableStateOf(old?.label(lang).orEmpty()) }
    var combo by remember { mutableStateOf(old?.combo.orEmpty()) }
    var icon by remember { mutableStateOf(old?.icon ?: "keyboard") }
    Text(if (old == null) tr("Thêm phím tắt", "Add a shortcut") else tr("Sửa phím tắt", "Edit the shortcut"), style = HearthType.Title)
    Spacer(Modifier.height(14.dp))
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(tr("Tên", "Name"), name, { name = it.take(30) }, Modifier.weight(1f))
            ComboField(tr("Tổ hợp phím", "Keys"), combo, { combo = it }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Ctrl+", "Shift+", "Alt+", "Win+").forEach { k -> Chip(k.dropLast(1), false, { combo += k }, icon = "plus") } }
        Spacer(Modifier.height(14.dp))
        IconPicker(keyIcons, icon, { icon = if (icon == it) "" else it }, perRow = 10)
    }
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (old != null && index != null) HButton(tr("Xóa", "Delete"), {
            // Only this very key: the list may have moved since the form was opened.
            ui.saveDeck(g, deck, lang.t("Đã xóa phím ${old.label(lang)}", "${old.label(lang)} deleted")) { d -> if (d.groups.getOrNull(group)?.keys?.getOrNull(index) == old) d.withoutKey(group, index) else d }
            close()
        }, icon = "trash", style = ButtonStyle.GHOST)
        Spacer(Modifier.weight(1f))
        HButton(tr("Hủy", "Cancel"), close, style = ButtonStyle.GHOST)
        HButton(tr("Lưu", "Save"), {
            val n = name.trim()
            val new = if (old != null && n == old.label(lang)) old.copy(combo = combo.trim(), icon = icon) else DeckKey(n, n, combo.trim(), icon)
            ui.saveDeck(g, deck, lang.t("Đã lưu phím $n", "$n saved")) { it.withKey(group, index, new) }
            close()
        }, icon = "check", style = ButtonStyle.PRIMARY, enabled = name.isNotBlank() && KeyDecks.canSend(combo))
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ColumnScope.KnobForm(deck: KeyDeck, index: Int, close: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val old = deck.knobs[index]
    var name by remember { mutableStateOf(old.label(lang)) }
    var keys by remember { mutableStateOf(listOf(old.down, old.up, old.fastDown.orEmpty(), old.fastUp.orEmpty())) }
    fun set(i: Int): (String) -> Unit = { v -> keys = keys.mapIndexed { j, k -> if (i == j) v else k } }
    Text(tr("Sửa thanh trượt", "Edit the strip"), style = HearthType.Title)
    Text(tr("Mỗi nấc khi kéo là một lần bấm phím. Kéo nhanh thì dùng phím ở hàng dưới.", "Every notch is one press. Dragging quickly uses the keys in the lower row."), style = HearthType.Small, textAlign = TextAlign.Start)
    Spacer(Modifier.height(14.dp))
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Field(tr("Tên", "Name"), name, { name = it.take(30) })
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ComboField(tr("Kéo sang trái", "To the left"), keys[0], set(0), Modifier.weight(1f))
            ComboField(tr("Kéo sang phải", "To the right"), keys[1], set(1), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ComboField(tr("Trái, kéo nhanh", "Left, quickly"), keys[2], set(2), Modifier.weight(1f), optional = true)
            ComboField(tr("Phải, kéo nhanh", "Right, quickly"), keys[3], set(3), Modifier.weight(1f), optional = true)
        }
    }
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
        HButton(tr("Hủy", "Cancel"), close, style = ButtonStyle.GHOST)
        HButton(tr("Lưu", "Save"), {
            val n = name.trim()
            val same = n == old.label(lang)
            val k = keys.map { it.trim() }
            val new = old.copy(vi = if (same) old.vi else n, en = if (same) old.en else n, down = k[0], up = k[1], fastDown = k[2].ifEmpty { null }, fastUp = k[3].ifEmpty { null })
            ui.saveDeck(g, deck, lang.t("Đã lưu thanh $n", "$n saved")) { it.withKnob(index, new) }
            close()
        }, icon = "check", style = ButtonStyle.PRIMARY, enabled = name.isNotBlank() && keys.take(2).all { KeyDecks.canSend(it) } && keys.drop(2).all { it.isBlank() || KeyDecks.canSend(it) })
    }
    Spacer(Modifier.height(8.dp))
}
