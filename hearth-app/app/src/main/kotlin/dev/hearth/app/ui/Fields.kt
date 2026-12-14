package dev.hearth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import dev.hearth.domain.SaveState
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.pressable
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.theme.HearthDims
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthType

/** A labelled single or multi line text box in the Hearth style. */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    secret: Boolean = false,
    number: Boolean = false,
    lines: Int = 1,
    mono: Boolean = false,
    /** When set, the box keeps its own text (reset when the key changes) so slow saves never move the cursor. */
    key: Any? = null,
    /** True when typing here saves by itself. The field then says whether it has. */
    autosave: Boolean = key != null,
    /** Why the text can't be used as it stands, or null when it can. */
    error: (String) -> String? = { null },
) {
    val saves = LocalGraph.current.saves
    val state by saves.state.state()
    // Only the field that was just typed in speaks up, and it goes quiet again after a while.
    var touched by remember(key) { mutableIntStateOf(0) }
    LaunchedEffect(touched) { if (touched > 0) { delay(6_000); touched = 0 } }
    var local by remember(key) { mutableStateOf(value) }
    val shown = if (key != null) local else value
    val problem = error(shown)
    val change: (String) -> Unit = { local = it; touched++; onChange(it) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = HearthType.Small.copy(color = HearthColors.Text.copy(alpha = 0.8f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (autosave && touched > 0 && problem == null) SaveMark(state)
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).background(HearthColors.Card2, HearthShapeSmall)
                .border(1.dp, if (problem != null) HearthColors.Rose.copy(alpha = 0.7f) else HearthColors.Border2, HearthShapeSmall).padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = if (lines == 1) Alignment.CenterStart else Alignment.TopStart,
        ) {
            val style = (if (mono) HearthType.Mono else HearthType.Body).copy(color = HearthColors.Text)
            if (shown.isEmpty() && hint != null) Text(hint, style = style.copy(color = HearthColors.Faint))
            BasicTextField(
                shown, change, Modifier.fillMaxWidth(),
                textStyle = style, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else lines + 4,
                cursorBrush = SolidColor(HearthColors.Mint),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = when { secret -> KeyboardType.Password; number -> KeyboardType.Number; else -> KeyboardType.Text }),
            )
        }
        if (problem != null) { Spacer(Modifier.height(6.dp)); Text(problem, style = HearthType.Tiny.copy(color = HearthColors.Rose)) }
    }
}

/** Fades the last lines while there is more to scroll to, so a list never looks cut off. */
fun Modifier.fadeEnd(scroll: ScrollState): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    if (scroll.canScrollForward) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - 24.dp.toPx(), size.height), blendMode = BlendMode.DstIn)
}

/** A tiny "Saving" or "Saved" with its icon, for beside a field. */
@Composable
internal fun SaveMark(state: SaveState) {
    val (icon, text, color) = saveLook(state) ?: return
    Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        HIcon(icon, tint = color, size = 13.dp)
        Spacer(Modifier.width(5.dp))
        Text(text, style = HearthType.Tiny.copy(color = color), maxLines = 1)
    }
}

@Composable
private fun saveLook(state: SaveState): Triple<String, String, Color>? = when (state) {
    SaveState.Idle -> null
    SaveState.Saving -> Triple("loader-circle", tr("Đang lưu…", "Saving…"), HearthColors.Muted)
    is SaveState.Saved -> Triple("check", tr("Đã lưu", "Saved"), HearthColors.Mint)
    is SaveState.Failed -> Triple("triangle-alert", tr("Chưa lưu được", "Not saved"), HearthColors.Rose)
}

/**
 * The page's own answer to "is this saved?". Says up front that changes save by themselves, then "Saving", then "Saved" with the time.
 * After a failed write it stays red until a tap has saved it.
 */
@Composable
fun SaveBadge(modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    val state by g.saves.state.state()
    val waiting = LocalShell.current.drafts.isNotEmpty()
    val look = if (waiting && state !is SaveState.Failed) Triple("circle-dot", tr("Có mục chưa lưu", "Something isn't saved"), HearthColors.Amber) else saveLook(state)
    val fresh = rememberNow(5_000) - ((state as? SaveState.Saved)?.atMs ?: 0) < 8_000
    val quiet = !waiting && (look == null || (state is SaveState.Saved && !fresh))
    val color = if (quiet) HearthColors.Muted else look!!.third
    Row(
        modifier.height(HearthDims.Touch).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .then(if (state is SaveState.Failed) Modifier.pressable({ g.scope.launch { g.saves.retry() } }, shape = CircleShape) else Modifier)
            .clip(CircleShape).background(if (quiet) Color.Transparent else color.copy(alpha = 0.13f)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HIcon(look?.first ?: "refresh-cw", tint = color, size = 16.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            if (waiting && state !is SaveState.Failed) look!!.second
            else when (val s = state) {
                SaveState.Idle -> tr("Tự động lưu", "Saves by itself")
                is SaveState.Saved -> tr("Đã lưu lúc ${clock(s.atMs, cfg.tablet.use24h)}", "Saved at ${clock(s.atMs, cfg.tablet.use24h)}")
                is SaveState.Failed -> tr("Chưa lưu được, chạm để thử lại", "Not saved, tap to retry")
                SaveState.Saving -> look!!.second
            },
            style = HearthType.Small.copy(color = color, fontWeight = if (quiet) null else FontWeight.Medium), maxLines = 1,
        )
    }
}

/**
 * The bottom of a form that only saves when told to: what state it is in, a way out, and Save.
 * Save stays off until something is different, and closing with changes asks first.
 */
@Composable
fun SaveBar(
    dirty: Boolean, valid: Boolean, saveLabel: String, onSave: () -> Unit, onCancel: () -> Unit, isNew: Boolean = false, problem: String? = null, icon: String = "check",
    /** This form was opened from another one in the same sheet, and that one has changes as well. */
    keep: Boolean = false,
) {
    val shell = LocalShell.current
    val unsaved = dirty || isNew
    SideEffect { shell.sheetDirty = dirty || keep }
    DisposableEffect(Unit) { onDispose { shell.sheetDirty = false } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val (mark, text, color) = when {
            unsaved && !valid && problem != null -> Triple("circle-alert", problem, HearthColors.Amber)
            unsaved -> Triple("circle-dot", if (isNew) tr("Chưa lưu", "Not saved yet") else tr("Có thay đổi chưa lưu", "Unsaved changes"), HearthColors.Amber)
            else -> Triple(null, tr("Chưa có gì thay đổi", "No changes"), HearthColors.Muted)
        }
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            if (mark != null) { HIcon(mark, tint = color, size = 16.dp); Spacer(Modifier.width(8.dp)) }
            Text(text, style = HearthType.Small.copy(color = color), maxLines = 2)
        }
        HButton(if (dirty) tr("Bỏ thay đổi", "Discard") else tr("Đóng", "Close"), onCancel, style = ButtonStyle.GHOST)
        HButton(saveLabel, onSave, icon = icon, style = ButtonStyle.PRIMARY, enabled = valid && unsaved)
    }
}
