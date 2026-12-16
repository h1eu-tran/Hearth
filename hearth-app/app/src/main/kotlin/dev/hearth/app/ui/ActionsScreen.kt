package dev.hearth.app.ui

import dev.hearth.domain.Backup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hearth.model.ActionAuth
import dev.hearth.model.ActionResult
import dev.hearth.model.Confirm
import dev.hearth.model.CustomAction
import dev.hearth.model.HttpMethod
import dev.hearth.model.Requirement
import dev.hearth.model.SecretRef
import dev.hearth.model.Tint
import dev.hearth.ui.components.*
import dev.hearth.ui.icons.HIcon
import dev.hearth.ui.icons.Logos
import dev.hearth.ui.theme.HearthColors
import dev.hearth.ui.theme.HearthDims
import dev.hearth.ui.theme.HearthShape
import dev.hearth.ui.theme.HearthShapeSmall
import dev.hearth.ui.theme.HearthType
import dev.hearth.ui.theme.color
import kotlinx.coroutines.launch

private const val PER_PAGE = 8

/** Starting points for a new button. Addresses are placeholders to replace. */
private data class Template(val vi: String, val en: String, val icon: String, val tint: Tint, val action: (String) -> CustomAction)

private val json = mapOf("Content-Type" to "application/json")
private val templates = listOf(
    Template("Webhook n8n", "n8n webhook", "logo:n8n", Tint.SKY) { CustomAction(it, "Webhook n8n", "logo:n8n", Tint.SKY, HttpMethod.POST, "https://n8n.example/webhook/my-flow", json, body = "{ \"source\": \"hearth\" }", requires = setOf(Requirement.INTERNET)) },
    Template("Home Assistant", "Home Assistant", "logo:home assistant", Tint.SKY) { CustomAction(it, "Home Assistant", "logo:home assistant", Tint.SKY, HttpMethod.POST, "http://homeassistant.local:8123/api/services/light/toggle", json, ActionAuth.Bearer(SecretRef("action_$it")), "{ \"entity_id\": \"light.desk_lamp\" }") },
    Template("Khởi động lại Docker", "Restart Docker", "logo:docker", Tint.AMBER) { CustomAction(it, "Khởi động lại container", "logo:docker", Tint.AMBER, HttpMethod.POST, "http://portainer.example:9000/api/endpoints/1/docker/containers/NAME/restart", emptyMap(), ActionAuth.ApiKeyHeader("X-API-Key", SecretRef("action_$it")), confirm = Confirm.HOLD_1S, requires = setOf(Requirement.TAILSCALE)) },
    Template("Gọi API đơn giản", "Simple GET", "globe", Tint.MINT) { CustomAction(it, "Gọi API", "globe", Tint.MINT, HttpMethod.GET, "https://example.com/api/status") },
)

@Composable
fun ActionsScreen() {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val cfg by g.config.config.state()
    val chunks = cfg.actions.chunked(PER_PAGE).ifEmpty { listOf(emptyList()) }
    // Buttons are edited in a sheet over their grid, so the section is only ever the buttons themselves.
    HearthPager(
        chunks.indices.map { if (it == 0) tr("Nút bấm", "Buttons") else tr("Nút bấm ${it + 1}", "Buttons ${it + 1}") },
        state = rememberSectionPager(Section.ACTIONS, chunks.size), prevLabel = tr("Trang trước", "Previous page"), nextLabel = tr("Trang sau", "Next page"),
    ) { p -> ActionGrid(chunks[p], { id -> g.config.config.value.action(id)?.let { shell.editAction(it, isNew = false) } }, { shell.editAction(it, isNew = true) }) }
}

/** Opens a button in the editor sheet. A new one is only added when it is saved, so leaving never leaves a half-made button behind. */
fun ShellState.editAction(a: CustomAction, isNew: Boolean) {
    actionId = a.id
    sheet = SheetRequest(1180.dp) { close -> ActionEditor(a, isNew, close) }
}

