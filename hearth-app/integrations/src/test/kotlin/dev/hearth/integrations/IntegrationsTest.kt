package dev.hearth.integrations

import dev.hearth.domain.DemoConfig
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.InMemorySecretVault
import dev.hearth.integrations.ha.HaClient
import dev.hearth.integrations.ha.HaHomeRepository
import dev.hearth.integrations.pc.BlynkClient
import dev.hearth.integrations.pc.WolSender
import dev.hearth.model.ActionAuth
import dev.hearth.model.CustomAction
import dev.hearth.model.DeviceCommand
import dev.hearth.model.FanLevels
import dev.hearth.model.ReconnectPolicy
import dev.hearth.model.SecretRef
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrationsTest {
    @Test
    fun magicPacketHasHeaderAndSixteenMacs() {
        val p = WolSender.magicPacket("AA:BB:CC:DD:EE:FF")
        assertEquals(102, p.size)
        assertTrue(p.take(6).all { it == 0xFF.toByte() })
        assertEquals(0xAA.toByte(), p[6]); assertEquals(0xFF.toByte(), p[101])
    }

    @Test
    fun haServiceMapping() {
        val cfg = InMemoryConfigRepository(DemoConfig.config)
        val repo = HaHomeRepository(TestScope(), HaClient(HttpClient(MockEngine { respond("") }), { "http://x" }, { "t" }), cfg, InMemorySecretVault(), { Backoff(ReconnectPolicy.GENTLE) })
        val lamp = cfg.config.value.device("desk_lamp")!!
        val (svc, data) = repo.serviceFor(lamp, "light", "light.desk_lamp", DeviceCommand.Brightness(40))
        assertEquals("light.turn_on", svc); assertEquals("40", data["brightness_pct"].toString())
        val ac = cfg.config.value.device("bedroom_ac")!!
        val (svc2, data2) = repo.serviceFor(ac, "scene", "scene.ac_on", DeviceCommand.Press("Tắt"))
        assertEquals("scene.turn_on", svc2); assertTrue(data2.toString().contains("scene.ac_off"))
        val fan = cfg.config.value.device("bedroom_fan")!!
        val (svc3, data3) = repo.serviceFor(fan, "fan", "fan.f", FanLevels.speed(3, 8))
        assertEquals("fan.set_percentage", svc3); assertEquals("37", data3["percentage"].toString())
        val (svc4, data4) = repo.serviceFor(fan, "fan", "fan.f", DeviceCommand.Oscillate(true))
        assertEquals("fan.oscillate", svc4); assertEquals("true", data4["oscillating"].toString())
        val (svc5, data5) = repo.serviceFor(fan, "fan", "fan.f", DeviceCommand.Control("select.screen", "Dim"))
        assertEquals("select.select_option", svc5); assertEquals("\"Dim\"", data5["option"].toString())
        assertEquals("light.turn_off", repo.serviceFor(fan, "fan", "fan.f", DeviceCommand.Control("light.fan", "off")).first)
        assertEquals("number.set_value", repo.serviceFor(fan, "fan", "fan.f", DeviceCommand.Control("number.favorite", "11")).first)
    }

    @Test
    fun anAgentThatDoesntKnowAppsAsksToBeUpdated() = runTest {
        fun agent(status: HttpStatusCode, body: String) = dev.hearth.integrations.pc.AgentClient(HttpClient(MockEngine { respond(body, status, headersOf("Content-Type", "application/json")) }), "https://pc:7710") { "t" }
        val old = runCatching { agent(HttpStatusCode.NotFound, "").apps() }.exceptionOrNull()!!.message!!
        assertTrue(old, "bản cũ" in old)
        val gone = runCatching { agent(HttpStatusCode.NotFound, """{"error":{"code":"not_found","message":"Không còn thấy Zalo trên PC."}}""").openApp("x", "Zalo") }.exceptionOrNull()!!.message
        assertEquals("Không còn thấy Zalo trên PC.", gone)
        assertEquals(1, agent(HttpStatusCode.OK, """{"asked":1,"stillOpen":1}""").closeApp("x", "Zalo").stillOpen)
        assertEquals(listOf("Zalo"), agent(HttpStatusCode.OK, """[{"id":"a","name":"Zalo","running":true}]""").apps().map { it.name })
    }

    @Test
    fun blynkWritesV0WithToken() = runTest {
        var seen = ""
        val http = HttpClient(MockEngine { req -> seen = req.url.toString(); respond("") })
        BlynkClient(http, { "https://blynk.cloud" }, { "TOKEN" }).write("V0", "1")
        assertTrue(seen, seen.startsWith("https://blynk.cloud/external/api/update?token=TOKEN&V0=1"))
    }

    @Test
    fun actionRunnerSendsVaultSecretAsBearer() = runTest {
        var auth: String? = null; var body = ""
        val http = HttpClient(MockEngine { req -> auth = req.headers[HttpHeaders.Authorization]; body = String(req.body.toByteArray()); respond("{\"ok\":1}", HttpStatusCode.OK, headersOf("Content-Type", "application/json")) })
        val runner = HttpActionRunner(http, InMemorySecretVault(mapOf("n8n" to "s3cret")))
        val r = runner.run(CustomAction("a", "A", url = "https://n8n.local/hook", auth = ActionAuth.Bearer(SecretRef("n8n")), body = "{\"x\":1}", successMessage = "ok"))
        assertTrue(r.ok); assertEquals("Bearer s3cret", auth); assertEquals("{\"x\":1}", body)
        assertTrue(runner.curl(CustomAction("a", "A", url = "https://n8n.local/hook", auth = ActionAuth.Bearer(SecretRef("n8n")))).contains("<n8n>"))
    }
}
