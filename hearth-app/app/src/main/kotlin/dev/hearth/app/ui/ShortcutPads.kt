package dev.hearth.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.hearth.model.DeckPad
import dev.hearth.model.KeyDeck
import dev.hearth.model.PadKind
import dev.hearth.model.PadSpot
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthShapeTile
import dev.hearth.ui.theme.HearthType
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln

private const val RULER_START = "ruler start"
private const val RULER_END = "ruler end"

/** The large area of an app where dragging on the tablet does the dragging on the PC. */
@Composable
internal fun PadCard(deck: KeyDeck, m: Modifier, why: () -> String?, onPress: (String) -> Unit) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    val pc by g.pc.state.state()
    var which by remember { mutableIntStateOf(0) }
    val pad = deck.pads.getOrElse(which) { deck.pads[0] }
    fun pinned(what: String) = cfg.pc.padSpots[cfg.pc.spotKey(deck.id, what, pc.foregroundSize)]
    val canvasPin = "canvas $which"
    val start = pinned(RULER_START)
    val end = pinned(RULER_END)
    HearthCard(m, padding = PaddingValues(14.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            if (deck.pads.size > 1) Segmented(deck.pads.indices.map { it to deck.pads[it].label(lang) }, which, { which = it })
            else { HIcon(pad.icon, tint = HearthColors.Muted, size = 17.dp); Spacer(Modifier.width(10.dp)); Text(pad.label(lang), style = HearthType.Title, maxLines = 1) }
            Spacer(Modifier.weight(1f))
            pad.fit?.let { TextLink(tr("Vừa khung", "Fit"), { onPress(it) }, icon = "maximize-2") }
            if (pad.kind == PadKind.CANVAS) IconButtonH("pin", { shell.pin(deck, canvasPin) }, size = 40.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Ghim chỗ kéo", "Pin the place to drag"))
        }
        Spacer(Modifier.height(10.dp))
        TouchPad(pad, pinned(canvasPin) ?: PadSpot(pad.x, pad.y), deck.processes, why, Modifier.weight(1f).fillMaxWidth())
        if (pad.kind == PadKind.TIMELINE) {
            Spacer(Modifier.height(12.dp))
            if (start != null && end != null) Ruler(start, end, deck.processes, why) { shell.pin(deck, RULER_START, RULER_END) }
            else Row(
                Modifier.fillMaxWidth().height(96.dp).pressable({ shell.pin(deck, RULER_START, RULER_END) }, shape = HearthShapeTile).clip(HearthShapeTile)
                    .background(HearthColors.Mint.copy(alpha = 0.08f)).border(1.dp, HearthColors.Mint.copy(alpha = 0.3f), HearthShapeTile).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HIcon("pin", tint = HearthColors.Mint, size = 22.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(tr("Ghim thước timeline", "Pin the time ruler"), style = HearthType.TileLabel)
                    Text(tr("Làm một lần, rồi chạm đâu playhead nhảy tới đó", "Once. Then the playhead jumps to where you touch"), style = HearthType.Tiny, maxLines = 2)
                }
            }
        }
    }
}