@Composable
private fun ActionGrid(list: List<CustomAction>, onEdit: (String) -> Unit, onCreate: (CustomAction) -> Unit) {
    val lang = LocalLang.current
    fun newId() = "action_" + System.currentTimeMillis()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(HearthDims.Gap)) {
        FitGrid(list + null, Modifier.weight(1f).fillMaxWidth(), if (list.size > 5) 220.dp else 280.dp, 130.dp, 220.dp, maxCols = 4, gap = HearthDims.Gap, all = true) { a, m ->
            if (a != null) ActionTile(a, m) { onEdit(a.id) }
            else Column(
                m.pressable({ onCreate(CustomAction(newId(), lang.t("Nút mới", "New button"), url = "https://", successMessage = lang.t("Đã chạy xong", "Done"), failMessage = lang.t("Không chạy được", "Failed"))) }).clip(HearthShape).border(1.dp, HearthColors.Border2, HearthShape),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                IconBadge("plus", HearthColors.Mint, 44.dp)
                Spacer(Modifier.height(10.dp))
                Text(tr("Nút mới", "New button"), style = HearthType.Label)
            }
        }
        HearthCard(Modifier.fillMaxWidth(), padding = PaddingValues(HearthDims.PadSmall)) {
            CardHeader("copy", tr("Bắt đầu từ mẫu", "Start from a template"))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(HearthDims.TileGap)) {
                templates.forEach { t -> RowTile(t.icon, lang.t(t.vi, t.en), Modifier.weight(1f).height(56.dp), tint = t.tint.color()) { onCreate(t.action(newId())) } }
            }
        }
    }
}

