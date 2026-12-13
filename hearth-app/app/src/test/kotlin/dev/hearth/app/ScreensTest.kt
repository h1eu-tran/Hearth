package dev.hearth.app

import org.junit.Assert.assertNotNull
import dev.hearth.app.ui.putBack
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.hearth.app.ui.HearthRoot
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
    @Test fun homeMore() = page("home_2", Section.HOME, 1)
    @Test fun pc() = page("pc_1", Section.PC)
    @Test fun pcRemote() = page("pc_2", Section.PC, 1)
    @Test fun pcLauncher() = page("pc_3", Section.PC, 2)
    @Test fun rooms() = page("rooms_1", Section.ROOMS)
    @Test fun rooms2() = page("rooms_2", Section.ROOMS, 1)
    @Test fun rooms3() = page("rooms_3", Section.ROOMS, 2)
    @Test fun scenes() = page("scenes_1", Section.SCENES)
    @Test fun scenesLook() = page("scenes_2", Section.SCENES, 1)
    @Test fun automations() = page("scenes_3", Section.SCENES, 2)
    @Test fun network() = page("network_1", Section.NETWORK)
    @Test fun networkDevices() = page("network_2", Section.NETWORK, 1)
    @Test fun actions() = page("actions_1", Section.ACTIONS)
    @Test fun actionEditor() = page("actions_2", Section.ACTIONS, 1)
    @Test fun tablet() = page("tablet_1", Section.TABLET)
    @Test fun tabletConnections() = page("tablet_2", Section.TABLET, 1)
    @Test fun tabletRooms() = page("tablet_3", Section.TABLET, 2)
    @Test fun tabletPc() = page("tablet_4", Section.TABLET, 3)
    @Test fun tabletSecurity() = page("tablet_5", Section.TABLET, 4)

    @Test fun homePcOff() = shot("state_home_pc_off", graph = off) { open(Section.HOME, 0) }
    @Test fun pcOff() = shot("state_pc_off", graph = off) { open(Section.PC, 0) }
    @Test fun remotePcOff() = shot("state_remote_pc_off", graph = off) { open(Section.PC, 1) }
    @Test fun pcBooting() = shot("state_pc_booting", graph = { g -> off(g); g.pcUntil(PcPower.BOOTING) { powerOn() } }) { open(Section.PC, 0) }
    @Test fun alerts() = shot("overlay_alerts") { alertsOpen = true }
    @Test fun palette() = shot("overlay_palette") { paletteOpen = true }
    @Test fun screensaver() = shot("overlay_rest") { resting = true }
    @Test fun deviceSheet() = shot("overlay_device") { g -> deviceSheet = g.config.config.value.devices.first { it.type == DeviceType.STRIP }.id }
    @Test fun confirm() = shot("overlay_confirm") { ask("Tắt PC?", "Các ứng dụng đang mở sẽ đóng lại.", "Tắt máy", hold = true, danger = true) {} }
    @Test fun homeBigText() = shot("big_home", fontScale = 1.15f) { open(Section.HOME, 0) }
    @Test fun pcBigText() = shot("big_pc", fontScale = 1.15f) { open(Section.PC, 0) }
    @Test fun roomsBigText() = shot("big_rooms", fontScale = 1.15f) { open(Section.ROOMS, 0) }
    @Test fun scenesBigText() = shot("big_scenes", fontScale = 1.15f) { open(Section.SCENES, 1) }

    @Test fun customize() = shot("edit_home", tap = "Tùy chỉnh") { open(Section.HOME, 0) }
    @Test fun stepEditor() = shot("edit_step", tap = "Đèn bàn: sáng 100%") { open(Section.SCENES, 0) }
    @Test fun automationEditor() = shot("edit_automation", tap = "Bật đèn cổng khi hoàng hôn") { open(Section.SCENES, 2) }

    /** A new tablet has no rooms, scenes or buttons yet. */
    private val empty: (AppGraph) -> Unit = { g -> runBlocking { g.config.update { HearthConfig() } } }

    @Test fun emptyHome() = shot("empty_home", graph = empty) { open(Section.HOME, 0) }
    @Test fun emptyRooms() = shot("empty_rooms", graph = empty) { open(Section.ROOMS, 0) }
    @Test fun emptyScenes() = shot("empty_scenes", graph = empty) { open(Section.SCENES, 0) }
    @Test fun emptyActions() = shot("empty_actions", graph = empty) { open(Section.ACTIONS, 0) }
    @Test fun emptyLauncher() = shot("empty_launcher", graph = empty) { open(Section.PC, 2) }

    private val live = ShellState()
    private fun liveHome(): AppGraph {
        val g = AppGraph(ApplicationProvider.getApplicationContext(), demo = true)
        compose.mainClock.autoAdvance = false
        compose.setContent { HearthRoot(g, systemReduceMotion = true, onRestart = {}, activity = null, shell = live) }
        compose.mainClock.advanceTimeBy(1_500)
        return g
    }
    private val holdToShutDown get() = compose.onAllNodesWithText("Giữ để tắt").onFirst()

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