/** One finger moves the playhead or the canvas, two fingers zoom. */
@Composable
private fun TouchPad(pad: DeckPad, spot: PadSpot, apps: List<String>, why: () -> String?, m: Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val haptic = LocalHapticFeedback.current
    val canvas = pad.kind == PadKind.CANVAS
    val blocked by rememberUpdatedState(why)
    val at by rememberUpdatedState(spot)
    var moved by remember(pad) { mutableStateOf(Offset.Zero) }
    var zoom by remember(pad) { mutableFloatStateOf(1f) }
    val ready = why() == null
    val says = if (canvas) tr("Một ngón kéo, hai ngón zoom", "One finger moves, two zoom") else tr("Một ngón dời playhead, hai ngón zoom", "One finger moves the playhead, two zoom")
    Box(m.clip(HearthShapeTile).background(HearthColors.Bg).border(1.dp, HearthColors.Border2, HearthShapeTile)) {
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = pad.vi }.pointerInput(pad) {
                val notch = 14.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    blocked()?.let { no ->
                        ui.say(no, Tone.WARN)
                        do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                        return@awaitEachGesture
                    }
                    var dragging = false
                    var pinching = false
                    var left = 0f
                    var span = 0f
                    var spread = 0f
                    try {
                        while (true) {
                            // Also when the finger rests: the PC lets go if it hears nothing.
                            val e = withTimeoutOrNull(500) { awaitPointerEvent() }
                            if (e == null) { if (dragging && canvas) g.pc.padDrag(0f, 0f); continue }
                            val on = e.changes.filter { it.pressed }
                            val first = on.firstOrNull()
                            val d = first?.positionChange() ?: Offset.Zero
                            e.changes.forEach { it.consume() }
                            if (first == null) break
                            if (on.size > 1) {
                                if (dragging) { dragging = false; if (canvas) g.pc.padRelease() }
                                val now = (on[0].position - on[1].position).getDistance().coerceAtLeast(1f)
                                if (!pinching) { pinching = true; span = now; continue }
                                spread += ln(now / span)
                                span = now
                                val n = (spread / 0.09f).toInt()
                                if (n != 0) {
                                    spread -= n * 0.09f
                                    zoom = (zoom * if (n > 0) 1.08f else 0.925f).coerceIn(0.5f, 2f)
                                    g.pc.turnKeys(if (n > 0) pad.zoomIn else pad.zoomOut, abs(n), apps, if (canvas) at else null)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                continue
                            }
                            // The finger left over from a pinch does nothing.
                            if (pinching) continue
                            if (!dragging) {
                                // A tap, or the first finger of two, must not take the PC's mouse.
                                if ((first.position - down.position).getDistance() < viewConfiguration.touchSlop) continue
                                dragging = true
                                if (canvas) g.pc.padHold(at, pad.hold, pad.button, true, apps)
                            }
                            moved += d
                            if (canvas) { if (d != Offset.Zero) g.pc.padDrag(d.x * 1.5f, d.y * 1.5f); continue }
                            left += d.x
                            val n = (left / notch).toInt()
                            if (n == 0) continue
                            left -= n * notch
                            val fast = abs(d.x) / density / (first.uptimeMillis - first.previousUptimeMillis).coerceAtLeast(1) > 1.2f
                            val quick = if (n > 0) pad.fastRight else pad.fastLeft
                            g.pc.turnKeys(quick?.takeIf { fast } ?: if (n > 0) pad.right else pad.left, abs(n), apps)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    } finally {
                        if (dragging && canvas) g.pc.padRelease()
                    }
                }
            },
        ) {
            val ink = HearthColors.Text.copy(alpha = if (ready) 1f else 0.4f)
            if (canvas) {
                val gap = 34.dp.toPx() * zoom
                var y = (size.height / 2 + moved.y).mod(gap)
                while (y < size.height) {
                    var x = (size.width / 2 + moved.x).mod(gap)
                    while (x < size.width) { drawCircle(ink.copy(alpha = ink.alpha * 0.22f), 1.6.dp.toPx(), Offset(x, y)); x += gap }
                    y += gap
                }
            } else {
                val gap = 14.dp.toPx()
                val from = size.width / 2 + moved.x
                var i = -(from / gap).toInt()
                while (from + i * gap < size.width) {
                    val x = from + i * gap
                    val big = i.mod(5) == 0
                    val edge = 1f - abs(x / size.width - 0.5f) * 1.6f
                    val half = size.height * if (big) 0.20f else 0.10f
                    drawLine(ink.copy(alpha = ink.alpha * (if (big) 0.5f else 0.28f) * edge.coerceAtLeast(0f)), Offset(x, size.height * 0.42f - half), Offset(x, size.height * 0.42f + half), 2.dp.toPx())
                    i++
                }
                drawLine(HearthColors.Mint, Offset(size.width / 2, size.height * 0.10f), Offset(size.width / 2, size.height * 0.74f), 3.dp.toPx())
            }
        }
        Text(says, Modifier.align(Alignment.BottomCenter).padding(12.dp), style = HearthType.Small, textAlign = TextAlign.Center)
    }
}

/** The time ruler of the PC: the playhead goes to where the finger is, and follows it. */
@Composable
private fun Ruler(start: PadSpot, end: PadSpot, apps: List<String>, why: () -> String?, onPin: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val blocked by rememberUpdatedState(why)
    var finger by remember { mutableFloatStateOf(-1f) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Kéo playhead", "Drag the playhead"), Modifier.weight(1f), style = HearthType.Small)
            TextLink(tr("Ghim lại", "Pin again"), onPin, icon = null)
        }
        Canvas(
            Modifier.fillMaxWidth().height(72.dp).semantics { contentDescription = "Kéo playhead" }.clip(HearthShapeTile).background(HearthColors.Bg).border(1.dp, HearthColors.Border2, HearthShapeTile)
                .pointerInput(start, end) {
                    fun spot(x: Float): PadSpot {
                        val f = (x / size.width).coerceIn(0f, 1f)
                        finger = f
                        return PadSpot(start.x + (end.x - start.x) * f, start.y + (end.y - start.y) * f)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val no = blocked()
                        if (no != null) ui.say(no, Tone.WARN) else g.pc.padHold(spot(down.position.x), null, "left", false, apps)
                        try {
                            while (true) {
                                val e = withTimeoutOrNull(500) { awaitPointerEvent() }
                                if (e == null) { if (no == null) g.pc.padDrag(0f, 0f); continue }
                                val c = e.changes.firstOrNull { it.id == down.id }
                                val still = c == null || c.positionChange() == Offset.Zero
                                e.changes.forEach { it.consume() }
                                if (c == null || !c.pressed) break
                                if (no == null && !still) g.pc.padDragTo(spot(c.position.x))
                            }
                        } finally {
                            if (no == null) g.pc.padRelease()
                        }
                    }
                },
        ) {
            for (i in 1 until 40) {
                val x = size.width * i / 40
                drawLine(HearthColors.Text.copy(alpha = if (i % 5 == 0) 0.4f else 0.18f), Offset(x, 0f), Offset(x, size.height * if (i % 5 == 0) 0.42f else 0.24f), 2.dp.toPx())
            }
            if (finger >= 0) drawLine(HearthColors.Mint, Offset(size.width * finger, 0f), Offset(size.width * finger, size.height), 3.dp.toPx())
        }
    }
}