@Composable
private fun ActionTile(a: CustomAction, m: Modifier, onEdit: () -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    g.pc.state.state().value; g.network.state.state().value
    val blocked = missingRequirement(a, g, lang)
    var busy by remember(a.id) { mutableStateOf(false) }
    HearthCard(m, onClick = { if (!busy) shell.runAction(ui, g, lang, a) { busy = it } }, padding = PaddingValues(HearthDims.PadSmall)) {
        Row(verticalAlignment = Alignment.Top) {
            IconBadge(if (busy) "loader-circle" else Logos.or(a.name, a.icon), if (blocked != null) null else a.tint.color(), 44.dp, active = busy)
            Spacer(Modifier.weight(1f))
            IconButtonH("pencil", onEdit, Modifier.offset(x = 8.dp, y = (-6).dp), bare = true, tint = HearthColors.Muted, contentDescription = tr("Sửa ${a.name}", "Edit ${a.name}"))
        }
        Spacer(Modifier.weight(1f))
        Text(a.name, style = HearthType.Title.copy(color = if (blocked != null) HearthColors.Muted else HearthColors.Text), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (busy) tr("Đang gọi…", "Calling…") else blocked ?: a.host, style = HearthType.Tiny.copy(color = if (blocked != null) HearthColors.Amber else HearthColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            when (a.confirm) { Confirm.NONE -> null; Confirm.ASK -> tr("Hỏi trước", "Asks first"); Confirm.HOLD_1S -> tr("Giữ 1 giây", "Hold 1 s") }?.let {
                HIcon("circle-alert", tint = HearthColors.Muted, size = 14.dp)
                Spacer(Modifier.width(5.dp)); Text(it, style = HearthType.Tiny)
            }
        }
    }
}

// ---------- Editor ----------

private val actionIcons = listOf("zap", "send", "upload", "download", "rotate-ccw", "refresh-cw", "workflow", "box", "shield", "shield-off", "house", "globe", "bell-ring", "server", "logo:home assistant", "logo:n8n", "logo:docker")

/** The whole button in one sheet: how it looks, what it sends, a test, and Save. Nothing is kept until Save. */
@Composable
private fun ColumnScope.ActionEditor(initial: CustomAction, isNew: Boolean, close: () -> Unit) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    var a by remember { mutableStateOf(initial) }
    fun edit(f: (CustomAction) -> CustomAction) { a = f(a) }
    val validUrl = Regex("^https?://[^/\\s]+").containsMatchIn(a.url)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (isNew) tr("Nút mới", "New button") else tr("Sửa ${initial.name}", "Edit ${initial.name}"), style = HearthType.Title, modifier = Modifier.weight(1f))
        if (!isNew) HButton(tr("Xóa nút", "Delete"), {
            close()
            val at = g.config.config.value.actions.indexOfFirst { it.id == initial.id }
            ui.change(g, lang.t("Đã xóa ${initial.name}", "${initial.name} deleted"), undo = { c -> c.copy(actions = c.actions.putBack(initial, at)) }) { c -> c.copy(actions = c.actions.filterNot { it.id == initial.id }) }
        }, icon = "trash", style = ButtonStyle.DANGER, compact = true)
    }
    Spacer(Modifier.height(14.dp))
    val gap = Arrangement.spacedBy(HearthDims.Gap)
    Row(Modifier.fillMaxWidth().weight(1f, fill = false).height(540.dp), horizontalArrangement = gap) {
        HearthCard(Modifier.weight(1f).fillMaxHeight()) {
            CardHeader("palette", tr("Nút", "Button"))
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Field(tr("Tên", "Name"), a.name, { v -> edit { it.copy(name = v) } }, key = a.id)
                Label(tr("Biểu tượng", "Icon"))
                IconPicker(actionIcons, a.icon, { v -> edit { it.copy(icon = v) } })
                Label(tr("Màu", "Colour"))
                TintPicker(a.tint) { v -> edit { it.copy(tint = v) } }
                Label(tr("Trước khi chạy", "Before it runs"))
                Segmented(listOf(Confirm.NONE to tr("Chạy ngay", "Just run"), Confirm.ASK to tr("Hỏi", "Ask"), Confirm.HOLD_1S to tr("Giữ 1 giây", "Hold 1 s")), a.confirm, { v -> edit { it.copy(confirm = v) } }, Modifier.fillMaxWidth(), fill = true)
                Label(tr("Chỉ chạy khi có", "Only runs with"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Requirement.PC_ON to lang.t("PC bật", "PC on"), Requirement.TAILSCALE to "Tailscale", Requirement.INTERNET to "Internet").forEach { (r, l) ->
                        Chip(l, r in a.requires, { edit { it.copy(requires = if (r in it.requires) it.requires - r else it.requires + r) } })
                    }
                }
            }
        }
        HearthCard(Modifier.weight(1.25f).fillMaxHeight()) {
            CardHeader("send", tr("Yêu cầu gửi đi", "Request"))
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Segmented(HttpMethod.entries.map { it to it.name }, a.method, { v -> edit { it.copy(method = v) } }, Modifier.fillMaxWidth(), fill = true)
                Field(tr("Địa chỉ", "Address"), a.url, { v -> edit { it.copy(url = v.trim()) } }, mono = true, hint = "https://n8n.example/webhook/…", key = a.id)
                Field(tr("Header, mỗi dòng một cái", "Headers, one per line"), a.headers.entries.joinToString("\n") { "${it.key}: ${it.value}" }, { v -> edit { it.copy(headers = parseHeaders(v)) } }, lines = 2, mono = true, hint = "Content-Type: application/json", key = a.id, error = { t -> t.lines().firstOrNull { it.isNotBlank() && (it.indexOf(':') < 1) }?.let { lang.t("Dòng “${it.take(24)}” chưa lưu. Viết dạng Tên: giá trị", "“${it.take(24)}” isn't saved. Write it as Name: value") } })
                if (a.method != HttpMethod.GET) Field(tr("Nội dung", "Body"), a.body.orEmpty(), { v -> edit { it.copy(body = v.ifBlank { null }) } }, lines = 4, mono = true, hint = "{ }", key = a.id)
                AuthEditor(a, ::edit)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = gap) { TestCard(a); ResultCard(a, ::edit) }
    }
    Spacer(Modifier.height(14.dp))
    SaveBar(
        dirty = a != initial, valid = validUrl && a.name.isNotBlank(),
        saveLabel = if (isNew) lang.t("Thêm nút", "Add button") else lang.t("Lưu", "Save"), isNew = isNew,
        problem = if (a.name.isBlank()) lang.t("Đặt tên cho nút", "Give the button a name") else lang.t("Điền địa chỉ, bắt đầu bằng https://", "Fill in the address, starting with https://"),
        onCancel = close,
        onSave = {
            val saved = a
            // Where it will sit, counted before the save lands, so the page always exists once it does.
            val slot = g.config.config.value.actions.count { it.id != saved.id }
            ui.save(g, if (isNew) lang.t("Đã thêm ${saved.name}", "${saved.name} added") else lang.t("Đã lưu ${saved.name}", "${saved.name} saved")) { c ->
                when {
                    isNew -> c.copy(actions = c.actions + saved)
                    c.action(saved.id) == null -> null
                    else -> c.copy(actions = c.actions.map { if (it.id == saved.id) saved else it })
                }
            }
            // A new button lands on the last page: show it there.
            if (isNew) shell.pages[Section.ACTIONS] = slot / PER_PAGE
            close()
        },
    )
}

