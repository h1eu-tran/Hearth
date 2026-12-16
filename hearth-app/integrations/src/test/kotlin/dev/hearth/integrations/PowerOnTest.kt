package dev.hearth.integrations

import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.InMemorySecretVault
import dev.hearth.integrations.ha.HaClient
import dev.hearth.integrations.ha.HaException
import dev.hearth.integrations.pc.BlynkClient
import dev.hearth.integrations.pc.RealPcRepository
import dev.hearth.model.BlynkPowerMethod
import dev.hearth.model.HearthConfig
import dev.hearth.model.PcConfig
import dev.hearth.model.ReconnectPolicy
import dev.hearth.model.StepStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerOnTest {
    private val mac = "aa-bb-cc-dd-ee-ff"
    private val calls = mutableListOf<String>()

    private fun TestScope.repo(pc: PcConfig, home: Boolean, ha: Boolean = true, blynk: Boolean = false, haWake: suspend () -> Unit = {}): RealPcRepository {
        val cfg = HearthConfig(pc = pc.copy(bootTimeoutSec = 0))
        val vault = InMemorySecretVault(if (ha) mapOf(cfg.connections.haToken.name to "t") else emptyMap())
        val http = HttpClient(MockEngine.create {
            // On the test's own clock, or the limit on each try runs out while the answer is on its way.
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { r -> r.url.parameters["V0"]?.takeIf { it.isNotEmpty() }?.let { calls += "blynk $it" }; respond("1") }
        })
        return RealPcRepository(
            backgroundScope, InMemoryConfigRepository(cfg), vault, BlynkClient(http, { "http://blynk" }, { if (blynk) "b" else null }),
            MutableStateFlow(home), { null }, { Backoff(ReconnectPolicy.GENTLE) }, lanWake = { _, m -> calls += "tablet $m" },
        ) { _, m -> calls += "ha $m"; haWake() }
    }

    private fun RealPcRepository.steps() = state.value.bootSteps.map { it.label to it.status }

    @Test
    fun away_home_assistant_alone_wakes_it_and_blynk_is_never_named() = runTest {
        val r = repo(PcConfig(wolMac = mac), home = false)
        r.powerOn()
        assertEquals(listOf("ha $mac"), calls)
        assertEquals("Gửi Wake-on-LAN qua Home Assistant" to StepStatus.DONE, r.steps().first())
        assertTrue(r.steps().none { "Blynk" in it.first || "tablet" in it.first })
    }

    @Test
    fun at_home_the_tablet_still_gets_through_when_home_assistant_does_not() = runTest {
        val refused = repo(PcConfig(wolMac = mac), home = true) { throw HaException("chưa có") }
        refused.powerOn()
        assertEquals(listOf("ha $mac", "tablet $mac"), calls)
        assertEquals(listOf(StepStatus.FAILED, StepStatus.DONE), refused.steps().take(2).map { it.second })
        assertEquals("chưa có", refused.state.value.bootSteps[0].detail)

        calls.clear()
        val silent = repo(PcConfig(wolMac = mac), home = true) { awaitCancellation() }
        silent.powerOn()
        assertEquals("a silent Home Assistant doesn't hold it up for good", listOf("ha $mac", "tablet $mac"), calls)
    }

    @Test
    fun blynk_is_used_when_set_up() = runTest {
        repo(PcConfig(wolMac = mac), home = true, blynk = true).powerOn()
        assertEquals(listOf("ha $mac", "tablet $mac", "blynk 1"), calls)
        calls.clear()
        repo(PcConfig(wolMac = mac, blynkMethod = BlynkPowerMethod.RELAY_PULSE), home = false, blynk = true).powerOn()
        assertEquals("the power button is pressed before anything else can start the PC", listOf("blynk 1", "blynk 0", "ha $mac"), calls)
    }

    @Test
    fun says_what_is_missing() = runTest {
        assertTrue("MAC" in repo(PcConfig(), home = true).powerOn().exceptionOrNull()!!.message!!)
        assertTrue("Home Assistant" in repo(PcConfig(wolMac = mac), home = false, ha = false).powerOn().exceptionOrNull()!!.message!!)
        val failed = repo(PcConfig(wolMac = mac), home = false) { throw HaException("chưa có tích hợp") }.powerOn()
        assertTrue("chưa có tích hợp" in failed.exceptionOrNull()!!.message!!)
    }

    @Test
    fun home_assistant_gets_its_own_wake_on_lan_action() = runTest {
        var seen = ""
        var status = HttpStatusCode.OK
        val ha = HaClient(HttpClient(MockEngine { r -> seen = r.url.encodedPath + " " + String(r.body.toByteArray()); respond("[]", status) }), { "http://ha:8123" }, { "t" })
        ha.wake(mac)
        assertEquals("""/api/services/wake_on_lan/send_magic_packet {"mac":"AA:BB:CC:DD:EE:FF"}""", seen)
        status = HttpStatusCode.BadRequest
        assertTrue("Wake on LAN" in runCatching { ha.wake(mac) }.exceptionOrNull()!!.message!!)
    }
}
