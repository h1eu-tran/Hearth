package dev.hearth.app

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.hearth.app.ui.HearthRoot
import dev.hearth.app.ui.PairQr
import dev.hearth.app.ui.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every section with demo data and saves a picture of each, so the layout can be checked from CI
 * without a device. Pictures land in app/build/outputs/roborazzi.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w1280dp-h800dp-land-mdpi")
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(section: Section) {
        val g = AppGraph(ApplicationProvider.getApplicationContext(), demo = true)
        compose.mainClock.autoAdvance = false
        compose.setContent { HearthRoot(g, systemReduceMotion = true, onRestart = {}, activity = null, initialSection = section) }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/${section.name.lowercase()}.png")
    }

    @Test fun home() = shot(Section.HOME)
    @Test fun pc() = shot(Section.PC)
    @Test fun rooms() = shot(Section.ROOMS)
    @Test fun scenes() = shot(Section.SCENES)
    @Test fun network() = shot(Section.NETWORK)
    @Test fun actions() = shot(Section.ACTIONS)
    @Test fun tablet() = shot(Section.TABLET)

    @Test fun pairQr() {
        val q = PairQr.parse("hearth://pair?h=192.168.1.20&t=100.64.0.5&p=7710&c=123456&s=abcd&n=Desk%20PC")!!
        assertEquals("192.168.1.20", q.lanHost)
        assertEquals("100.64.0.5", q.tsHost)
        assertEquals("123456", q.code)
        assertEquals("Desk PC", q.name)
        assertNull(PairQr.parse("https://example.com"))
    }
}