@Composable
private fun Label(text: String) = Text(text, style = HearthType.Label, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))

private fun parseHeaders(text: String): Map<String, String> =
    text.lines().mapNotNull { l -> l.split(':', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { it[0].trim() to it[1].trim() } }.toMap()

@Composable
private fun ColumnScope.TestCard(a: CustomAction) {
    val g = LocalGraph.current
    val shell = LocalShell.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var result by remember(a.id) { mutableStateOf<ActionResult?>(null) }
    var busy by remember(a.id) { mutableStateOf(false) }
    val curl = g.actions.curl(a)
    HearthCard(Modifier.weight(1f).fillMaxWidth()) {
        CardHeader("terminal", tr("Xem trước", "Preview")) {
            IconButtonH("copy", { clipboard.setText(AnnotatedString(curl)); ui.say(lang.t("Đã chép lệnh, khóa bí mật được ẩn", "Copied, with secrets hidden"), Tone.GOOD) }, size = 40.dp, bare = true, tint = HearthColors.Muted, contentDescription = tr("Chép lệnh curl", "Copy the curl command"))
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.weight(1f).fillMaxWidth().clip(HearthShapeSmall).background(HearthColors.Bg).border(1.dp, HearthColors.Border, HearthShapeSmall).padding(12.dp)) {
            val r = result
            Text(if (r == null) curl else r.message + r.bodyPreview?.let { "\n\n" + it.take(600) }.orEmpty(), style = HearthType.Mono.copy(color = HearthColors.Muted), modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HButton(if (busy) tr("Đang gọi…", "Calling…") else tr("Gọi thử", "Send a test"), {
                fun send() {
                    busy = true
                    scope.launch { result = runCatching { g.actions.run(a) }.getOrElse { ActionResult(false, null, 0, it.message ?: "error", null) }; busy = false }
                }
                // A test is a real call, so it asks like the button does.
                val missing = missingRequirement(a, g, lang)
                if (missing != null) ui.say(missing, Tone.WARN)
                else if (a.confirm == Confirm.NONE) send()
                else shell.ask(lang.t("Gọi thử ${a.name}?", "Test ${a.name}?"), lang.t("Lệnh được gửi thật tới ${a.host}.", "This really calls ${a.host}."), if (a.confirm == Confirm.HOLD_1S) lang.t("Giữ để chạy", "Hold to run") else lang.t("Chạy", "Run"), hold = a.confirm == Confirm.HOLD_1S, danger = false) { send() }
            }, icon = "play", style = ButtonStyle.PRIMARY, enabled = !busy && a.url.length > 10)
            result?.let { r -> StatusPill("${r.status ?: tr("Lỗi", "Error")}, ${r.durationMs} ms", if (r.ok) Tone.GOOD else Tone.BAD) }
        }
    }
}

@Composable
private fun ResultCard(a: CustomAction, edit: ((CustomAction) -> CustomAction) -> Unit) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val shell = LocalShell.current
    val lang = LocalLang.current
    HearthCard(Modifier.fillMaxWidth()) {
        Field(tr("Báo khi xong", "When it works, say"), a.successMessage, { v -> edit { it.copy(successMessage = v) } }, key = a.id)
        Spacer(Modifier.height(12.dp))
        Field(tr("Báo khi lỗi", "When it fails, say"), a.failMessage, { v -> edit { it.copy(failMessage = v) } }, key = a.id)
    }
}

@Composable
private fun AuthEditor(a: CustomAction, edit: ((CustomAction) -> CustomAction) -> Unit) {
    val kind = when (a.auth) { is ActionAuth.None -> "none"; is ActionAuth.Bearer -> "bearer"; is ActionAuth.Basic -> "basic"; is ActionAuth.ApiKeyHeader -> "header" }
    val ref = SecretRef("action_${a.id}")
    Column {
        Text(tr("Đăng nhập bằng", "Sign in with"), style = HearthType.Label)
        Spacer(Modifier.height(8.dp))
        Segmented(listOf("none" to tr("Không", "None"), "bearer" to "Bearer", "basic" to "Basic", "header" to "API key"), kind, { k ->
            if (k != kind) edit { it.copy(auth = when (k) { "bearer" -> ActionAuth.Bearer(ref); "basic" -> ActionAuth.Basic("", ref); "header" -> ActionAuth.ApiKeyHeader("X-API-Key", ref); else -> ActionAuth.None }) }
        }, Modifier.fillMaxWidth(), fill = true)
    }
    val auth = a.auth
    if (auth is ActionAuth.Basic) Field(tr("Tên đăng nhập", "User name"), auth.user, { v -> edit { x -> x.copy(auth = (x.auth as? ActionAuth.Basic)?.copy(user = v) ?: x.auth) } }, key = a.id)
    if (auth is ActionAuth.ApiKeyHeader) Field(tr("Tên header", "Header name"), auth.header, { v -> edit { x -> x.copy(auth = (x.auth as? ActionAuth.ApiKeyHeader)?.copy(header = v) ?: x.auth) } }, mono = true, key = a.id)
    val secret = when (auth) { is ActionAuth.Bearer -> auth.secret.name; is ActionAuth.Basic -> auth.secret.name; is ActionAuth.ApiKeyHeader -> auth.secret.name; is ActionAuth.None -> null }
    if (secret == null) return
    val g = LocalGraph.current
    val cfg by g.config.config.state()
    // A key other parts of the app rely on can't be replaced or removed from one button.
    val shared = secret != ref.name && secret in Backup.secretNames(cfg.copy(actions = cfg.actions.filterNot { it.id == a.id }))
    if (!shared) SecretField(secret, tr("Khóa bí mật", "Secret"))
    else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Nút này dùng chung khóa $secret với phần khác của app nên không sửa ở đây.", "This button shares the key $secret with other parts of the app, so it can't be changed here."), style = HearthType.Small)
        HButton(tr("Dùng khóa riêng", "Use its own key"), {
            edit { x -> x.copy(auth = when (val u = x.auth) { is ActionAuth.Bearer -> u.copy(secret = ref); is ActionAuth.Basic -> u.copy(secret = ref); is ActionAuth.ApiKeyHeader -> u.copy(secret = ref); is ActionAuth.None -> u }) }
        }, compact = true, style = ButtonStyle.TONAL)
    }
}