private fun ShellState.pin(deck: KeyDeck, vararg what: String) { sheet = SheetRequest(620.dp) { close -> PinForm(deck, what.toList(), close) } }

/** Asks for the PC's mouse to be put at each place in turn, and remembers where it is. */
@Composable
private fun ColumnScope.PinForm(deck: KeyDeck, what: List<String>, close: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val pc by g.pc.state.state()
    var got by remember { mutableStateOf(listOf<PadSpot>()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val ruler = what.size > 1
    Text(if (ruler) tr("Ghim thước timeline", "Pin the time ruler") else tr("Ghim chỗ kéo", "Pin the place to drag"), style = HearthType.Title)
    Spacer(Modifier.height(8.dp))
    Text(
        when {
            !ruler -> tr("Trên PC, để chuột ở giữa vùng hình trong ${deck.name}, rồi bấm Ghim.", "On the PC, put the mouse in the middle of the picture in ${deck.name}, then tap Pin.")
            got.isEmpty() -> tr("Bước 1/2. Trên PC, để chuột lên đầu trái của thước thời gian (dải số giờ phía trên các track), rồi bấm Ghim.", "Step 1 of 2. On the PC, put the mouse on the left end of the time ruler (the strip of times above the tracks), then tap Pin.")
            else -> tr("Bước 2/2. Đưa chuột tới đầu phải của thước, cùng độ cao, rồi bấm Ghim.", "Step 2 of 2. Move the mouse to the right end of the ruler, at the same height, then tap Pin.")
        },
        style = HearthType.Body,
    )
    Spacer(Modifier.height(10.dp))
    Text(problem ?: tr("Dời hoặc đổi cỡ các khung trong ${deck.name} thì ghim lại.", "Pin again after moving or resizing the panels in ${deck.name}."), style = HearthType.Small.copy(color = if (problem == null) HearthColors.Muted else HearthColors.Amber))
    Spacer(Modifier.height(18.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
        HButton(tr("Hủy", "Cancel"), close, style = ButtonStyle.GHOST)
        HButton(tr("Ghim", "Pin"), {
            busy = true
            scope.launch {
                val r = g.pc.pointer()
                busy = false
                val (process, spot) = r.getOrElse { problem = it.message ?: lang.t("Chưa đọc được vị trí chuột", "Couldn't read the mouse's place"); return@launch }
                val first = got.firstOrNull()
                problem = when {
                    !deck.runsAs(process) -> lang.t("Đang ở app khác. Bấm vào ${deck.name} trên PC trước.", "Another app is in front. Click ${deck.name} on the PC first.")
                    first != null && spot.x - first.x < 0.08f -> lang.t("Hai đầu quá gần nhau. Đưa chuột sang đầu phải của thước.", "The two ends are too close. Move the mouse to the right end.")
                    first != null && abs(spot.y - first.y) > 0.03f -> lang.t("Hai đầu chưa cùng độ cao. Đặt chuột lại trên thước.", "The two ends aren't at the same height. Put the mouse on the ruler again.")
                    else -> null
                }
                if (problem != null) return@launch
                got = got + spot
                if (got.size < what.size) return@launch
                val spots = what.zip(got)
                val size = pc.foregroundSize
                ui.save(g, lang.t("Đã ghim", "Pinned")) { c -> c.copy(pc = c.pc.copy(padSpots = c.pc.padSpots + spots.associate { (k, v) -> c.pc.spotKey(deck.id, k, size) to v })) }
                close()
            }
        }, icon = "pin", style = ButtonStyle.PRIMARY, enabled = !busy)
    }
    Spacer(Modifier.height(8.dp))
}
