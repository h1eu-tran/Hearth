package dev.hearth.app

import org.junit.Assert.assertNotNull
import dev.hearth.app.ui.putBack
import dev.hearth.app.ui.editAction
import dev.hearth.app.ui.openPcSetup
import dev.hearth.app.ui.editSceneLook
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.hearth.app.ui.EventDetail
import dev.hearth.app.ui.EventEditor
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.hearth.app.ui.HearthRoot
import dev.hearth.app.ui.ImportSheet
import dev.hearth.app.ui.PairQr
import dev.hearth.app.ui.Section
import dev.hearth.app.ui.ShellState
import dev.hearth.app.ui.ask
import dev.hearth.domain.AgentPowerAction
import dev.hearth.domain.PcRepository
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.PcPower
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every page, the main overlays and the PC-off states with demo data and saves a picture of each, so the layout can be checked from CI
 * without a device. Pictures land in app/build/outputs/roborazzi.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w1280dp-h800dp-land-hdpi")
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    /** Opens one page (or state) with demo data and saves a picture of it. */
    private fun shot(name: String, fontScale: Float = 1f, graph: (AppGraph) -> Unit = {}, tap: String? = null, setUp: ShellState.(AppGraph) -> Unit) {
        val g = AppGraph(ApplicationProvider.getApplicationContext(), demo = true)
        graph(g)
        val shell = ShellState().apply { setUp(g) }
        val before = g.config.config.value
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                HearthRoot(g, systemReduceMotion = true, onRestart = {}, activity = null, shell = shell)
            }
        }
        compose.mainClock.advanceTimeBy(1_500)
        if (tap != null) {
            compose.onAllNodesWithText(tap).onFirst().performClick()
            compose.mainClock.advanceTimeBy(1_500)
        }
        // The whole window, so sheets and the screensaver are in the picture too.
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        // Drawing a page must never press its buttons.
        assertEquals(before, g.config.config.value)
        // Turning the demo PC off starts an automation of its own, so only check while it is on.
        if (g.pc.state.value.isOn) assertNull(g.scenes.current.value)
    }

    private fun page(name: String, section: Section, page: Int = 0) = shot(name) { open(section, page) }

    /** Starts a command on the demo PC and waits for the state it leads to. */
    private fun AppGraph.pcUntil(want: PcPower, command: suspend PcRepository.() -> Unit) {
        scope.launch { pc.command() }
        runBlocking { withTimeout(20_000) { pc.state.first { it.power == want } } }
    }

    private val off: (AppGraph) -> Unit = { it.pcUntil(PcPower.OFF) { power(AgentPowerAction.SHUTDOWN) } }

    @Test fun home() = page("home_1", Section.HOME)

    /** A card that can't show everything opens bigger when its empty space is tapped; one that shows it all doesn't. */
    @Test fun cardOpensBigger() {
        lateinit var shell: ShellState
        shot("home_card_open", tap = "Ngày mai") { shell = this; open(Section.HOME, 1) }
        assertNotNull(shell.cards.open)
    }

    @Test fun cardThatFitsStaysPut() {
        lateinit var shell: ShellState
        shot("home_card_fits", tap = "Không khí trong nhà") { shell = this; open(Section.HOME, 1) }
        assertNull(shell.cards.open)
    }
    @Test fun homeMore() = page("home_2", Section.HOME, 1)
    @Test fun pc() = page("pc_1", Section.PC)
    @Test fun pcRemote() = page("pc_2", Section.PC, 1)
    @Test fun pcLauncher() = page("pc_4", Section.PC, 3)
    @Test fun rooms() = page("rooms_1", Section.ROOMS)
    @Test fun rooms2() = page("rooms_2", Section.ROOMS, 1)
    @Test fun rooms3() = page("rooms_3", Section.ROOMS, 2)
    @Test fun scenes() = page("scenes_1", Section.SCENES)
    @Test fun scenesLook() = shot("scenes_2") { g -> open(Section.SCENES, 0); editSceneLook(g.config.config.value.scenes.first().id) }
    @Test fun automations() = page("scenes_3", Section.SCENES, 1)
    @Test fun network() = page("network_1", Section.NETWORK)
    @Test fun networkDevices() = page("network_2", Section.NETWORK, 1)
    @Test fun actions() = page("actions_1", Section.ACTIONS)
    @Test fun actionEditor() = shot("actions_2") { g -> open(Section.ACTIONS, 0); editAction(g.config.config.value.actions.first(), isNew = false) }
    @Test fun tablet() = page("tablet_1", Section.TABLET)
    @Test fun tabletConnections() = page("tablet_2", Section.TABLET, 1)
    @Test fun roomEditor() = shot("rooms_editor") { open(Section.ROOMS, 0); openRoomEditor() }
    @Test fun pcSetup() = shot("pc_setup") { open(Section.PC, 0); openPcSetup() }
    @Test fun tabletSecurity() = page("tablet_5", Section.TABLET, 2)
    /** The README's pictures, in English. Scaled to 1280 px wide they are in docs/images. */
    private fun readme(name: String, section: Section, page: Int = 0) = shot("readme_$name", graph = { g ->
        runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(language = dev.hearth.model.Language.EN)) } }
    }) { open(section, page) }
    @Test fun readmeHome() = readme("home", Section.HOME)
    @Test fun readmePc() = readme("pc", Section.PC)
    @Test fun readmeRooms() = readme("rooms", Section.ROOMS)
    @Test fun readmeScenes() = readme("scenes", Section.SCENES)
    @Test fun readmeCalendar() = readme("calendar", Section.CALENDAR)
    @Test fun readmeNetwork() = readme("network", Section.NETWORK)

    @Test fun tabletUpdate() = shot("tablet_update", graph = { g ->
        g.updates.state.value = UpdateState("0.2.60", "0.2.61", dev.hearth.model.AgentUpdate("0.2.58", "0.2.61"), checked = true)
    }) { open(Section.TABLET, 2) }
    @Test fun tabletUpdating() = shot("tablet_updating", fontScale = 1.3f, graph = { g ->
        g.updates.state.value = UpdateState("0.2.60", "0.2.61", dev.hearth.model.AgentUpdate("", canInstall = false), UpdatePhase.DOWNLOADING, 0.42f, checked = true)
    }) { open(Section.TABLET, 2) }

    @Test fun tabletLast() = page("tablet_7", Section.TABLET, 3)

    @Test fun calendar() = page("calendar_1", Section.CALENDAR)
    @Test fun calendarEvent() = shot("calendar_event", tap = "Họp tuần nhóm sản phẩm") { open(Section.CALENDAR) }
    @Test fun calendarOffline() = shot("calendar_stale", graph = { g -> (g.calendar.state as kotlinx.coroutines.flow.MutableStateFlow).value = g.calendar.state.value.copy(stale = true) }) { open(Section.CALENDAR) }
    @Test fun calendarEmpty() = shot("calendar_empty", graph = { g -> (g.calendar.state as kotlinx.coroutines.flow.MutableStateFlow).value = dev.hearth.domain.CalendarState() }) { open(Section.CALENDAR) }
    @Test fun restWithoutCalendar() = shot("overlay_rest_empty", graph = { g -> (g.calendar.state as kotlinx.coroutines.flow.MutableStateFlow).value = dev.hearth.domain.CalendarState() }) { resting = true }
    @Test fun calendarLarge() = shot("large_calendar", graph = { g -> runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(uiSize = dev.hearth.model.UiSize.LARGE)) } } }) { open(Section.CALENDAR) }
    @Test fun restLarge() = shot("large_rest", graph = { g -> runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(uiSize = dev.hearth.model.UiSize.LARGE)) } } }) { resting = true }

    @Test fun homePcOff() = shot("state_home_pc_off", graph = off) { open(Section.HOME, 0) }
    @Test fun pcOff() = shot("state_pc_off", graph = off) { open(Section.PC, 0) }
    @Test fun remotePcOff() = shot("state_remote_pc_off", graph = off) { open(Section.PC, 1) }
    @Test fun pcBooting() = shot("state_pc_booting", graph = { g -> off(g); g.pcUntil(PcPower.BOOTING) { powerOn() } }) { open(Section.PC, 0) }
    @Test fun pcTimer() = shot("pc_timer", tap = "Hẹn giờ tắt máy") { open(Section.PC, 0) }
    @Test fun pcTimerSet() = shot("pc_timer_set", graph = { g -> runBlocking { g.pc.shutdownIn(5_430) } }) { open(Section.PC, 0) }
    @Test fun homeTimerSet() = shot("home_timer_set", graph = { g -> runBlocking { g.pc.shutdownIn(5_430) } }) { open(Section.HOME, 0) }
    @Test fun alerts() = shot("overlay_alerts") { alertsOpen = true }
    @Test fun palette() = shot("overlay_palette") { paletteOpen = true }
    @Test fun screensaver() = shot("overlay_rest") { resting = true }
    @Test fun deviceSheet() = shot("overlay_device") { g -> deviceSheet = g.config.config.value.devices.first { it.type == DeviceType.STRIP }.id }
    @Test fun confirm() = shot("overlay_confirm") { ask("Tắt PC?", "Các ứng dụng đang mở sẽ đóng lại.", "Tắt máy", hold = true, danger = true) {} }
    @Test fun homeBigText() = shot("big_home", fontScale = 1.15f) { open(Section.HOME, 0) }
    @Test fun pcBigText() = shot("big_pc", fontScale = 1.15f) { open(Section.PC, 0) }
    @Test fun roomsBigText() = shot("big_rooms", fontScale = 1.15f) { open(Section.ROOMS, 0) }
    @Test fun scenesBigText() = shot("big_scenes", fontScale = 1.15f) { g -> open(Section.SCENES, 0); editSceneLook(g.config.config.value.scenes.first().id) }

    @Test fun customize() = shot("edit_home", tap = "Tùy chỉnh") { open(Section.HOME, 0) }
    @Test fun stepEditor() = shot("edit_step", tap = "Đèn bàn: sáng 100%") { open(Section.SCENES, 0) }
    private fun step(name: String, step: dev.hearth.model.Step, label: String) = shot(name, graph = { g -> runBlocking { g.config.update { c -> c.copy(scenes = c.scenes.map { s -> if (s.id == "work") s.copy(steps = listOf(step) + s.steps) else s }) } } }, tap = label) { open(Section.SCENES, 0) }
    @Test fun openAppStep() = step("edit_step_open", dev.hearth.model.Step.OpenApp("app_zalo", "Zalo"), "Mở Zalo")
    @Test fun closeAppStep() = step("edit_step_close", dev.hearth.model.Step.CloseApp("app_spotify", "Spotify"), "Đóng Spotify")
    @Test fun customLinkStep() = step("edit_step_link", dev.hearth.model.Step.OpenLink("https://www.youtube.com/"), "Mở link youtube.com")
    @Test fun customKeysStep() = step("edit_step_keys", dev.hearth.model.Step.PcKeys("Ctrl+Shift+S"), "Nhấn Ctrl+Shift+S trên PC")
    @Test fun customHaStep() = step("edit_step_ha", dev.hearth.model.Step.HaRun("notify.iphone", "iPhone", "Nhà đã tắt hết đèn"), "Nhắn iPhone: Nhà đã tắt hết đèn")
    private fun rule(name: String, t: dev.hearth.model.Trigger, tap: String? = "Thử") = shot(name, graph = { g -> runBlocking { g.config.update { c -> c.copy(automations = listOf(dev.hearth.model.Automation("x", "Thử", trigger = t, action = dev.hearth.model.AutomationAction.Alert("Xong")))) } } }, tap = tap) { open(Section.SCENES, 1) }
    @Test fun personTrigger() = rule("edit_trigger_person", dev.hearth.model.Trigger.HaState("person.an", "An", value = "home"))
    @Test fun readingTrigger() = rule("edit_trigger_reading", dev.hearth.model.Trigger.HaState("sensor.bedroom_pm25", "PM2.5 phòng ngủ", dev.hearth.model.StateOp.ABOVE, "35"))
    @Test fun appTrigger() = rule("edit_trigger_app", dev.hearth.model.Trigger.PcAppChanged("app_spotify", "Spotify"))
    @Test fun batteryTrigger() = rule("edit_trigger_battery", dev.hearth.model.Trigger.TabletBattery())
    @Test fun newAutomation() = shot("edit_trigger_new", tap = "Tự động hóa mới") { open(Section.SCENES, 1) }
    @Test fun webAddresses() {
        fun ok(s: String) = dev.hearth.app.ui.webAddress(s)
        assertEquals("https://youtube.com", ok(" youtube.com "))
        assertEquals("http://nas.lan:80/a?b=1", ok("http://nas.lan:80/a?b=1"))
        listOf("", "xin chào", "file:///C:/a.exe", "C:\\a.exe", "ms-settings:", "javascript:alert(1)", "youtube").forEach { assertNull(it, ok(it)) }
    }
    @Test fun automationEditor() = shot("edit_automation", tap = "Bật đèn cổng khi hoàng hôn") { open(Section.SCENES, 1) }

    @Test fun deviceSettings() = shot("edit_device") { g -> openRoomEditor(); sheet = dev.hearth.app.ui.SheetRequest(640.dp) { close -> dev.hearth.app.ui.DeviceSettings(g.config.config.value.devices.first { it.type == DeviceType.FAN }.id, close) } }
    @Test fun deviceSettingsUnsaved() = shot("edit_device_unsaved", tap = "6") { g -> openRoomEditor(); sheet = dev.hearth.app.ui.SheetRequest(640.dp) { close -> dev.hearth.app.ui.DeviceSettings(g.config.config.value.devices.first { it.type == DeviceType.FAN }.id, close) } }
    /** The change is really written first, so the page says when. */
    @Test fun savedBadge() = shot("state_saved", graph = { g -> runBlocking { g.saves.update { it.copy(tablet = it.tablet.copy(screensaverDimPercent = 45)) } } }) { open(Section.TABLET, 0) }
    @Test fun unsavedToken() = shot("state_token_unsaved") { g -> draft("secret:" + g.config.config.value.connections.haToken.name, "typed"); open(Section.TABLET, 1) }
    @Test fun failedSave() = shot("state_save_failed", graph = { g -> runBlocking { g.saves.update { error("disk") } } }) { open(Section.TABLET, 0) }
    @Test fun homeLarge() = shot("large_home", graph = { g -> runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(uiSize = dev.hearth.model.UiSize.LARGE)) } } }) { open(Section.HOME, 0) }
    @Test fun roomsLarge() = shot("large_rooms", graph = { g -> runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(uiSize = dev.hearth.model.UiSize.LARGE)) } } }) { open(Section.ROOMS, 0) }
    private fun panel(name: String, id: String, tap: String? = null) = shot(name, tap = tap) { deviceSheet = id }
    @Test fun purifierPanel() = panel("device_purifier", "purifier")
    @Test fun purifierSettings() = panel("device_purifier_settings", "purifier", "Cài đặt máy")
    @Test fun fanPanel() = panel("device_fan", "bedroom_fan")
    @Test fun remotePanel() = panel("device_ac", "bedroom_ac")
    @Test fun climatePanel() = panel("device_climate", "living_ac")
    @Test fun climateSettings() = panel("device_climate_settings", "living_ac", "Cài đặt máy")
    @Test fun phonePanel() = panel("device_phone", "phone")
    @Test fun homeClimate() = shot("home_climate", graph = { g -> runBlocking { g.config.update { c -> c.copy(devices = c.devices.map { it.copy(favourite = it.id in setOf("living_ac", "bedroom_fan", "desk_lamp")) }) }; g.home.send("living_ac", dev.hearth.model.DeviceCommand.Power(true)) } }) { open(Section.HOME, 0) }
    @Test fun wallSwitchPanel() = panel("device_switch", "middle_light")

    private fun AppGraph.strangersFile() = config.config.value.let { c ->
        backup.preview(dev.hearth.domain.Backup.encode(c.copy(
            connections = c.connections.copy(haUrl = "http://203.0.113.9:8123", agentLanHost = "203.0.113.9", agentCertSha256 = "ab".repeat(32)),
            actions = c.actions.map { it.copy(url = it.url.replace("n8n.home.lan", "n8n.example.net")) },
        )))
    }
    @Test fun importAddresses() = shot("import_addresses") { g -> val pv = g.strangersFile(); open(Section.TABLET, 2); sheet = dev.hearth.app.ui.SheetRequest(760.dp) { close -> ImportSheet(pv, close) } }
    @Test fun importKeepsConnectionsUnlessSwitchedOn() {
        val g = liveHome()
        val before = g.config.config.value.connections
        fun import(tap: String?) {
            val pv = g.strangersFile()
            live.sheet = dev.hearth.app.ui.SheetRequest(760.dp) { close -> ImportSheet(pv, close) }
            until("the sheet is open") { sees("Thay cấu hình hiện tại") }
            compose.mainClock.advanceTimeBy(1_500)
            if (tap != null) { compose.onAllNodesWithContentDescription(tap).onLast().performClick(); compose.mainClock.advanceTimeBy(500) }
            compose.onAllNodesWithText("Thay cấu hình hiện tại").onLast().performClick()
            until("the sheet is gone") { live.sheet == null && !sees("Thay cấu hình hiện tại") }
        }
        val keyless = g.config.config.value.actions.count { it.auth == dev.hearth.model.ActionAuth.None }
        import(null)
        until("the rest came in") { g.config.config.value.actions.count { it.auth == dev.hearth.model.ActionAuth.None } > keyless }
        assertEquals(before, g.config.config.value.connections)
        import("Home Assistant")
        until("the confirmed address came in") { g.config.config.value.connections == before.copy(haUrl = "http://203.0.113.9:8123") }
    }

    /** A new tablet has no rooms, scenes or buttons yet. */
    private val empty: (AppGraph) -> Unit = { g -> runBlocking { g.config.update { HearthConfig() } } }

    @Test fun emptyHome() = shot("empty_home", graph = empty) { open(Section.HOME, 0) }
    /** More starred devices than fit: the last cell counts the rest instead of dropping them. */
    @Test fun manyFavourites() = shot("home_many_favourites", graph = { g -> runBlocking { g.config.update { c -> val lamp = c.devices.first { it.channels.isEmpty() && it.type != DeviceType.FAN }; c.copy(devices = c.devices + (1..9).map { i -> lamp.copy(id = "extra$i", name = "Thêm $i", favourite = true) }) } } }) { open(Section.HOME, 0) }
    @Test fun emptyRooms() = shot("empty_rooms", graph = empty) { open(Section.ROOMS, 0) }
    @Test fun emptyScenes() = shot("empty_scenes", graph = empty) { open(Section.SCENES, 0) }
    @Test fun emptyActions() = shot("empty_actions", graph = empty) { open(Section.ACTIONS, 0) }
    @Test fun emptyLauncher() = shot("empty_launcher", graph = empty) { open(Section.PC, 3) }

    private val live = ShellState()
    private fun liveHome(): AppGraph {
        val g = AppGraph(ApplicationProvider.getApplicationContext(), demo = true)
        compose.mainClock.autoAdvance = false
        compose.setContent { HearthRoot(g, systemReduceMotion = true, onRestart = {}, activity = null, shell = live) }
        compose.mainClock.advanceTimeBy(1_500)
        return g
    }
    /** Lets taps, fakes and frames run until [ok], the way they would on the tablet. */
    private fun until(what: String, ok: () -> Boolean) {
        repeat(250) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            org.robolectric.shadows.ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(48)
            if (ok()) return
            Thread.sleep(10)
        }
        throw AssertionError("Never happened: $what")
    }
    private fun sees(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private val holdToShutDown get() = compose.onAllNodesWithText("Giữ để tắt").onFirst()

    /** Taps the last thing with this text that can be tapped, or the one [before] it. The sheet comes after the page under it. */
    private fun press(text: String, before: Int = 0) {
        val all = compose.onAllNodes(hasText(text) and hasClickAction())
        all[all.fetchSemanticsNodes().size - 1 - before].performClick()
        compose.mainClock.advanceTimeBy(600)
    }
    private fun picture(name: String) { compose.mainClock.advanceTimeBy(1_500); compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png") }

    @Test fun homeAssistantsAutomationsAreMarkedAndSwitched() {
        val g = liveHome()
        val mine = g.config.config.value
        live.open(Section.SCENES, 1)
        until("listed") { sees("Từ Home Assistant") && sees("Tưới cây buổi sáng") && sees("Home Assistant") }
        picture("auto_from_ha")
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Tưới cây buổi sáng") and hasClickAction()).performClick()
        until("turned off there") { g.home.automations.value.first { it.id == "automation.water_plants" }.enabled.not() }
        // The card cut off at the bottom is composed but not on screen.
        val run = compose.onAllNodes(hasText("Chạy ngay") and hasClickAction())
        run[run.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.height > 0 }].performClick()
        until("run there") { (g.home as dev.hearth.domain.fake.FakeHomeRepository).ran.any { it.startsWith("automation.") } }
        assertEquals("the tablet keeps no copy", mine, g.config.config.value)
    }

    @Test fun soundDevicesAreNamedHiddenAndSwitched() {
        val g = liveHome()
        live.open(Section.PC, 0)
        until("the PC page") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Chọn thiết bị âm thanh")).fetchSemanticsNodes().isNotEmpty() }
        fun tap(what: String) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(what) and hasClickAction()).onFirst().performClick(); compose.mainClock.advanceTimeBy(900) }
        tap("Chọn thiết bị âm thanh")
        picture("pc_audio")
        // Hide the one nobody uses.
        tap("Sửa Realtek Digital Output (Realtek(R) Audio)")
        picture("pc_audio_edit")
        compose.onAllNodes(androidx.compose.ui.test.isToggleable()).let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        press("Lưu")
        until("hidden") { g.config.config.value.pc.audioPref("opt")?.hidden == true }
        until("left out of the list") { !sees("Realtek Digital Output (Realtek(R) Audio)") && sees("Hiện 1 thiết bị đã ẩn") }
        // A name of its own, then one tap to switch.
        runBlocking { g.config.update { it.copy(pc = it.pc.withAudio(dev.hearth.model.AudioDevicePref("hp", "Tai nghe Sony"))) } }
        until("renamed") { sees("Tai nghe Sony") }
        picture("pc_audio_named")
        press("Tai nghe Sony")
        until("switched") { g.pc.state.value.audio.deviceId == "hp" }
    }

    private fun AppGraph.front(name: String) { runBlocking { pc.openApp("x", name) } }
    @Test fun shortcutsGeneral() = page("pc_3", Section.PC, 2)
    @Test fun shortcutsPremiere() = shot("pc_keys_premiere", graph = { it.front("Premiere Pro") }) { open(Section.PC, 2) }
    @Test fun shortcutsExcel() = shot("pc_keys_excel", graph = { it.front("Excel") }) { open(Section.PC, 2) }
    @Test fun shortcutsLargeText() = shot("pc_keys_large_text", fontScale = 1.3f, graph = { it.front("Photoshop") }) { open(Section.PC, 2) }
    @Test fun shortcutsAfterEffects() = shot("pc_keys_aftereffects", graph = { it.front("AfterFX") }) { open(Section.PC, 2) }
    @Test fun shortcutsIllustrator() = shot("pc_keys_illustrator", graph = { it.front("Illustrator") }) { open(Section.PC, 2) }
    @Test fun logosAreFoundByName() {
        fun logo(name: String) = dev.hearth.ui.icons.Logos.or(name, "none").removePrefix("logo:")
        listOf("Adobe Photoshop 2027" to "photoshop", "Excel" to "excel", "Word" to "word", "Riot Client" to "riot", "Epic Games" to "epic games", "Epic Games Launcher" to "epic games",
            "YouTube Music" to "youtube music", "Google Chrome" to "google chrome", "AdGuard Home" to "adguard", "Home Assistant" to "home assistant", "OBS Studio (64bit)" to "obs", "Blynk" to "blynk",
            "Word list" to "none", "Steamed" to "none", "Lo-fi" to "none", "" to "none").forEach { (n, l) -> assertEquals(n, l, logo(n)) }
    }

    @Test fun padsDragPinchAndPullThePlayhead() {
        val g = liveHome()
        val pc = g.pc as dev.hearth.domain.fake.FakePcRepository
        live.open(Section.PC, 2)
        g.front("Photoshop")
        fun on(what: String) = compose.onNode(androidx.compose.ui.test.hasContentDescription(what))
        until("the canvas") { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Canvas")).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(600)
        pc.keys.clear()
        // A tap must not take the PC's mouse.
        on("Canvas").performTouchInput { click() }
        assertEquals(emptyList<String>(), pc.keys)
        on("Canvas").performTouchInput { down(center); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(30f, 12f)) }; up() }
        assertEquals("hold Space+left", pc.keys.first())
        assertEquals("release", pc.keys.last())
        assertTrue(pc.keys.count { it == "drag" } >= 5)
        pc.keys.clear()
        on("Canvas").performTouchInput { pinch(center - androidx.compose.ui.geometry.Offset(40f, 0f), center - androidx.compose.ui.geometry.Offset(200f, 0f), center + androidx.compose.ui.geometry.Offset(40f, 0f), center + androidx.compose.ui.geometry.Offset(200f, 0f)) }
        assertTrue(pc.keys.toString(), pc.keys.isNotEmpty() && pc.keys.none { it == "hold Space+left" && pc.keys.last() != "release" } && pc.keys.any { it.startsWith("Alt+WheelUp") })
        assertEquals("still on the page", 2, live.pages[Section.PC])

        g.front("Premiere Pro")
        until("the ruler to pin") { sees("Ghim thước timeline") }
        compose.mainClock.advanceTimeBy(600)
        pc.keys.clear()
        on("Timeline").performTouchInput { down(center); repeat(6) { moveBy(androidx.compose.ui.geometry.Offset(-40f, 0f), 60) }; up() }
        assertTrue(pc.keys.toString(), pc.keys.isNotEmpty() && pc.keys.all { it.startsWith("Left") || it.startsWith("Shift+Left") })
        press("Ghim thước timeline")
        until("step 1") { compose.onAllNodes(hasText("Bước 1/2", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        picture("pc_keys_pin")
        pc.mouseAt = dev.hearth.model.PadSpot(0.2f, 0.7f)
        press("Ghim")
        until("step 2") { compose.onAllNodes(hasText("Bước 2/2", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        press("Ghim")
        until("the same place twice is refused") { compose.onAllNodes(hasText("Hai đầu quá gần", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        pc.mouseAt = dev.hearth.model.PadSpot(0.8f, 0.7f)
        press("Ghim")
        until("pinned") { g.config.config.value.pc.padSpots.size == 2 && sees("Ghim lại") }
        compose.mainClock.advanceTimeBy(1_500)
        pc.keys.clear()
        on("Kéo playhead").performTouchInput { down(centerLeft + androidx.compose.ui.geometry.Offset(width * 0.25f, 0f)); moveTo(center); moveTo(centerRight - androidx.compose.ui.geometry.Offset(1f, 0f)); up() }
        assertEquals(listOf("hold +left", "to 0.50", "to 0.80", "release"), pc.keys.toList())
        picture("pc_keys_ruler")
    }

    @Test fun everyShortcutIconIsThere() = dev.hearth.model.KeyDecks.builtIn.forEach { d ->
        (listOf(d.icon) + d.pads.map { it.icon } + d.knobs.map { it.icon } + d.groups.flatMap { g -> g.keys.map { it.icon } }).filter { it.isNotEmpty() }
            .forEach { assertTrue("${d.id}: $it", it in dev.hearth.ui.icons.LucidePaths.all) }
    }

    @Test fun shortcutsFollowTheAppInFrontAndCanBeChanged() {
        val g = liveHome()
        val pc = g.pc as dev.hearth.domain.fake.FakePcRepository
        live.open(Section.PC, 2)
        until("the general set") { sees("Hiện desktop") && sees("Tạo bộ riêng") }
        g.front("Photoshop")
        until("Photoshop's set") { sees("Mặt nạ cắt") && !sees("Tạo bộ riêng") }
        press("Mặt nạ cắt")
        until("pressed") { pc.keys.lastOrNull() == "Ctrl+Alt+G" }
        val strip = compose.onNode(androidx.compose.ui.test.hasContentDescription("Cỡ cọ +"))
        strip.performClick()
        until("one notch") { pc.keys.lastOrNull() == "] x1" }
        // A set picked by hand, for an app that isn't in front, sends nothing.
        // Out of view in its row. Scrolling to it would wait for a clock that the test holds still.
        compose.onNode(hasText("Excel") and hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(600)
        until("Excel's set") { sees("AutoSum") }
        val before = pc.keys.size
        press("AutoSum")
        compose.mainClock.advanceTimeBy(600)
        assertEquals(before, pc.keys.size)
        press("Theo PC")
        until("back") { sees("Mặt nạ cắt") }
        press("Sửa")
        press("Mặt nạ cắt")
        until("the form") { sees("Sửa phím tắt") }
        picture("pc_keys_edit")
        press("Xóa")
        until("gone") { g.config.config.value.pc.keyDecks.singleOrNull()?.groups?.first()?.keys?.none { it.combo == "Ctrl+Alt+G" } == true }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Sửa Cỡ cọ")).performClick()
        compose.mainClock.advanceTimeBy(900)
        picture("pc_keys_edit_strip")
    }

    /** When on the first page, then its own steps with an "if" on the second. */
    @Test fun anAutomationIsMadeInTwoPages() {
        val g = liveHome()
        live.open(Section.SCENES, 1)
        until("page open") { sees("Tự động hóa mới") }
        press("Tự động hóa mới")
        until("first page") { sees("1. Khi nào") }
        press("Hoàng hôn")
        until("its details") { sees("Đúng lúc hoàng hôn") }
        picture("auto_1_when")
        press("Tiếp")
        until("second page") { sees("Nhóm hành động mới") }
        picture("auto_2_do")
        press("Nhóm hành động mới")
        until("a step to pick") { sees("Thêm bước này") }
        press("Nếu")
        picture("auto_3_if_empty")
        press("PC đang bật")
        press("Thiết bị…")
        picture("auto_4_if_device")
        press("Đèn bàn")
        press("Thêm bước", before = 1)
        until("a step inside") { !sees("Không thì (không bắt buộc)") }
        assertTrue("no if inside an if", compose.onAllNodes(hasText("Nếu") and hasClickAction()).fetchSemanticsNodes().isEmpty())
        assertTrue("closing would ask first", live.sheetDirty)
        press("Đèn bàn")
        press(if (sees("Thêm vào Thì")) "Thêm vào Thì" else if (sees("Thêm vào Không thì")) "Thêm vào Không thì" else "Thêm bước này")
        until("back at the if") { sees("Không thì (không bắt buộc)") }
        press("Thêm bước")
        press("Chờ")
        press("5 giây")
        press(if (sees("Thêm vào Thì")) "Thêm vào Thì" else if (sees("Thêm vào Không thì")) "Thêm vào Không thì" else "Thêm bước này")
        until("both sides") { sees("Chờ 5 giây") }
        picture("auto_5_if")
        press(if (sees("Thêm vào Thì")) "Thêm vào Thì" else if (sees("Thêm vào Không thì")) "Thêm vào Không thì" else "Thêm bước này")
        until("its own steps") { sees("Tên (để trống thì lấy theo trang Khi nào)") }
        picture("auto_6_steps")
        press("Tạo tự động hóa")
        until("saved") { g.config.config.value.automations.any { it.name == "Hoàng hôn: Nếu PC đang bật và Đèn bàn đang bật" } }
        val made = g.config.config.value.automations.single { it.name == "Hoàng hôn: Nếu PC đang bật và Đèn bàn đang bật" }
        val iff = (made.action as dev.hearth.model.AutomationAction.RunSteps).steps.single() as dev.hearth.model.Step.If
        assertEquals(listOf(dev.hearth.model.Condition.PcIs(true), dev.hearth.model.Condition.DeviceIs("desk_lamp", true)), iff.conditions)
        assertEquals("desk_lamp", (iff.then.single() as dev.hearth.model.Step.DeviceSet).deviceId)
        assertEquals(listOf(dev.hearth.model.Step.Delay(5)), iff.otherwise)
        until("sheet closed") { live.sheet == null }
        picture("auto_7_list")
        // Opening it again changes nothing by itself, and its steps survive a look at a scene.
        press("Hoàng hôn")
        until("open again") { sees("Sửa tự động hóa") }
        assertTrue(!live.sheetDirty)
        press("2. Làm gì")
        press("Đổi")
        press("Làm việc")
        picture("auto_8_scene")
        press("Đổi")
        press("Nhóm hành động riêng")
        compose.mainClock.advanceTimeBy(600)
        assertTrue("back where it was", !live.sheetDirty)
    }
    /** Another month is a tap away, and a tapped day opens hour by hour. */
    @Test fun aCalendarMovesMonthsAndShowsADay() {
        liveHome()
        live.open(Section.CALENDAR)
        val month = java.time.YearMonth.now(dev.hearth.domain.CalendarZone)
        until("this month") { sees("Tháng ${month.monthValue}, ${month.year}") }
        compose.onAllNodesWithContentDescription("Tháng sau").onFirst().performClick()
        val next = month.plusMonths(1)
        until("next month") { sees("Tháng ${next.monthValue}, ${next.year}") && sees("Hôm nay") }
        press("Hôm nay")
        until("back") { sees("Tháng ${month.monthValue}, ${month.year}") }
        // Tomorrow has the weekly meeting at nine.
        press("Ngày mai")
        until("day view") { sees("Họp tuần nhóm sản phẩm") && sees("09:00") && sees("23:00") }
        picture("calendar_day")
        compose.onAllNodesWithContentDescription("Ngày sau").onFirst().performClick()
        until("the day after") { sees("Sinh nhật mẹ") }
    }

    /** An event is added from the day, then deleted, and Undo brings it back. */
    @Test fun anEventIsAddedAndDeleted() {
        val g = liveHome()
        live.open(Section.CALENDAR)
        until("calendar") { sees("Thêm") }
        press("Thêm")
        until("form") { sees("Sự kiện mới") }
        compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput("Đón con")
        press("Cá nhân")
        compose.onAllNodesWithContentDescription("Tăng giờ kết thúc").onFirst().performClick()
        compose.mainClock.advanceTimeBy(300)
        picture("calendar_new_event")
        press("Lưu")
        fun ours() = g.calendar.state.value.events.filter { it.title == "Đón con" }
        until("added") { ours().size == 1 && live.sheet == null }
        // Changed in place, in a calendar that allows it.
        live.sheet = dev.hearth.app.ui.SheetRequest(560.dp) { close -> EventDetail(ours().single(), ours().single().firstDay, g.calendar.state.value, close) }
        until("detail") { sees("Sửa") }
        press("Sửa")
        until("editing") { sees("Sửa sự kiện") }
        compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextReplacement("Đón con ở trường")
        compose.mainClock.advanceTimeBy(500)
        press("Lưu")
        until("changed") { g.calendar.state.value.events.any { it.title == "Đón con ở trường" } && live.sheet == null }
        fun renamed() = g.calendar.state.value.events.filter { it.title == "Đón con ở trường" }
        val e = renamed().single()
        assertEquals("calendar.ca_nhan", e.calendarId)
        assertEquals(75L, java.time.temporal.ChronoUnit.MINUTES.between(e.start, e.end))
        live.sheet = dev.hearth.app.ui.SheetRequest(560.dp) { close -> EventDetail(e, e.firstDay, g.calendar.state.value, close) }
        until("detail") { sees("Xóa") && sees("Sửa") }
        press("Xóa")
        until("asked") { compose.onAllNodes(hasText("Xóa") and hasClickAction()).fetchSemanticsNodes().size >= 2 }
        press("Xóa")
        until("deleted") { renamed().isEmpty() }
        press("Hoàn tác")
        until("back again") { renamed().size == 1 }
    }

    /** A new event can repeat the usual ways or a custom one, and deleting one time keeps the others. */
    @Test fun anEventRepeats() {
        val g = liveHome()
        val tuesday = java.time.LocalDate.parse("2026-12-15")
        fun form() {
            live.sheet = dev.hearth.app.ui.SheetRequest(720.dp) { close -> EventEditor(null, dev.hearth.domain.EventDraft("Tập gym", tuesday.atTime(6, 0), tuesday.atTime(7, 0), false), "calendar.ca_nhan", close) }
            until("form") { sees("Không lặp lại") }
        }
        // The way a finger pulls the form up to what is below.
        fun swipeUp() {
            compose.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(width * 0.4f, height * 0.8f)); repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(0f, -height * 0.035f), 16) }; advanceEventTime(200); up() }
            compose.mainClock.advanceTimeBy(1_000)
        }
        fun tap(text: String) { compose.onAllNodes(hasText(text) and hasClickAction()).onFirst().performClick(); compose.mainClock.advanceTimeBy(300) }
        fun ours() = g.calendar.state.value.events.filter { it.title == "Tập gym" }
        form()
        assertTrue(sees("Hằng tuần vào thứ 3") && sees("Hằng tháng vào thứ 3 lần thứ 3") && sees("Hằng năm vào 15/12") && sees("Thứ 2 đến thứ 6"))
        tap("Hằng tuần vào thứ 3")
        picture("calendar_repeat")
        press("Lưu")
        until("added") { ours().size > 50 && live.sheet == null }
        assertEquals(tuesday.plusWeeks(1), ours()[1].firstDay)
        runBlocking { g.calendar.delete(ours()[1]) }
        assertEquals(tuesday.plusWeeks(2), ours()[1].firstDay)
        // All the rest goes at once, after a press and hold.
        val one = ours()[1]
        compose.mainClock.advanceTimeBy(8_000)
        live.sheet = dev.hearth.app.ui.SheetRequest(560.dp) { close -> EventDetail(one, one.firstDay, g.calendar.state.value, close) }
        until("detail") { sees("Xóa lần này") && sees("Xóa cả chuỗi") && sees("Sửa") }
        picture("calendar_repeat_detail")
        val others = g.calendar.state.value.events.size - ours().size
        press("Xóa cả chuỗi")
        until("asked") { sees("Giữ để xóa") }
        picture("calendar_repeat_delete")
        val hold = compose.onAllNodesWithText("Giữ để xóa").onFirst()
        hold.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(300)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(600)
        assertTrue("a short press deletes nothing", ours().size > 50)
        hold.performTouchInput { down(center) }
        until("all gone") { ours().isEmpty() && live.sheet == null }
        compose.onRoot().performTouchInput { up() }
        assertEquals(others, g.calendar.state.value.events.size)

        form()
        tap("Tùy chỉnh…")
        until("custom") { sees("Theo tuần") }
        // Thursday only: the first one moves to the 17th.
        swipeUp()
        tap("T5"); tap("T3")
        until("moved") { compose.onAllNodesWithText("Lần đầu tiên: ", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription("Tăng khoảng lặp").onFirst().performClick()
        tap("Sau số lần")
        until("ends") { compose.onAllNodesWithText("Lần cuối: ", substring = true).fetchSemanticsNodes().isNotEmpty() }
        swipeUp()
        compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction() and hasText("10")).onFirst().performTextReplacement("3")
        compose.mainClock.advanceTimeBy(500)
        until("last") { sees("Lần cuối: 14/01/2027") }
        picture("calendar_repeat_custom")
        press("Lưu")
        until("added") { ours().size == 3 && live.sheet == null }
        assertEquals(listOf("2026-12-17", "2026-12-31", "2027-01-14"), ours().map { it.firstDay.toString() })
    }

    /** One that only adds and deletes, like Google, offers Delete but never Edit. */
    @Test fun aGoogleLikeEventCanOnlyBeDeleted() {
        val g = liveHome()
        live.open(Section.CALENDAR)
        val e = g.calendar.state.value.events.first { it.calendarId == "calendar.gia_dinh" }
        live.sheet = dev.hearth.app.ui.SheetRequest(560.dp) { close -> EventDetail(e, e.firstDay, g.calendar.state.value, close) }
        until("detail") { sees("Xóa") }
        assertTrue(compose.onAllNodes(hasText("Sửa") and hasClickAction()).fetchSemanticsNodes().isEmpty())
    }

    /** One that runs to midnight fills its evening, and a day it runs right through goes with the all-day ones. */
    @Test fun eventsEndingAtMidnightKeepTheirLength() {
        val day = java.time.LocalDate.parse("2026-12-16")
        fun ev(from: String, to: String) = dev.hearth.domain.CalendarEvent("a", "x", java.time.LocalDateTime.parse(from), java.time.LocalDateTime.parse(to), false)
        assertEquals(22 * 60 to 24 * 60, dev.hearth.app.ui.minutesOn(ev("2026-12-16T22:00", "2026-12-17T00:00"), day))
        assertEquals(0 to 24 * 60, dev.hearth.app.ui.minutesOn(ev("2026-12-15T22:00", "2026-12-17T00:00"), day))
        assertEquals(0 to 60, dev.hearth.app.ui.minutesOn(ev("2026-12-15T22:00", "2026-12-16T01:00"), day))
        val placed = dev.hearth.app.ui.placeOnDay(day, listOf(ev("2026-12-16T09:00", "2026-12-16T10:00"), ev("2026-12-16T09:30", "2026-12-16T11:00"), ev("2026-12-16T12:00", "2026-12-16T13:00")))
        assertEquals(listOf(0 to 2, 1 to 2, 0 to 1), placed.map { it.lane to it.lanes })
    }

    /** A repeating one in a calendar like Google: both deletes, and above them why there is no Edit. */
    @Test fun aRepeatingGoogleLikeEvent() = shot("calendar_repeat_google") { g ->
        open(Section.CALENDAR)
        val e = g.calendar.state.value.events.first { it.calendarId == "calendar.gia_dinh" }.copy(recurrenceId = "1", repeats = true)
        sheet = dev.hearth.app.ui.SheetRequest(560.dp) { close -> EventDetail(e, e.firstDay, g.calendar.state.value, close) }
    }

    /** A holiday calendar is only read: its events say so and offer nothing to change. */
    @Test fun aReadOnlyEventSaysSo() = shot("calendar_read_only") { g -> open(Section.CALENDAR); sheet = dev.hearth.app.ui.SheetRequest(560.dp) { close -> val e = g.calendar.state.value.events.first { it.calendarId == "calendar.ngay_le" }; EventDetail(e, e.firstDay, g.calendar.state.value, close) } }

    /** Each part of the day starts when it's set to, and never before the one ahead of it. */
    @Test fun brightnessTimesMove() {
        val g = liveHome()
        live.open(Section.TABLET, 0)
        until("times shown") { sees("22:00") }
        fun tap(what: String) { compose.onAllNodesWithContentDescription(what).onFirst().performClick(); compose.mainClock.advanceTimeBy(300) }
        fun b() = g.config.config.value.tablet.brightness
        tap("Tăng giờ bắt đầu ban đêm")
        until("night later") { b().nightStartMinute == 22 * 60 + 30 }
        tap("Giảm giờ bắt đầu ban ngày")
        until("day earlier") { b().dayStartMinute == 6 * 60 + 30 }
        // Evening can't pass night: from 18:00 to 22:30 is nine steps, and the tenth stays put.
        repeat(10) { tap("Tăng giờ bắt đầu buổi tối") }
        until("evening stops short of night") { b().eveningStartMinute == 22 * 60 }
        picture("tablet_brightness_times")
    }
    /** Holding a step and dragging it moves it, without also opening it. */
    @Test fun aStepIsHeldAndDraggedIntoPlace() {
        val g = liveHome()
        val before = g.config.config.value.scenes.single { it.id == "work" }.steps
        live.sceneId = "work"
        live.open(Section.SCENES, 0)
        until("steps shown") { sees("Bật PC") }
        val row = compose.onAllNodes(hasText("Bật PC") and hasClickAction()).onFirst()
        val h = row.fetchSemanticsNode().size.height.toFloat()
        row.performTouchInput { down(center) }
        // Held long enough to lift it.
        compose.mainClock.advanceTimeBy(1_000)
        // Two rows down, in small moves the way a finger goes.
        repeat(20) { compose.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, h * 2.3f / 20)) }; compose.mainClock.advanceTimeBy(16) }
        compose.mainClock.advanceTimeBy(300)
        picture("scene_drag")
        compose.onRoot().performTouchInput { up() }
        until("saved") { g.config.config.value.scenes.single { it.id == "work" }.steps != before }
        assertEquals(listOf(before[1], before[2], before[0]) + before.drop(3), g.config.config.value.scenes.single { it.id == "work" }.steps)
        assertTrue("holding didn't open the step", live.sheet == null)
        // A second drag lifts the step now in that place, not the one that was there before the first.
        val once = g.config.config.value.scenes.single { it.id == "work" }.steps
        val third = compose.onAllNodes(hasText(dev.hearth.app.ViStepLabeler { g.config.config.value }.label(once[2])) and hasClickAction()).onFirst()
        third.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        repeat(20) { compose.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f, -h * 1.3f / 20)) }; compose.mainClock.advanceTimeBy(16) }
        compose.onRoot().performTouchInput { up() }
        until("saved again") { g.config.config.value.scenes.single { it.id == "work" }.steps != once }
        assertEquals(listOf(once[0], once[2], once[1]) + once.drop(3), g.config.config.value.scenes.single { it.id == "work" }.steps)
    }
    /** A scene picked on the second page takes more steps: its own are copied in, then the new one goes after them. */
    @Test fun aSceneRunTakesMoreSteps() {
        val g = liveHome()
        runBlocking { g.config.update { c -> c.copy(automations = listOf(dev.hearth.model.Automation("x", "Thử cảnh", trigger = dev.hearth.model.Trigger.Sun(dev.hearth.model.SunEvent.SUNSET), action = dev.hearth.model.AutomationAction.RunScene("work")))) } }
        val work = g.config.config.value.scenes.single { it.id == "work" }
        live.open(Section.SCENES, 1)
        until("listed") { sees("Thử cảnh") }
        press("Thử cảnh")
        until("open") { sees("Sửa tự động hóa") }
        press("2. Làm gì")
        until("the scene") { sees("Thêm bước") }
        picture("auto_scene_add")
        press("Thêm bước")
        until("a step to pick") { sees("Thêm bước này") }
        press("Chờ")
        press("5 giây")
        press("Thêm bước này")
        until("its own steps") { sees("Chờ 5 giây") }
        press("Lưu")
        until("saved") { (g.config.config.value.automations.single().action as? dev.hearth.model.AutomationAction.RunSteps) != null }
        assertEquals(work.steps + dev.hearth.model.Step.Delay(5), (g.config.config.value.automations.single().action as dev.hearth.model.AutomationAction.RunSteps).steps)
    }
    /** An "if" can look at a reading, and each device offered says what it reads now. */
    @Test fun anIfLooksAtASensor() {
        liveHome()
        live.open(Section.SCENES, 1)
        until("page open") { sees("Tự động hóa mới") }
        press("Tự động hóa mới")
        until("first page") { sees("1. Khi nào") }
        press("Hoàng hôn")
        press("Tiếp")
        until("second page") { sees("Nhóm hành động mới") }
        press("Nhóm hành động mới")
        until("a step to pick") { sees("Thêm bước này") }
        press("Nếu")
        press("Cảm biến…")
        press("PM2.5")
        until("devices that read it") { sees("Máy lọc không khí · 29 µg/m³") }
        picture("auto_if_sensor")
        press("Máy lọc không khí · 29 µg/m³")
        until("added") { sees("PM2.5 Máy lọc không khí trên 50 µg/m³") }
    }
    private val withIf = dev.hearth.model.Step.If(
        listOf(dev.hearth.model.Condition.TimeBetween(17 * 60, 2 * 60), dev.hearth.model.Condition.DeviceIs("desk_lamp", false)),
        listOf(dev.hearth.model.Step.PcVolume(30), dev.hearth.model.Step.Delay(30)), listOf(dev.hearth.model.Step.Delay(60)),
    )
    @Test fun ifInAScene() = shot("scene_if", graph = { g -> runBlocking { g.config.update { c -> c.copy(scenes = c.scenes.map { s -> if (s.id == "work") s.copy(steps = listOf(withIf) + s.steps) else s }) } } }) { open(Section.SCENES, 0) }
    @Test fun ifRunning() {
        val g = liveHome()
        g.scenes.runSteps("Thử Nếu", listOf(withIf, dev.hearth.model.Step.PcVolume(20)))
        until("it picked a side") { sees("Chờ 60 giây") && sees("Không đúng: từ 17:00 đến 02:00 và Đèn bàn đang tắt") }
        picture("scene_if_running")
    }
    @Test fun scenesLarge() = shot("large_scenes", fontScale = 1.15f, graph = { g -> runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(uiSize = dev.hearth.model.UiSize.LARGE)) } } }) { open(Section.SCENES, 0) }
    @Test fun automationEditorLarge() = shot("large_edit_automation", fontScale = 1.15f, graph = { g -> runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(uiSize = dev.hearth.model.UiSize.LARGE)) } } }, tap = "Bật đèn cổng khi hoàng hôn") { open(Section.SCENES, 1) }

    @Test fun aShortPressNeverShutsThePcDown() {
        val g = liveHome()
        holdToShutDown.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(600)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(PcPower.ON, g.pc.state.value.power)
        assertEquals("the card behind must not open", Section.HOME, live.section)
    }

    @Test fun holdingShutsThePcDown() {
        val g = liveHome()
        holdToShutDown.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_300)
        runBlocking { withTimeout(5_000) { g.pc.state.first { it.power != PcPower.ON } } }
        compose.onRoot().performTouchInput { up() }
    }

    /** A screen reader can't hold, so it gets the question instead of an instant shutdown. */
    @Test fun aScreenReaderIsAskedFirst() {
        val g = liveHome()
        holdToShutDown.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(PcPower.ON, g.pc.state.value.power)
        assertNotNull(live.confirm)
    }

    /** Speed 8 of 8 from Home must reach the fan as number 8, not as a percentage someone has to guess. */
    @Test fun aFanIsSetByItsOwnNumber() {
        val g = liveHome()
        compose.onAllNodesWithContentDescription("Tốc độ gió").onFirst().performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }
        until("fan at 8") { g.home.devices.value["bedroom_fan"]?.level == 8 }
        compose.onAllNodesWithText("Ngủ").onFirst().performClick()
        until("purifier asleep") { g.home.devices.value["purifier"]?.mode == "Sleep" }
    }

    /** The last of many pages has its name in view, not just its dot. */
    @Test fun theLastPageShowsItsName() {
        live.open(Section.TABLET, 3)
        liveHome()
        until("the row followed") {
            val last = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).fetchSemanticsNodes().last()
            last.size.width > 0 && last.boundsInRoot.width >= last.size.width - 1
        }
    }

    /** An angle only counts while the fan swings, so picking one turns the swing on too. */
    @Test fun anAngleTurnsTheSwingOn() {
        val g = liveHome()
        live.deviceSheet = "bedroom_fan"
        until("panel open") { sees("90°") }
        compose.onAllNodesWithText("90°").onFirst().performClick()
        fun at(id: String) = g.home.devices.value["bedroom_fan"]!!.controls.first { it.entityId == id }.value
        until("swinging at 90") { at("switch.nwt_lusf09_vertical_angle") == "on" && at("switch.nwt_lusf09_vertical") == "on" }
    }

    private fun onlyLamps(g: AppGraph) = runBlocking { g.config.update { c -> c.copy(devices = c.devices.filter { it.id in setOf("purifier", "bedroom_fan", "middle_light") }) } }
    @Test fun homeLamps() = shot("home_lamps", graph = { onlyLamps(it) }) { open(Section.HOME, 0) }
    @Test fun homeLampsLarge() = shot("large_home_lamps", graph = { g -> onlyLamps(g); runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(uiSize = dev.hearth.model.UiSize.LARGE)) } } }) { open(Section.HOME, 0) }

    /** Home with the wall switch, [others] more starred lights, and the remote if [remote]. */
    private fun homeWith(g: AppGraph, others: Int, remote: Boolean) = runBlocking { g.config.update { c ->
        val all = dev.hearth.domain.DemoConfig.config.devices
        val keep = all.filter { it.id in setOf("purifier", "bedroom_fan", "middle_light") || (remote && it.id == "bedroom_ac") }
        val lamp = all.first { it.id == "desk_lamp" }
        c.copy(devices = keep + (1..others).map { lamp.copy(id = "extra$it", name = "Đèn thêm $it", source = dev.hearth.model.DeviceSource.Ha("light.extra$it"), favourite = true) })
    } }
    /** Changes what the demo home reports for the wall switch. */
    @Suppress("UNCHECKED_CAST")
    private fun wallSwitch(g: AppGraph, change: (dev.hearth.model.DeviceState) -> dev.hearth.model.DeviceState) {
        val states = g.home.javaClass.getDeclaredField("_devices").apply { isAccessible = true }.get(g.home) as kotlinx.coroutines.flow.MutableStateFlow<Map<String, dev.hearth.model.DeviceState>>
        states.value = states.value + ("middle_light" to change(states.value.getValue("middle_light")))
    }
    private fun fourLamps(g: AppGraph) = wallSwitch(g) { it.copy(controls = it.controls + it.controls.last().copy(entityId = "switch.den_tran", name = "Đèn trần")) }
    @Test fun homeLampsAndRemote() = shot("home_lamps_remote", graph = { homeWith(it, 0, true) }) { open(Section.HOME, 0) }
    @Test fun homeFourLamps() = shot("home_lamps_four", fontScale = 1.15f, graph = { homeWith(it, 2, true); fourLamps(it) }) { open(Section.HOME, 0) }
    @Test fun homeLampsOffline() = shot("home_lamps_offline", graph = { g -> homeWith(g, 2, true); wallSwitch(g) { it.copy(available = false) } }) { open(Section.HOME, 0) }
    @Test fun homeLampsAndThree() = shot("home_lamps_three_others", graph = { homeWith(it, 3, true) }) { open(Section.HOME, 0) }
    @Test fun homeLampsAndThreeLarge() = shot("large_home_lamps_three_others", graph = { g -> homeWith(g, 3, true); runBlocking { g.config.update { it.copy(tablet = it.tablet.copy(uiSize = dev.hearth.model.UiSize.LARGE)) } } }) { open(Section.HOME, 0) }

    /** When the home is out of reach, a lamp that was on is no longer shown as on, and can't be tapped. */
    @Test fun lampsOfASilentSwitchAreNotLive() {
        val g = liveHome()
        wallSwitch(g) { it.copy(available = false) }
        assertTrue(g.home.devices.value.getValue("middle_light").channels.none { it.available })
        val sent = g.home.devices.value
        until("shown as unavailable") { sees("Không phản hồi") }
        compose.onAllNodesWithText("Đèn bếp").onFirst().performClick()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(sent, g.home.devices.value)
    }

    /** The lamps' bigger tile never pushes another starred device off Home. */
    @Test fun everyStarredDeviceStaysOnHome() {
        val g = liveHome()
        for (others in 1..5) {
            homeWith(g, others, true)
            until("$others others and the switch shown") { sees("Đèn phòng") && (1..5).all { sees("Đèn thêm $it") == (it <= others) } }
        }
    }

    /** Each lamp of a wall switch has its own button on Home. */
    @Test fun aLampSwitchesAloneFromHome() {
        val g = liveHome()
        fun lamps() = g.home.devices.value["middle_light"]!!.channels.map { it.on }
        until("lamps shown") { sees("Đèn bếp") }
        compose.onAllNodesWithText("Đèn bếp").onFirst().performClick()
        until("only that one changed") { lamps() == listOf(true, true, false) }
    }

    /** "All off" also reaches a lamp that burns on a fan, and undo lights only what was lit. */
    @Test fun allOffAndUndoCoverEveryLamp() {
        val g = liveHome()
        fun lamps(id: String) = g.home.devices.value[id]!!.controls.filter { it.kind == dev.hearth.model.ControlKind.LIGHT || it.kind == dev.hearth.model.ControlKind.CHANNEL }.map { it.on }
        runBlocking { g.home.send("bedroom_fan", dev.hearth.model.DeviceCommand.Control("light.nwt_lusf09_light", "on")) }
        live.open(Section.ROOMS, 0)
        until("rooms open") { sees("Tắt hết") }
        compose.onAllNodesWithText("Tắt hết").onFirst().performClick()
        until("all dark") { lamps("middle_light").none { it } && lamps("bedroom_fan").none { it } && !g.home.devices.value["bedroom_fan"]!!.on }
        until("undo offered") { sees("Hoàn tác") }
        compose.onAllNodesWithText("Hoàn tác").onFirst().performClick()
        until("as before") { lamps("middle_light") == listOf(true, false, false) && lamps("bedroom_fan") == listOf(true) && g.home.devices.value["bedroom_fan"]!!.on }
    }

    /** Closing a form with changes asks first, and nothing is written until Save. */
    @Test fun closingAFormWithChangesAsksFirst() {
        val g = liveHome()
        live.sheet = dev.hearth.app.ui.SheetRequest(640.dp) { close -> dev.hearth.app.ui.DeviceSettings("bedroom_fan", close) }
        until("form open") { sees("Chưa có gì thay đổi") }
        compose.onAllNodesWithText("6").onLast().performClick()
        until("marked unsaved") { sees("Có thay đổi chưa lưu") && live.sheetDirty }
        assertNull(g.config.config.value.device("bedroom_fan")!!.speedLevels)
        // A tap outside the form must ask instead of throwing the edit away.
        compose.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(width - 20f, 20f)); up() }
        until("asked") { live.confirm != null }
        assertNotNull(live.sheet)
        live.confirm = null
        until("question closed") { !sees("Bỏ các thay đổi?") }
        compose.onAllNodesWithText("Lưu").onFirst().performClick()
        until("saved") { g.config.config.value.device("bedroom_fan")!!.speedLevels == 6 && g.saves.state.value is dev.hearth.domain.SaveState.Saved }
        assertNull(live.sheet)
    }

    /** "Ctrl+Shift+S" passes through "Ctrl+S", which is also a ready-made choice. */
    @Test fun typingAKeyCombinationKeepsEveryLetter() {
        val g = liveHome()
        runBlocking { g.config.update { c -> c.copy(scenes = c.scenes.take(1).map { it.copy(steps = listOf(dev.hearth.model.Step.PcKeys("Alt+F9"))) }) } }
        live.open(Section.SCENES, 0)
        until("step listed") { sees("Nhấn Alt+F9 trên PC") }
        compose.onAllNodesWithText("Nhấn Alt+F9 trên PC").onFirst().performClick()
        until("editor open") { sees("Hoặc tổ hợp khác") }
        compose.onAllNodesWithText("Alt+F9").onLast().performTextClearance()
        "Ctrl+Shift+S".forEach { ch -> compose.onNode(androidx.compose.ui.test.isFocused()).performTextInput(ch.toString()) }
        until("typed") { sees("Ctrl+Shift+S") }
        compose.onAllNodesWithText("Lưu bước").onFirst().performClick()
        until("saved") { g.config.config.value.scenes[0].steps.single() == dev.hearth.model.Step.PcKeys("Ctrl+Shift+S") }
        assertEquals("Ctlr", dev.hearth.app.ui.unknownKey("Ctlr+S"))
        assertNull(dev.hearth.app.ui.unknownKey("Win+F12"))
    }

    @Test fun undoKeepsLaterEdits() {
        assertEquals(listOf("a", "b", "c", "new"), listOf("a", "c", "new").putBack("b", 1))
        assertEquals(listOf("a", "b"), listOf("a", "b").putBack("b", 0))
        assertEquals(listOf("b"), emptyList<String>().putBack("b", 4))
    }

    @Test fun pairQr() {
        val q = PairQr.parse("hearth://pair?h=192.168.1.20&t=100.64.0.5&p=7710&c=123456&s=abcd&n=Desk%20PC")!!
        assertEquals("192.168.1.20", q.lanHost)
        assertEquals("100.64.0.5", q.tsHost)
        assertEquals("123456", q.code)
        assertEquals("Desk PC", q.name)
        assertNull(PairQr.parse("https://example.com"))
    }
}