/** Write-only box for a vault secret: shows whether one is saved, never shows the value back. */
@Composable
fun SecretField(name: String, label: String, modifier: Modifier = Modifier) {
    val g = LocalGraph.current
    val ui = LocalUi.current
    val lang = LocalLang.current
    var saved by remember(name) { mutableStateOf(g.vault.get(name) != null) }
    val shell = LocalShell.current
    val text = shell.drafts["secret:$name"].orEmpty()
    fun set(v: String) = shell.draft("secret:$name", v)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Field(label, text, ::set, secret = true, hint = if (saved) "••••••••" else lang.t("Dán vào đây", "Paste here"))
            Spacer(Modifier.height(6.dp))
            val (icon, say, color) = when {
                text.isNotBlank() -> Triple("circle-dot", tr("Chưa lưu. Bấm Lưu để giữ lại.", "Not saved. Tap Save to keep it."), HearthColors.Amber)
                saved -> Triple("check", tr("Đã lưu, mã hóa trên tablet", "Saved, encrypted on the tablet"), HearthColors.Mint)
                else -> Triple("circle-alert", tr("Chưa có. Dán vào rồi bấm Lưu.", "Not set. Paste it, then tap Save."), HearthColors.Muted)
            }
            Row(verticalAlignment = Alignment.CenterVertically) { HIcon(icon, tint = color, size = 13.dp); Spacer(Modifier.width(6.dp)); Text(say, style = HearthType.Tiny.copy(color = color), maxLines = 1) }
        }
        if (!saved || text.isNotBlank()) HButton(tr("Lưu", "Save"), {
            if (text.isNotBlank()) runCatching { g.vault.put(name, text.trim()) }
                .onSuccess { set(""); saved = true; ui.say(lang.t("Đã lưu vào kho mã hóa của tablet", "Saved in the tablet's encrypted vault"), Tone.GOOD) }
                .onFailure { ui.say(lang.t("Chưa lưu được. Thử lại.", "Couldn't save it. Try again."), Tone.BAD) }
        }, enabled = text.isNotBlank(), style = if (text.isNotBlank()) ButtonStyle.PRIMARY else ButtonStyle.TONAL)
        else HButton(tr("Xóa", "Remove"), { runCatching { g.vault.remove(name) }.onSuccess { saved = false }.onFailure { ui.say(lang.t("Chưa xóa được. Thử lại.", "Couldn't remove it. Try again."), Tone.BAD) } }, style = ButtonStyle.GHOST)
    }
}
