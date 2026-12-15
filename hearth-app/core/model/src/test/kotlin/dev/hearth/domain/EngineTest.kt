package dev.hearth.domain

import dev.hearth.model.Schedule
import dev.hearth.domain.fake.FakeActionRunner
import dev.hearth.domain.fake.FakeHomeRepository
import dev.hearth.domain.fake.FakeNetworkRepository
import dev.hearth.domain.fake.FakePcRepository
import dev.hearth.domain.fake.InMemoryAlertCenter
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.NoTabletControl
import dev.hearth.model.Automation
import dev.hearth.model.AutomationAction
import dev.hearth.model.Battery
import dev.hearth.model.Condition
import dev.hearth.model.DeviceCommand
import dev.hearth.model.Health
import dev.hearth.model.HomeLayout
import dev.hearth.model.NetState
import dev.hearth.model.PcState
import dev.hearth.model.Scene
import dev.hearth.model.StateOp
import dev.hearth.model.SceneRunState
import dev.hearth.model.Step
import dev.hearth.model.StepRun
import dev.hearth.model.StepStatus
import dev.hearth.model.Trigger
import dev.hearth.model.WidgetKind
import dev.hearth.model.WidgetSlot
import dev.hearth.model.idempotent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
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
    fun aReadingHoldsOnlyWhenTheNumberIsKnown() {
        val ctx = ConditionContext(PcState(), NetState(), { null }, LocalTime.NOON, measure = { id, m -> if (id == "purifier" && m == dev.hearth.model.Measure.PM25) 60.0 else null })
        assertTrue(Conditions.check(Condition.ReadingIs("purifier", dev.hearth.model.Measure.PM25, above = true, value = 50.0), ctx))
        assertFalse(Conditions.check(Condition.ReadingIs("purifier", dev.hearth.model.Measure.PM25, above = false, value = 50.0), ctx))
        // No temperature from it, so neither above nor below.
        assertFalse(Conditions.check(Condition.ReadingIs("purifier", dev.hearth.model.Measure.TEMPERATURE, above = true, value = 0.0), ctx))
        assertFalse(Conditions.check(Condition.ReadingIs("purifier", dev.hearth.model.Measure.TEMPERATURE, above = false, value = 99.0), ctx))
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
    fun aFailedStepIsTriedAgainAsOftenAsTheSceneSays() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val cfg = InMemoryConfigRepository(DemoConfig.config)
        val home = FakeHomeRepository { cfg.config.value }
        val engine = SceneEngine(bg, cfg, FakePcRepository(bg), home, FakeNetworkRepository(bg) { cfg.config.value }, FakeActionRunner(), NoTabletControl, InMemoryAlertCenter(), InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
        val cam = Step.DeviceSet("garage_cam", DeviceCommand.Power(true)) // unavailable, so it fails
        // It comes back between two tries: the step works on the retry.
        engine.run(Scene("r", "Retry", steps = listOf(cam), skipOnFail = false, retries = 2))
        bg.testScheduler.advanceTimeBy(500)
        assertEquals(StepStatus.RUNNING, engine.current.value!!.steps.single().status)
        assertTrue(engine.current.value!!.steps.single().detail.orEmpty().startsWith("Retry 1 of 2"))
        home.set("garage_cam") { it.copy(available = true) }
        bg.testScheduler.advanceTimeBy(5_000)
        assertEquals(StepStatus.DONE, engine.current.value!!.steps.single().status)
        assertEquals("Worked on retry 1", engine.current.value!!.steps.single().detail)
        // Gone for good: it fails only after its last try.
        home.set("garage_cam") { it.copy(available = false) }
        engine.run(Scene("r", "Retry", steps = listOf(cam, Step.PcVolume(40)), skipOnFail = false, retries = 1))
        bg.testScheduler.advanceTimeBy(1_000)
        assertFalse(engine.current.value!!.finished)
        bg.testScheduler.advanceTimeBy(5_000)
        val run = engine.current.value!!
        assertTrue(run.finished)
        assertEquals(listOf(StepStatus.FAILED, StepStatus.SKIPPED), run.steps.map { it.status })
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun ifRunsOneSideAndLooksOnlyWhenItsTurnComes() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val cfg = InMemoryConfigRepository(DemoConfig.config)
        val home = FakeHomeRepository { cfg.config.value }
        fun engine() = SceneEngine(bg, cfg, FakePcRepository(bg), home, FakeNetworkRepository(bg) { cfg.config.value }, FakeActionRunner(), NoTabletControl, InMemoryAlertCenter(), InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
        val lampOff = Condition.DeviceIs("desk_lamp", false)
        val steps = listOf(
            Step.DeviceSet("desk_lamp", DeviceCommand.Power(false)), // the "if" has to see this
            Step.If(listOf(lampOff, Condition.PcIs(true)), listOf(Step.PcVolume(31), Step.If(listOf(Condition.PcIs(false)), listOf(Step.PcVolume(99)))), listOf(Step.PcVolume(77))),
            Step.If(listOf(Condition.PcIs(false)), listOf(Step.PcVolume(88)), listOf(Step.Delay(1))),
            Step.Notice("end"),
        )
        home.send("desk_lamp", DeviceCommand.Power(true))
        val e = engine()
        e.runSteps("If", steps)
        bg.testScheduler.advanceTimeBy(10_000)
        val run = e.current.value!!
        assertTrue(run.finished)
        assertEquals(listOf(run.steps[0].label to 0, "Yes: ${cfg.config.value.device("desk_lamp")!!.name} is off and PC is on" to 0, "PC volume 31%" to 1, "No: PC is off" to 1, "No: PC is off" to 0, "Wait 1s" to 1, "Notify “end”" to 0), run.steps.map { it.label to it.depth })
        assertEquals("an if with nothing to do is passed over", listOf(StepStatus.DONE, StepStatus.DONE, StepStatus.DONE, StepStatus.SKIPPED, StepStatus.DONE, StepStatus.DONE, StepStatus.DONE), run.steps.map { it.status })
        assertEquals(steps, Backup.decode(Backup.encode(cfg.config.value.copy(scenes = listOf(Scene("c", "Custom", steps = steps))))).getOrThrow().scenes.single().steps)
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun aFailureInsideAnIfStopsASceneThatStopsOnErrors() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val cfg = InMemoryConfigRepository(DemoConfig.config)
        val e = SceneEngine(bg, cfg, FakePcRepository(bg), FakeHomeRepository { cfg.config.value }, FakeNetworkRepository(bg) { cfg.config.value }, FakeActionRunner(), NoTabletControl, InMemoryAlertCenter(), InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
        val cam = Step.DeviceSet("garage_cam", DeviceCommand.Power(true)) // unavailable
        e.run(Scene("x", "X", steps = listOf(Step.If(listOf(Condition.PcIs(true)), listOf(cam, Step.PcVolume(5))), Step.PcVolume(6)), skipOnFail = false))
        bg.testScheduler.advanceTimeBy(5_000)
        assertEquals(listOf(StepStatus.DONE, StepStatus.FAILED, StepStatus.SKIPPED, StepStatus.SKIPPED), e.current.value!!.steps.map { it.status })
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun aRestartGoesOnAfterAnIfButNeverFromInsideOne() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val scene = Scene("x", "X", steps = listOf(Step.If(listOf(Condition.PcIs(true)), listOf(Step.Delay(1), Step.PcVolume(5))), Step.PcVolume(6), Step.PcVolume(7)))
        val cfg = InMemoryConfigRepository(DemoConfig.config.copy(scenes = listOf(scene)))
        suspend fun after(vararg done: StepStatus): List<String>? {
            val store = InMemorySceneRunStore()
            val rows = listOf("if" to 0, "wait" to 1, "5" to 1, "6" to 0, "7" to 0)
            store.save(SceneRunState("r", "x", "X", rows.mapIndexed { i, (l, d) -> StepRun(l, done.getOrElse(i) { StepStatus.PENDING }, depth = d) }, startedMs = 0))
            val e = SceneEngine(bg, cfg, FakePcRepository(bg), FakeHomeRepository { cfg.config.value }, FakeNetworkRepository(bg) { cfg.config.value }, FakeActionRunner(), NoTabletControl, InMemoryAlertCenter(), store, DefaultStepLabeler { cfg.config.value })
            e.recover()
            return e.current.value?.steps?.map { it.label }
        }
        val ok = StepStatus.DONE
        assertEquals(listOf("PC volume 7%"), after(ok, ok, ok, ok))
        assertEquals("a failed step isn't done again", listOf("PC volume 7%"), after(ok, ok, StepStatus.FAILED, ok))
        assertEquals(listOf("PC volume 6%", "PC volume 7%"), after(ok, ok, ok))
        assertEquals(null, after(ok, ok))
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun appStepsOpenAndCloseOnThePcAndDontWaitForOneThatIsOff() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val cfg = InMemoryConfigRepository(DemoConfig.config)
        val home = FakeHomeRepository { cfg.config.value }
        val net = FakeNetworkRepository(bg) { cfg.config.value }
        fun engine(pc: PcRepository) = SceneEngine(bg, cfg, pc, home, net, FakeActionRunner(), NoTabletControl, InMemoryAlertCenter(), InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
        val on = FakePcRepository(bg)
        engine(on).runSteps("Apps", listOf(Step.OpenApp("app_zalo", "Zalo"), Step.CloseApp("app_spotify", "Spotify")))
        testScheduler.advanceTimeBy(2_000)
        assertEquals(listOf("VS Code", "Zalo"), on.state.value.openApps!!.map { it.name })

        val off = engine(FakePcRepository(bg, startOn = false))
        off.runSteps("Off", listOf(Step.CloseApp("app_spotify", "Spotify")))
        testScheduler.advanceTimeBy(1_000)
        assertEquals(listOf(StepStatus.DONE), off.current.value!!.steps.map { it.status })
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun customStepsReachThePcHomeAssistantAndTheTablet() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val cfg = InMemoryConfigRepository(DemoConfig.config)
        val home = FakeHomeRepository { cfg.config.value }
        val alerts = InMemoryAlertCenter()
        fun engine(pc: PcRepository) = SceneEngine(bg, cfg, pc, home, FakeNetworkRepository(bg) { cfg.config.value }, FakeActionRunner(), NoTabletControl, alerts, InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
        val pc = FakePcRepository(bg)
        val steps = listOf(
            Step.OpenLink("https://example.com"), Step.PcKeys("Ctrl+S"), Step.PcText("hello"), Step.PcMedia(MediaCmd.NEXT),
            Step.HaRun("script.water_plants", "Water"), Step.HaRun("notify.iphone", "iPhone", "Hi"), Step.Notice("Done"),
        )
        val on = engine(pc)
        on.runSteps("Custom", steps)
        testScheduler.advanceTimeBy(10_000)
        assertEquals(steps.map { StepStatus.DONE }, on.current.value!!.steps.map { it.status })
        assertEquals("Chrome", pc.state.value.foreground)
        assertEquals(listOf("script.water_plants", "notify.iphone Hi"), home.ran)
        assertTrue(alerts.activity.value.any { it.text.contains("Done") } || alerts.alerts.value.any { it.title == "Done" })
        assertEquals(steps, Backup.decode(Backup.encode(cfg.config.value.copy(scenes = listOf(Scene("c", "Custom", steps = steps))))).getOrThrow().scenes.single().steps)
        assertTrue("doing them twice is not the same as once", steps.none { it.idempotent })
        bg.coroutineContext.cancelChildren()
    }

    /** Sets one automation up and counts how often it goes off. */
    private fun fires(trigger: Trigger, change: suspend (AutomationEngine, FakeHomeRepository, FakePcRepository, MutableStateFlow<Battery?>, count: () -> Int) -> Unit) = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val cfg = InMemoryConfigRepository(DemoConfig.config.copy(automations = listOf(Automation("t", "T", trigger = trigger, action = AutomationAction.Alert("T"), cooldownMin = 0))))
        assertEquals(cfg.config.value, Backup.decode(Backup.encode(cfg.config.value)).getOrThrow())
        val pc = FakePcRepository(bg)
        val home = FakeHomeRepository { cfg.config.value }
        val net = FakeNetworkRepository(bg) { cfg.config.value }
        val alerts = InMemoryAlertCenter()
        val battery = MutableStateFlow<Battery?>(null)
        val scenes = SceneEngine(bg, cfg, pc, home, net, FakeActionRunner(), NoTabletControl, alerts, InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
        val engine = AutomationEngine(bg, cfg, pc, home, net, scenes, alerts, MutableStateFlow(0L), battery = battery)
        engine.checkChanges()
        change(engine, home, pc, battery) { engine.checkChanges(); alerts.activity.value.count { it.text == "Automation: T" } }
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun aRestoredFileDoesNotActOnThePcByItself() {
        val type = Step.PcText("calc")
        val c = DemoConfig.config.copy(
            scenes = listOf(Scene("s", "Typing", steps = listOf(type), schedule = Schedule(true, 60)), Scene("l", "Lamp", steps = listOf(Step.Delay(1)), schedule = Schedule(true, 60))),
            automations = listOf(
                Automation("a", "Runs it", trigger = Trigger.InternetBack, action = AutomationAction.RunScene("s")), Automation("b", "Steps", trigger = Trigger.InternetBack, action = AutomationAction.RunSteps(listOf(Step.PcKeys("Win+R")))),
                Automation("c", "Harmless", trigger = Trigger.InternetBack, action = AutomationAction.Alert("x")),
                Automation("d", "Button", trigger = Trigger.InternetBack, action = AutomationAction.RunSteps(listOf(Step.RunAction("x")))),
                Automation("e", "Hidden", trigger = Trigger.InternetBack, action = AutomationAction.RunSteps(listOf(Step.If(listOf(Condition.PcIs(true)), otherwise = listOf(Step.If(emptyList(), listOf(Step.PcKeys("Win+R")))))))),
            ),
        )
        val (safe, names) = Backup.paused(c)
        assertEquals(listOf("Typing", "Runs it", "Steps", "Button", "Hidden"), names)
        assertEquals(listOf(false, true), safe.scenes.map { it.schedule!!.enabled })
        assertEquals(listOf(false, false, true, false, false), safe.automations.map { it.enabled })
    }

    @Test
    fun comingHomeFiresOnceAndNotAfterAReconnect() = fires(Trigger.HaState("person.hieu", "Hiếu", StateOp.IS, "home")) { _, home, _, _, count ->
        fun at(s: String?) { home.followed.value = if (s == null) emptyMap() else mapOf("person.hieu" to s) }
        assertEquals("already home at the start", 0, count())
        at("not_home"); assertEquals(0, count())
        at("unavailable"); assertEquals(0, count())
        at("home"); assertEquals(1, count())
        at("unknown"); assertEquals(1, count())
        at("home"); assertEquals("a dropout is not an arrival", 1, count())
        at("not_home"); count()
        at(null); count()
        at("home"); assertEquals("nobody knows what happened while offline", 1, count())
    }

    @Test
    fun aReadingFiresWhenItCrossesTheLine() = fires(Trigger.HaState("sensor.pm", "PM2.5", StateOp.ABOVE, "35,5")) { _, home, _, _, count ->
        fun at(s: String) { home.followed.value = mapOf("sensor.pm" to s) }
        at("30"); assertEquals(0, count())
        at("35.5"); assertEquals(0, count())
        at("36"); assertEquals(1, count())
        at("80"); assertEquals(1, count())
        at("20"); count()
        at("40"); assertEquals(2, count())
    }

    @Test
    fun appsDevicesAndTheBatteryFireOnChange() {
        fires(Trigger.PcAppChanged("app_zalo", "Zalo")) { _, _, pc, _, count ->
            assertEquals(0, count())
            pc.openApp("app_zalo", "Zalo"); assertEquals(1, count())
            pc.closeApp("app_zalo", "Zalo"); assertEquals(1, count())
        }
        fires(Trigger.PcAppChanged("app_spotify", "Spotify", opened = false)) { _, _, pc, _, count ->
            pc.closeApp("app_spotify", "Spotify"); assertEquals(1, count())
        }
        fires(Trigger.DeviceSwitched("desk_lamp", on = false)) { _, home, _, _, count ->
            home.send("desk_lamp", DeviceCommand.Power(false)); assertEquals(1, count())
        }
        fires(Trigger.DeviceSwitched("desk_lamp", on = false)) { _, home, _, _, count ->
            home.set("desk_lamp") { it.copy(on = false, unsure = true) }; assertEquals("only a guess", 0, count())
            home.set("desk_lamp") { it.copy(on = true, unsure = false) }; assertEquals("it never went off", 0, count())
            home.set("desk_lamp") { it.copy(on = false, unsure = false) }; assertEquals(1, count())
        }
        fires(Trigger.TabletBattery(20)) { _, _, _, battery, count ->
            battery.value = Battery(15, false); assertEquals("already low at the start", 0, count())
            battery.value = Battery(60, true); count()
            battery.value = Battery(20, false); assertEquals(1, count())
            battery.value = Battery(19, false); assertEquals(1, count())
        }
        fires(Trigger.TabletCharging(true)) { _, _, _, battery, count ->
            battery.value = Battery(50, false); count()
            battery.value = Battery(50, true); assertEquals(1, count())
        }
    }

    /** Ticks the engine on Monday 15 June 2026 at 08:30 and says which scene ran. */
    private fun sceneAt0830(change: (Scene) -> Scene): String? {
        var ran: String? = null
        runTest {
            val bg = TestScope(StandardTestDispatcher(testScheduler))
            val demo = DemoConfig.config
            val cfg = InMemoryConfigRepository(demo.copy(automations = emptyList(), scenes = demo.scenes.filter { it.id == "work" }.map(change)))
            val pc = FakePcRepository(bg, { emptyMap() }, startOn = true)
            val home = FakeHomeRepository { cfg.config.value }
            val net = FakeNetworkRepository(bg) { cfg.config.value }
            val alerts = InMemoryAlertCenter()
            val zone = ZoneId.of("Asia/Ho_Chi_Minh")
            val clock = object : Clock { override fun nowMs() = LocalDateTime.of(2026, 6, 15, 8, 30).atZone(zone).toInstant().toEpochMilli() }
            val scenes = SceneEngine(bg, cfg, pc, home, net, FakeActionRunner(), NoTabletControl, alerts, InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
            val engine = AutomationEngine(bg, cfg, pc, home, net, scenes, alerts, MutableStateFlow(0L), clock, zone)
            engine.tick()
            ran = scenes.current.value?.sceneId
            engine.tick()
            assertEquals("runs once for its time", if (ran == null) 0 else 1, alerts.activity.value.count { it.text.contains("theo lịch") })
            bg.coroutineContext.cancelChildren()
        }
        return ran
    }

    @Test
    fun sceneScheduleRunsTheScene() {
        assertEquals("work", sceneAt0830 { it })
        assertEquals(null, sceneAt0830 { it.copy(schedule = it.schedule!!.copy(enabled = false)) })
        assertEquals("not on Mondays", null, sceneAt0830 { it.copy(schedule = it.schedule!!.copy(days = setOf(6, 7))) })
        assertEquals("condition not met", null, sceneAt0830 { it.copy(conditions = listOf(Condition.PcIs(false))) })
    }

    private class Rig(bg: TestScope, list: List<Scene>) {
        val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
        var now: LocalDateTime = LocalDateTime.of(2026, 6, 15, 8, 30)
        val cfg = InMemoryConfigRepository(DemoConfig.config.copy(automations = emptyList(), scenes = list))
        private val home = FakeHomeRepository { cfg.config.value }
        private val alerts = InMemoryAlertCenter()
        private val pc = FakePcRepository(bg, { emptyMap() }, startOn = true)
        private val net = FakeNetworkRepository(bg) { cfg.config.value }
        private val clock = object : Clock { override fun nowMs() = now.atZone(zone).toInstant().toEpochMilli() }
        val scenes = SceneEngine(bg, cfg, pc, home, net, FakeActionRunner(), NoTabletControl, alerts, InMemorySceneRunStore(), DefaultStepLabeler { cfg.config.value })
        val engine = AutomationEngine(bg, cfg, pc, home, net, scenes, alerts, MutableStateFlow(0L), clock, zone)
        fun count(text: String) = alerts.activity.value.count { it.text == text }
    }

    private fun lamp(id: String, name: String, device: String, wait: Int = 5) = Scene(
        id, name, steps = listOf(Step.Delay(wait), Step.DeviceSet(device, DeviceCommand.Power(false))), schedule = Schedule(true, 8 * 60 + 30),
    )

    @Test
    fun twoScenesAtTheSameMinuteBothFinish() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val rig = Rig(bg, listOf(lamp("a", "A", "desk_lamp"), lamp("b", "B", "desk_strip")))
        rig.engine.tick()
        testScheduler.advanceTimeBy(20_000)
        assertEquals(1, rig.count("Ran A"))
        assertEquals(1, rig.count("Ran B"))
        assertEquals(0, rig.count("Cancelled A"))
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun aScheduleWaitsForASceneStartedByHand() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val rig = Rig(bg, listOf(lamp("a", "A", "desk_lamp")))
        rig.scenes.run(lamp("hand", "Hand", "desk_strip", wait = 8))
        testScheduler.advanceTimeBy(1_000)
        rig.engine.tick()
        testScheduler.advanceTimeBy(20_000)
        assertEquals(1, rig.count("Ran Hand"))
        assertEquals(1, rig.count("Ran A"))
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun aReplacedSceneNeverMarksTheNewOneAsStopped() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val rig = Rig(bg, emptyList())
        rig.scenes.run(lamp("one", "One", "desk_lamp"))
        testScheduler.advanceTimeBy(1_000)
        rig.scenes.run(lamp("two", "Two", "desk_lamp"))
        testScheduler.advanceTimeBy(1_000)
        assertEquals("two", rig.scenes.current.value!!.sceneId)
        assertFalse(rig.scenes.current.value!!.cancelled)
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun movingAScheduleToLaterTheSameDayRunsItAgain() = runTest {
        val bg = TestScope(StandardTestDispatcher(testScheduler))
        val rig = Rig(bg, listOf(lamp("a", "A", "desk_lamp")))
        rig.engine.tick()
        testScheduler.advanceTimeBy(10_000)
        rig.cfg.update { c -> c.copy(scenes = c.scenes.map { it.copy(schedule = Schedule(true, 20 * 60)) }) }
        rig.now = rig.now.withHour(20).withMinute(0)
        rig.engine.tick()
        testScheduler.advanceTimeBy(10_000)
        assertEquals(2, rig.count("Ran A"))
        bg.coroutineContext.cancelChildren()
    }

    @Test
    fun sunTimesStayOnTheDayAskedFor() {
        val day = LocalDate.of(2026, 6, 21)
        for ((zone, lat, lon) in listOf(Triple("Asia/Ho_Chi_Minh", 10.7769, 106.7009), Triple("America/New_York", 40.71, -74.0))) {
            val (rise, set) = SunCalc.times(day, lat, lon, ZoneId.of(zone))!!
            assertEquals(zone, day, rise.toLocalDate())
            assertEquals(zone, day, set.toLocalDate())
        }
    }

    @Test
    fun theNoteSurvivesSwappingItsCardAndResetting() {
        val i = HomeLayout.DEFAULT_SLOTS.indexOfFirst { it.kind == WidgetKind.NOTE }
        val written = HomeLayout().with(i, WidgetSlot(WidgetKind.NOTE, "Mua sữa"))
        val swapped = written.with(i, WidgetSlot(WidgetKind.CLOCK))
        assertEquals("Mua sữa", swapped.with(i, WidgetSlot(WidgetKind.NOTE)).shown[i].arg)
        assertEquals("Mua sữa", swapped.reset().shown[i].arg)
        assertEquals("Mua sữa", written.reset().shown[i].arg)
        // Clearing it on purpose stays cleared.
        val cleared = written.with(i, WidgetSlot(WidgetKind.NOTE, ""))
        assertEquals("", cleared.with(i, WidgetSlot(WidgetKind.CLOCK)).with(i, WidgetSlot(WidgetKind.NOTE)).shown[i].arg.orEmpty())
    }

    @Test
    fun oldHomeLayoutKeepsItsNoteAndAlwaysFillsEveryPlace() {
        val old = """{"schema":1,"home":{"pages":[[{"kind":"PC","span":2}],[{"kind":"NOTE","span":1,"arg":"Mua sữa"}]],"tilesPerPage":6}}"""
        val home = Backup.decode(old).getOrThrow().home
        assertEquals(HomeLayout.SLOTS, home.shown.size)
        assertEquals("Mua sữa", home.shown.first { it.kind == WidgetKind.NOTE }.arg)
        val swapped = home.with(0, WidgetSlot(WidgetKind.CLIMATE))
        assertEquals(WidgetKind.CLIMATE, swapped.shown[0].kind)
        assertEquals("Mua sữa", swapped.shown.first { it.kind == WidgetKind.NOTE }.arg)
        assertEquals(HomeLayout.SLOTS, HomeLayout(slots = listOf(WidgetSlot(WidgetKind.PC))).shown.size)
    }

    @Test
    fun curlPreviewHidesSecrets() {
        val a = DemoConfig.config.action("backup_now")!!
        val curl = FakeActionRunner().curl(a)
        assertTrue(curl, curl.contains("Bearer <n8n_secret>"))
        assertTrue(curl.contains("-X POST"))
    }
}
