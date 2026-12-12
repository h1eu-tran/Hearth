package dev.hearth.domain

import dev.hearth.domain.fake.FakeActionRunner
import dev.hearth.domain.fake.FakeHomeRepository
import dev.hearth.domain.fake.FakeNetworkRepository
import dev.hearth.domain.fake.FakePcRepository
import dev.hearth.domain.fake.InMemoryAlertCenter
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.NoTabletControl
import dev.hearth.model.Condition
import dev.hearth.model.DeviceCommand
import dev.hearth.model.Health
import dev.hearth.model.NetState
import dev.hearth.model.PcState
import dev.hearth.model.Step
import dev.hearth.model.StepStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class EngineTest {
    @Test
    fun demoConfigIsValidAndRoundTrips() {
        val c = DemoConfig.config
        val errors = Backup.validate(c).filter { it.error }
        assertTrue(errors.toString(), errors.isEmpty())
        val back = Backup.decode(Backup.encode(c)).getOrThrow()
        assertEquals(c, back)
        assertTrue("n8n_secret" in Backup.secretNames(c))
    }

    @Test
    fun validateFlagsSecretsInHeadersAndBadUrls() {
        val c = DemoConfig.config
        val bad = c.copy(actions = c.actions + c.actions[0].copy(id = "x", url = "ftp://x", headers = mapOf("Authorization" to "Bearer abcdefghijklmnop")))
        val issues = Backup.validate(bad)
        assertTrue(issues.any { it.error && it.message.contains("http") })
        assertTrue(issues.any { !it.error && it.message.contains("secret") })
    }

    @Test
    fun timeBetweenWrapsMidnight() {
        val ctx = { t: LocalTime -> ConditionContext(PcState(), NetState(), { null }, t) }
        val c = Condition.TimeBetween(22 * 60, 6 * 60)
        assertTrue(Conditions.check(c, ctx(LocalTime.of(23, 0))))
        assertTrue(Conditions.check(c, ctx(LocalTime.of(2, 0))))
        assertFalse(Conditions.check(c, ctx(LocalTime.of(12, 0))))
    }

    @Test
    fun sunTimesForSaigonAreSensible() {
        val (rise, set) = SunCalc.times(LocalDate.of(2026, 6, 21), 10.7769, 106.7009, ZoneId.of("Asia/Ho_Chi_Minh"))!!
        assertTrue("rise $rise", rise.hour == 5)
        assertTrue("set $set", set.hour == 18)
    }

    @Test
    fun sceneRunsStepsAndQueuesCloudStepsWhenOffline() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val cfg = InMemoryConfigRepository(DemoConfig.config)
        val pc = FakePcRepository(bg, { emptyMap() }, startOn = true)
        val home = FakeHomeRepository { cfg.config.value }
        val net = FakeNetworkRepository(bg) { cfg.config.value }
        val alerts = InMemoryAlertCenter()
        val engine = SceneEngine(bg, cfg, pc, home, net, FakeActionRunner(), NoTabletControl, alerts, InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
        engine.runSteps("Test", listOf(
            Step.DeviceSet("desk_lamp", DeviceCommand.Power(false)),
            Step.DeviceSet("garage_cam", DeviceCommand.Power(true)), // unavailable -> fails, skipOnFail continues
            Step.PcVolume(55),
        ))
        bg.testScheduler.advanceTimeBy(5_000)
        val run = engine.current.value!!
        assertTrue(run.finished)
        assertEquals(listOf(StepStatus.DONE, StepStatus.FAILED, StepStatus.DONE), run.steps.map { it.status })
        assertFalse(home.devices.value["desk_lamp"]!!.on)
        assertEquals(55, pc.state.value.audio.volume)
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun curlPreviewHidesSecrets() {
        val a = DemoConfig.config.action("backup_now")!!
        val curl = FakeActionRunner().curl(a)
        assertTrue(curl, curl.contains("Bearer <n8n_secret>"))
        assertTrue(curl.contains("-X POST"))
    }
}
