package dev.hearth.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hearth.model.ActionAuth
import dev.hearth.model.ActionResult
import dev.hearth.model.Confirm
import dev.hearth.model.CustomAction
import dev.hearth.model.Health
import dev.hearth.model.HttpMethod
import dev.hearth.model.Link
import dev.hearth.model.Requirement
import dev.hearth.model.SecretRef
import dev.hearth.model.Tint
import dev.hearth.ui.components.ButtonStyle
import dev.hearth.ui.components.CardHeader
import dev.hearth.ui.components.Chip
import dev.hearth.ui.components.HButton
import dev.hearth.ui.components.HearthCard
import dev.hearth.ui.components.HearthPager
import dev.hearth.ui.components.IconBadge
import dev.hearth.ui.components.PageHeader
import dev.hearth.ui.components.Segmented
import dev.hearth.ui.components.StatusPill
import dev.hearth.ui.components.Tone
import dev.hearth.ui.components.pressable
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShape
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color
import kotlinx.coroutines.launch

@Composable
fun ActionsScreen() {
    var selected by remember { mutableStateOf<String?>(null) }
    HearthPager(
        listOf(tr("Nút", "Buttons"), tr("Sửa", "Editor")),
        header = { ind -> PageHeader(tr("Gọi webhook, API, n8n…", "Webhooks, APIs, n8n…"), tr("Nút tùy chỉnh", "Custom buttons"), Modifier.padding(bottom = 18.dp)) { ind() } },
    ) { p ->
        if (p == 0) ActionGrid { selected = it } else ActionEditor(selected) { selected = it }
    }
}

/** What stops an action from running right now, or null when it can run. */
@Composable
fun missingRequirement(a: CustomAction): String? {
    val g = LocalGraph.current
    val pc by g.pc.state.state()
    val net by g.network.state.state()
    return when {
        Requirement.INTERNET in a.requires && net.internet == Health.DOWN -> tr("Cần Internet", "Needs internet")
        Requirement.TAILSCALE in a.requires && net.tailscale != Link.CONNECTED -> tr("Cần Tailscale", "Needs Tailscale")
        Requirement.PC_ON in a.requires && !pc.isOn -> tr("Cần bật PC", "Needs the PC on")
        else -> null
    }
}

/** One custom action as a button, with its confirmation rule and requirements. Used here and on Home. */
@Composable
fun ActionButton(a: CustomAction, modifier: Modifier = Modifier, compact: Boolean = false) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    val blocked = missingRequirement(a)
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun fire() {
        busy = true
        scope.launch {
            val r = runCatching { g.actions.run(a) }.getOrElse { ActionResult(false, null, 0, it.message ?: "error", null) }
            busy = false
            ui.say(if (r.ok) a.successMessage else "${a.failMessage}${r.status?.let { " ($it)" } ?: ""}", if (r.ok) Tone.GOOD else Tone.BAD)
            g.alerts.log("${a.name}: ${if (r.ok) lang.t("thành công", "ok") else lang.t("lỗi", "failed")}", a.icon)
        }
    }
    val onClick = {
        when {
            blocked != null -> ui.say(blocked, Tone.WARN)
            busy -> Unit
            a.confirm == Confirm.NONE -> fire()
            else -> shell.ask(a.name, lang.t("Chạy nút này?", "Run this button?"), lang.t("Chạy", "Run"), hold = a.confirm == Confirm.HOLD_1S, danger = false) { fire() }
        }
    }
    val tint = a.tint.color()
    Box(
        modifier.pressable(onClick, shape = if (compact) HearthShapeSmall else HearthShape)
            .background(if (blocked != null) HearthColors.Card else HearthColors.Card2, if (compact) HearthShapeSmall else HearthShape)
            .padding(if (compact) 10.dp else 16.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            IconBadge(if (busy) "loader-circle" else a.icon, if (blocked != null) HearthColors.Faint else tint, if (compact) 32.dp else 44.dp, filled = busy)
            Column {
                Text(a.name, style = if (compact) HearthType.Small else HearthType.Title, maxLines = 2, color = if (blocked != null) HearthColors.Muted else HearthColors.Text)
                if (!compact) Text(blocked ?: "${a.method} · ${a.url.substringAfter("://").substringBefore('/')}", style = HearthType.Tiny, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ActionGrid(onEdit: (String) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val cfg by g.config.config.state()
    LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        items(cfg.actions, key = { it.id }) { a ->
            Box(Modifier.height(150.dp)) {
                ActionButton(a, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    dev.hearth.ui.components.IconButtonH("pencil", { onEdit(a.id) }, size = 36.dp, tint = HearthColors.Muted)
                }
            }
        }
        item {
            HearthCard(Modifier.height(150.dp), onClick = {
                val id = "action_" + System.currentTimeMillis()
                g.scope.launchUpdate(g) { it.copy(actions = it.actions + CustomAction(id, lang.t("Nút mới", "New button"), url = "https://")) }
                onEdit(id)
            }, background = HearthColors.Bg, borderColor = HearthColors.Border2) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(tr("+ Thêm nút", "+ Add button"), style = HearthType.Title, color = HearthColors.Mint)
                }
            }
        }
    }
}

@Composable
private fun ActionEditor(selectedId: String?, onSelect: (String) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val a = (selectedId?.let { cfg.action(it) } ?: cfg.actions.firstOrNull())
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        HearthCard(Modifier.width(240.dp).fillMaxHeight()) {
            CardHeader("list", tr("Danh sách", "List"))
            LazyColumn {
                items(cfg.actions, key = { it.id }) { x ->
                    Text(x.name, style = HearthType.Body, color = if (x.id == a?.id) HearthColors.Mint else HearthColors.Text,
                        modifier = Modifier.fillMaxWidth().pressable({ onSelect(x.id) }).padding(vertical = 10.dp, horizontal = 4.dp))
                }
            }
        }
        if (a == null) {
            Text(tr("Chưa có nút nào. Bấm “Thêm nút” ở trang trước.", "No buttons yet. Tap “Add button” on the previous page."), style = HearthType.Body)
            return@Row
        }
        fun save(n: CustomAction) = g.scope.launchUpdate(g) { c -> c.copy(actions = c.actions.map { if (it.id == n.id) n else it }) }
        HearthCard(Modifier.weight(1.3f).fillMaxHeight()) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Tên", "Name"), a.name, { save(a.copy(name = it)) }, Modifier.weight(1f), key = a.id)
                    Field(tr("Biểu tượng", "Icon"), a.icon, { save(a.copy(icon = it.trim())) }, Modifier.width(160.dp), hint = "zap", key = a.id)
                }
                Segmented(HttpMethod.entries.map { it to it.name }, a.method, { save(a.copy(method = it)) })
                Field("URL", a.url, { save(a.copy(url = it.trim())) }, mono = true, hint = "https://n8n.example/webhook/...", key = a.id)
                if (a.method != HttpMethod.GET) Field(tr("Nội dung (JSON)", "Body (JSON)"), a.body.orEmpty(), { save(a.copy(body = it.ifBlank { null })) }, lines = 3, mono = true, key = a.id)
                AuthEditor(a) { save(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Xác nhận", "Confirm"), style = HearthType.Label)
                    Segmented(listOf(Confirm.NONE to lang.t("Không", "None"), Confirm.ASK to lang.t("Hỏi", "Ask"), Confirm.HOLD_1S to lang.t("Giữ 1 giây", "Hold 1s")), a.confirm, { save(a.copy(confirm = it)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Chỉ chạy khi", "Only when"), style = HearthType.Label)
                    listOf(Requirement.PC_ON to lang.t("PC bật", "PC on"), Requirement.TAILSCALE to "Tailscale", Requirement.INTERNET to "Internet").forEach { (r, l) ->
                        Chip(l, r in a.requires, { save(a.copy(requires = if (r in a.requires) a.requires - r else a.requires + r)) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tint.entries.forEach { t -> Chip("", a.tint == t, { save(a.copy(tint = t)) }, icon = "circle-dot", color = t.color()) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field(tr("Báo khi thành công", "Success message"), a.successMessage, { save(a.copy(successMessage = it)) }, Modifier.weight(1f), key = a.id)
                    Field(tr("Báo khi lỗi", "Failure message"), a.failMessage, { save(a.copy(failMessage = it)) }, Modifier.weight(1f), key = a.id)
                }
                HButton(tr("Xóa nút", "Delete button"), {
                    shell.ask(lang.t("Xóa “${a.name}”?", "Delete “${a.name}”?"), lang.t("Không hoàn tác được.", "This can't be undone."), lang.t("Xóa", "Delete"), hold = false) {
                        g.scope.launchUpdate(g) { c -> c.copy(actions = c.actions.filterNot { it.id == a.id }) }
                    }
                }, icon = "trash", style = ButtonStyle.DANGER, compact = true)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
            HearthCard(Modifier.fillMaxWidth().weight(1f)) {
                CardHeader("terminal", tr("Lệnh curl tương đương", "Equivalent curl"))
                Spacer(Modifier.height(8.dp))
                Text(g.actions.curl(a), style = HearthType.Mono, color = HearthColors.Muted, modifier = Modifier.verticalScroll(rememberScrollState()))
                Text(tr("Khóa bí mật hiện dạng ***. Chúng chỉ nằm trong kho mã hóa của tablet.", "Secrets show as ***. They stay in the tablet's encrypted vault."), style = HearthType.Tiny)
            }
            HearthCard(Modifier.fillMaxWidth()) {
                CardHeader("play", tr("Thử ngay", "Try it"), HearthColors.Mint)
                Spacer(Modifier.height(8.dp))
                TestRun(a)
            }
        }
    }
}

@Composable
private fun TestRun(a: CustomAction) {
    val g = LocalGraph.current
    val scope = rememberCoroutineScope()
    var result by remember(a.id) { mutableStateOf<ActionResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        HButton(if (busy) tr("Đang gọi…", "Calling…") else tr("Gọi thử", "Send test"), {
            busy = true
            scope.launch { result = runCatching { g.actions.run(a) }.getOrElse { ActionResult(false, null, 0, it.message ?: "error", null) }; busy = false }
        }, icon = "send", enabled = !busy, compact = true)
        Spacer(Modifier.width(12.dp))
        result?.let { r -> StatusPill("${r.status ?: "—"} · ${r.durationMs} ms", if (r.ok) Tone.GOOD else Tone.BAD) }
    }
    result?.let { r ->
        Spacer(Modifier.height(8.dp))
        Text(r.message + (r.bodyPreview?.let { "\n" + it.take(300) } ?: ""), style = HearthType.Mono, color = HearthColors.Muted, maxLines = 6)
    }
}

@Composable
private fun AuthEditor(a: CustomAction, save: (CustomAction) -> Unit) {
    val g = LocalGraph.current
    val lang = LocalLang.current
    val kinds = listOf("none" to lang.t("Không", "None"), "bearer" to "Bearer", "basic" to "Basic", "header" to "Header")
    val kind = when (a.auth) { is ActionAuth.None -> "none"; is ActionAuth.Bearer -> "bearer"; is ActionAuth.Basic -> "basic"; is ActionAuth.ApiKeyHeader -> "header" }
    val ref = SecretRef("action_${a.id}")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Xác thực", "Auth"), style = HearthType.Label)
        Segmented(kinds, kind, { k ->
            save(a.copy(auth = when (k) {
                "bearer" -> ActionAuth.Bearer(ref)
                "basic" -> ActionAuth.Basic("", ref)
                "header" -> ActionAuth.ApiKeyHeader("X-API-Key", ref)
                else -> ActionAuth.None
            }))
        })
    }
    val auth = a.auth
    if (auth is ActionAuth.Basic) Field(tr("Tên đăng nhập", "User"), auth.user, { save(a.copy(auth = auth.copy(user = it))) }, key = a.id)
    if (auth is ActionAuth.ApiKeyHeader) Field(tr("Tên header", "Header name"), auth.header, { save(a.copy(auth = auth.copy(header = it))) }, key = a.id)
    if (auth !is ActionAuth.None) {
        val secretName = when (auth) { is ActionAuth.Bearer -> auth.secret.name; is ActionAuth.Basic -> auth.secret.name; is ActionAuth.ApiKeyHeader -> auth.secret.name; else -> ref.name }
        SecretField(secretName, tr("Khóa bí mật", "Secret"))
    }
}

/** Write-only box for a vault secret: shows whether one is saved, never shows the value back. */
@Composable
fun SecretField(name: String, label: String, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    var saved by remember(name) { mutableStateOf(g.vault.get(name) != null) }
    var text by remember(name) { mutableStateOf("") }
    Row(modifier, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(label + if (saved) lang.t(" · đã lưu", " · saved") else "", text, { text = it }, Modifier.weight(1f), secret = true, hint = if (saved) "••••••••" else lang.t("Dán vào đây", "Paste here"))
        HButton(tr("Lưu", "Save"), {
            if (text.isNotBlank()) { g.vault.put(name, text.trim()); text = ""; saved = true; ui.say(lang.t("Đã lưu vào kho mã hóa", "Saved to the vault"), Tone.GOOD) }
        }, compact = true, enabled = text.isNotBlank())
        if (saved) HButton(tr("Xóa", "Remove"), { g.vault.remove(name); saved = false }, compact = true, style = ButtonStyle.GHOST)
    }
}
