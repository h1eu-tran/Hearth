package dev.hearth.integrations

import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import dev.hearth.model.Trigger
import dev.hearth.model.AutomationAction
import dev.hearth.model.Automation
import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.InMemorySecretVault
import dev.hearth.integrations.ha.HaClient
import dev.hearth.integrations.ha.HaHomeRepository
import dev.hearth.integrations.ha.HaImport
import dev.hearth.integrations.ha.HaRegDevice
import dev.hearth.integrations.ha.HaRegEntity
import dev.hearth.integrations.ha.HaRegistry
import dev.hearth.integrations.ha.HaState
import dev.hearth.integrations.ha.HaTidy
import dev.hearth.integrations.ha.RegistryReader
import dev.hearth.model.Condition
import dev.hearth.model.ControlKind
import dev.hearth.model.Device
import dev.hearth.model.DeviceChannel
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.ReconnectPolicy
import dev.hearth.model.Scene
import dev.hearth.model.SceneButton
import dev.hearth.model.Step
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.content.TextContent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A four-gang Tuya switch, a Lumias fan with a lamp and a Xiaomi purifier, filed the way Home Assistant really files them. */
class HaTidyTest {
    @Test
    fun home_assistants_own_automations_are_listed_and_switched_there() = runTest {
        val sent = mutableListOf<String>()
        val http = HttpClient(MockEngine { r ->
            if (r.url.encodedPath == "/api/states") respond("""[
                {"entity_id":"automation.b","state":"off","attributes":{"friendly_name":"Tưới cây","last_triggered":null}},
                {"entity_id":"automation.a","state":"on","attributes":{"friendly_name":"Đèn hiên","last_triggered":"2026-12-16T11:00:00+00:00"}},
                {"entity_id":"automation.c","state":"unavailable","attributes":{"friendly_name":"Hỏng"}},
                {"entity_id":"light.x","state":"on"}
            ]""") else { sent += r.url.encodedPath + " " + (r.body as? TextContent)?.text; respond("[]") }
        })
        val cfg = InMemoryConfigRepository(HearthConfig())
        val repo = HaHomeRepository(backgroundScope, HaClient(http, { "http://x" }, { "t" }), cfg, InMemorySecretVault(), { Backoff(ReconnectPolicy.GENTLE) })
        repo.things()
        val all = repo.automations.value.associateBy { it.id }
        assertEquals(setOf("automation.a", "automation.b", "automation.c"), all.keys)
        assertTrue(all.getValue("automation.a").enabled); assertFalse(all.getValue("automation.b").enabled)
        assertEquals(java.time.Instant.parse("2026-12-16T11:00:00Z").toEpochMilli(), all.getValue("automation.a").lastRunMs)
        assertNull(all.getValue("automation.b").lastRunMs)
        assertFalse(all.getValue("automation.c").available)
        assertTrue("never copied, or it would run twice", cfg.config.value.automations.isEmpty())

        assertTrue(repo.setAutomation("automation.a", false).isSuccess)
        assertTrue(repo.runThing("automation.a").isSuccess)
        assertEquals(listOf("/api/services/automation/turn_off {\"entity_id\":\"automation.a\"}", "/api/services/automation/trigger {\"entity_id\":\"automation.a\"}"), sent)

        repo.forget("automation.b")
        assertFalse(repo.automations.value.any { it.id == "automation.b" })
    }

    private fun st(id: String, name: String, value: String, vararg attrs: Pair<String, List<String>>) = HaState(
        id, value, buildJsonObject { put("friendly_name", JsonPrimitive(name)); attrs.forEach { (k, v) -> put(k, JsonArray(v.map { JsonPrimitive(it) })) } },
    )
    private val fan = "fan.lusf09_s_2_fan"
    private val lamp = "light.lusf09_s_3_indicator_light"
    private val swing = "switch.lusf09_vertical_swing_p_2_6"
    private val angle = "switch.lusf09_vertical_angle_p_2_7"
    private val air = "fan.vb4_s_2_air_purifier"
    private val ion = "switch.vb4_anion_p_2_6"
    private fun ch(n: Int) = "switch.bedroom_channel_${n}_switch"

    private val states = listOf(
        st(fan, "Lumias F09  Fan  fan", "on"), st(lamp, "Lumias F09  Fan  Light", "on", "supported_color_modes" to listOf("onoff")),
        st(swing, "Lumias F09  Fan  fan Vertical", "off"), st(angle, "Lumias F09  Fan  fan Vertical Angle", "off"),
        st(air, "Xiaomi Smart Air Purifier 4 Pro  Air Purifier", "on"), st(ion, "Xiaomi Smart Air Purifier 4 Pro  Air Purifier Negative ion", "on"),
        st(ch(1), "Đèn Bếp Switch", "off"), st(ch(2), "Vô dụng Switch", "off"), st(ch(3), "Đèn Bàn Switch", "on"), st(ch(4), "Đèn Giữa Switch", "off"),
    ).associateBy { it.entity_id }

    private fun ent(id: String, device: String, name: String?, category: String? = null) = HaRegEntity(id, device, null, name, category, false)
    private val registry = HaRegistry(
        listOf(
            ent(fan, "f", " fan"), ent(lamp, "f", " Light", "config"), ent(swing, "f", " fan Vertical"), ent(angle, "f", " fan Vertical Angle"),
            ent(air, "p", " Air Purifier"), ent(ion, "p", " Air Purifier Negative ion"),
            ent(ch(1), "c1", "Switch"), ent(ch(2), "c2", "Switch"), ent(ch(3), "c3", "Switch"), ent(ch(4), "c4", "Switch"),
        ).associateBy { it.entityId },
        listOf(
            HaRegDevice("f", "Lumias F09  Fan", "b", "nwt.fan.lusf09"), HaRegDevice("p", "Xiaomi Smart Air Purifier 4 Pro", "b", "zhimi.airp.vb4"), HaRegDevice("w", "Đèn phòng", "b", "Switch-4Gang"),
            HaRegDevice("c1", "Đèn Bếp", "b", null, "w"), HaRegDevice("c2", "Vô dụng", "b", null, "w"), HaRegDevice("c3", "Đèn Bàn", "b", null, "w"), HaRegDevice("c4", "Đèn Giữa", "b", null, "w"),
        ).associateBy { it.id },
        mapOf("b" to "Bedroom"),
    )

    private fun tile(id: String, entity: String, type: DeviceType, room: String = "r", name: String = states.getValue(entity).string("friendly_name")!!) = Device(id, name, room, type, DeviceSource.Ha(entity))
    private val loose = HearthConfig(devices = listOf(
        tile("desk", ch(3), DeviceType.PLUG), tile("kitchen", ch(1), DeviceType.PLUG), tile("middle", ch(4), DeviceType.PLUG),
        tile("fan", fan, DeviceType.FAN), tile("lamp", lamp, DeviceType.LIGHT), tile("air", air, DeviceType.PURIFIER), tile("ion", ion, DeviceType.PLUG),
    ))
    private fun tidy(c: HearthConfig) = HaTidy.tidy(c, registry, states)

    @Test
    fun parts_join_their_device_and_lamps_join_their_switch() {
        val c = tidy(loose)
        assertEquals(listOf("desk", "fan", "air"), c.devices.map { it.id })
        val lamps = c.device("desk")!!
        assertEquals("Đèn phòng", lamps.name)
        assertEquals(DeviceType.LIGHT, lamps.type)
        assertEquals(listOf("Đèn Bếp" to ch(1), "Đèn Bàn" to ch(3), "Đèn Giữa" to ch(4)), lamps.channels.map { it.label to it.entityId })
        assertEquals("Lumias F09 Fan", c.device("fan")!!.name)
        assertEquals("Xiaomi Smart Air Purifier 4 Pro", c.device("air")!!.name)
        assertEquals("running it again changes nothing", c, tidy(c))
        val left = HaImport.candidates(states.values.toList(), c.devices, registry).map { it.entityId }
        assertEquals("only the lamp nobody added is still offered", listOf(ch(2)), left)
    }

    @Test
    fun a_lamp_added_later_joins_and_chosen_names_stay() {
        val c = tidy(loose).let { c -> c.copy(devices = c.devices.map { if (it.id == "desk") it.copy(name = "Đèn của tôi") else if (it.id == "fan") it.copy(name = "Quạt") else it } + tile("extra", ch(2), DeviceType.PLUG, name = "Đèn hiên")) }
        val after = tidy(c)
        assertEquals("Đèn của tôi", after.device("desk")!!.name)
        assertEquals("Quạt", after.device("fan")!!.name)
        assertEquals(listOf("Đèn Bếp", "Đèn hiên", "Đèn Bàn", "Đèn Giữa"), after.device("desk")!!.channels.map { it.label })
    }

    @Test
    fun scenes_keep_switching_the_same_lamp() {
        fun set(id: String, c: DeviceCommand) = Step.DeviceSet(id, c)
        val c = tidy(loose.copy(scenes = listOf(Scene("s", "S", steps = listOf(set("desk", DeviceCommand.Power(true)), set("kitchen", DeviceCommand.Power(false)), set("lamp", DeviceCommand.Power(false)))))))
        assertEquals(
            listOf("desk" to (ch(3) to "on"), "desk" to (ch(1) to "off"), "fan" to (lamp to "off")),
            c.scenes.single().steps.map { s -> (s as Step.DeviceSet).let { d -> d.deviceId to (d.command as DeviceCommand.Control).let { it.entityId to it.value } } },
        )
    }

    private val ac = "climate.may_lanh"
    private val acStates = states + listOf(
        st(ac, "Máy lạnh", "cool", "hvac_modes" to listOf("off", "auto", "cool"), "fan_modes" to listOf("low", "high"), "preset_modes" to listOf("none", "eco")).let {
            it.copy(attributes = JsonObject(it.attributes + mapOf("supported_features" to JsonPrimitive(409), "preset_mode" to JsonPrimitive("eco"), "fan_mode" to JsonPrimitive("low"))))
        },
        st("select.may_lanh_fan", "Máy lạnh Fan speed", "low", "options" to listOf("low", "high")), st("number.may_lanh_cool", "Máy lạnh Cool", "27.0"),
        st("scene.ac_on", "AC On", "unknown"), st("scene.ac_off", "AC Off", "unknown"), st("scene.ac_1", "AC 1 hour timer", "unknown"),
    ).associateBy { it.entity_id }
    private val acRegistry = registry.copy(
        entities = registry.entities + listOf(ent(ac, "ac", null), ent("select.may_lanh_fan", "ac", "Fan speed"), ent("number.may_lanh_cool", "ac", "Cool", "config")).associateBy { it.entityId },
        devices = registry.devices + ("ac" to HaRegDevice("ac", "Máy lạnh", "b", "IR Air Conditioning")),
    )
    private val remote = Device("remote", "Điều hòa", "r", DeviceType.SCENE_BUTTON, DeviceSource.Ha("scene.ac_on"), favourite = true, buttons = listOf(SceneButton("Bật", "scene.ac_on"), SceneButton("Tắt", "scene.ac_off"), SceneButton("Hẹn 1 giờ", "scene.ac_1")))
    private val cool = Device("ac", "Máy lạnh", "r", DeviceType.CLIMATE, DeviceSource.Ha(ac))

    /** The remote's timers move into the AC, and scenes that pressed its buttons still do the same. */
    @Test
    fun an_ac_takes_over_its_remote() {
        fun press(l: String) = Step.DeviceSet("remote", DeviceCommand.Press(l))
        val before = HearthConfig(devices = listOf(remote, cool), scenes = listOf(Scene("s", "S", steps = listOf(press("Tắt"), press("Hẹn 1 giờ")))))
        val c = HaTidy.tidy(before, acRegistry, acStates)
        assertEquals(listOf("ac"), c.devices.map { it.id })
        assertEquals(listOf("Hẹn 1 giờ"), c.device("ac")!!.timers.map { it.label })
        assertTrue(c.device("ac")!!.favourite)
        assertEquals(listOf(Step.DeviceSet("ac", DeviceCommand.Power(false)), Step.DeviceSet("ac", DeviceCommand.Press("Hẹn 1 giờ"))), c.scenes.single().steps)
        assertEquals(c, HaTidy.tidy(c, acRegistry, acStates))
        assertTrue("the remote isn't offered again", HaImport.candidates(acStates.values.toList(), c.devices, acRegistry).none { it.type == DeviceType.SCENE_BUTTON })
        val two = before.copy(devices = before.devices + cool.copy(id = "ac2"))
        assertEquals("two ACs: nobody knows whose remote it is", 3, HaTidy.tidy(two, acRegistry, acStates).devices.size)
    }

    @Test
    fun a_heater_does_not_take_an_ac_remote() {
        val heat = acStates + (ac to st(ac, "Máy sưởi", "off", "hvac_modes" to listOf("off", "heat")))
        assertEquals(2, HaTidy.tidy(HearthConfig(devices = listOf(remote, cool)), acRegistry, heat).devices.size)
    }

    @Test
    fun a_lamp_an_automation_waits_for_keeps_its_tile() {
        val waits = Automation("a", "A", trigger = Trigger.DeviceSwitched("kitchen"), action = AutomationAction.Alert("x"))
        assertNull(tidy(loose).device("kitchen"))
        assertNotNull(tidy(loose.copy(automations = listOf(waits))).device("kitchen"))
    }

    @Test
    fun an_ac_shows_its_presets_once() {
        val d = cool.copy(buttons = remote.buttons)
        val repo = HaHomeRepository(kotlinx.coroutines.test.TestScope(), HaClient(HttpClient(MockEngine { respond("") }), { "http://x" }, { "t" }), InMemoryConfigRepository(HearthConfig(devices = listOf(d))), InMemorySecretVault(), { dev.hearth.integrations.Backoff(ReconnectPolicy.GENTLE) })
        repo.load(acStates.values.toList(), acRegistry)
        val s = repo.devices.value.getValue("ac")
        assertEquals("eco" to listOf("none", "eco"), s.preset to s.presets)
        assertEquals("low" to listOf("low", "high"), s.fanMode to s.fanModes)
        assertEquals("the fan speed isn't listed twice", listOf("number.may_lanh_cool"), s.controls.map { it.entityId })
        assertEquals("climate.set_preset_mode", repo.serviceFor(d, "climate", ac, DeviceCommand.Preset("sleep")).first)
        assertEquals("climate.set_fan_mode", repo.serviceFor(d, "climate", ac, DeviceCommand.FanMode("high")).first)
        assertTrue("scene.ac_1" in repo.serviceFor(d, "climate", ac, DeviceCommand.Press("Hẹn 1 giờ")).second.toString())
    }

    /** What can't be said about a part of a tile keeps a tile of its own. */
    @Test
    fun tiles_that_are_needed_alone_stay() {
        val watched = tidy(loose.copy(scenes = listOf(Scene("s", "S", conditions = listOf(Condition.DeviceIs("lamp", true), Condition.DeviceIs("middle", true))))))
        assertTrue(watched.device("lamp") != null && watched.device("middle") != null)
        assertEquals(listOf(ch(1), ch(3)), watched.device("desk")!!.channels.map { it.entityId })
        val asked = tidy(loose.copy(scenes = listOf(Scene("s", "S", steps = listOf(Step.If(listOf(Condition.DeviceIs("lamp", true))))))))
        assertTrue("an if step asks about it", asked.device("lamp") != null)
        val elsewhere = tidy(HearthConfig(devices = listOf(tile("fan", fan, DeviceType.FAN), tile("lamp", lamp, DeviceType.LIGHT, room = "other"))))
        assertEquals(2, elsewhere.devices.size)
        val dims = states + (lamp to st(lamp, "Lumias F09  Fan  Light", "on", "supported_color_modes" to listOf("brightness")))
        assertTrue(HaTidy.tidy(loose, registry, dims).device("lamp") != null)
        val sockets = HearthConfig(devices = listOf(tile("a", ch(1), DeviceType.PLUG, name = "Ổ cắm 1"), tile("b", ch(2), DeviceType.PLUG, name = "Ổ cắm 2")))
        val strip = registry.copy(devices = registry.devices + ("w" to HaRegDevice("w", "Ổ cắm kéo dài", "b", null)))
        assertEquals("a strip of sockets isn't lamps", sockets, HaTidy.tidy(sockets, strip, states))
        assertEquals("nothing is known before the registry", loose, HaTidy.tidy(loose, HaRegistry(), states))
    }

    /** A water heater beside the lamps must not come on with them, and a star or a name someone chose is kept. */
    @Test
    fun only_lamps_join_and_choices_survive() {
        val heater = tidy(loose.copy(devices = loose.devices + tile("heater", ch(2), DeviceType.PLUG, name = "Bình nóng lạnh")))
        assertTrue(heater.device("heater") != null)
        assertEquals(3, heater.device("desk")!!.channels.size)
        val starred = tidy(loose.copy(devices = loose.devices.map { if (it.id == "lamp") it.copy(favourite = true) else it }))
        assertTrue(starred.device("fan")!!.favourite)
        val named = registry.copy(entities = registry.entities + (fan to registry.entities.getValue(fan).copy(name = "Quạt phòng ngủ", renamed = true)))
        val c = HearthConfig(devices = listOf(tile("fan", fan, DeviceType.FAN, name = "Quạt phòng ngủ")))
        assertEquals(c, HaTidy.tidy(c, named, states + (fan to st(fan, "Quạt phòng ngủ", "on"))))
    }

    /** Two tiles of the same switch that meet in one room both stay, so nothing that uses either loses it. */
    @Test
    fun two_groups_in_one_room_stay_two() {
        val a = tile("a", ch(1), DeviceType.LIGHT, name = "A").copy(channels = listOf(DeviceChannel("1", ch(1)), DeviceChannel("2", ch(2))))
        val b = tile("b", ch(3), DeviceType.LIGHT, name = "B").copy(channels = listOf(DeviceChannel("3", ch(3)), DeviceChannel("4", ch(4))))
        val c = HearthConfig(devices = listOf(a, b), scenes = listOf(Scene("s", "S", steps = listOf(Step.DeviceSet("b", DeviceCommand.Power(false))))))
        assertEquals(c, tidy(c))
    }

    @Test
    fun a_config_that_cannot_be_saved_changes_nothing() = runTest {
        val cfg = object : ConfigRepository {
            override val config = MutableStateFlow(loose)
            override suspend fun update(transform: (HearthConfig) -> HearthConfig) = error("disk full")
        }
        val repo = HaHomeRepository(backgroundScope, HaClient(HttpClient(MockEngine { respond("") }), { "http://x" }, { "t" }), cfg, InMemorySecretVault(), { Backoff(ReconnectPolicy.GENTLE) })
        repo.load(states.values.toList(), registry)
        repo.tidy()
        assertEquals(loose, cfg.config.value)
    }

    @Test
    fun scripts_run_and_automations_follow_only_what_they_wait_for() = runTest {
        val sent = mutableListOf<String>()
        val http = HttpClient(MockEngine { r -> sent += r.url.encodedPath.substringAfter("services/") + " " + (r.body as TextContent).text; respond("[]") })
        val wait = dev.hearth.model.Automation("a", "A", trigger = dev.hearth.model.Trigger.HaState(ch(1), "Lamp", value = "on"), action = dev.hearth.model.AutomationAction.Alert("x"))
        val gone = wait.copy(id = "b", trigger = dev.hearth.model.Trigger.HaState("person.nobody", "Nobody", value = "home"))
        val repo = HaHomeRepository(backgroundScope, HaClient(http, { "http://x" }, { "t" }), InMemoryConfigRepository(loose.copy(automations = listOf(wait, gone))), InMemorySecretVault(), { Backoff(ReconnectPolicy.GENTLE) })
        assertEquals(emptyMap<String, String>(), repo.followed.value)
        repo.load(states.values.toList(), registry)
        assertEquals(mapOf(ch(1) to states.getValue(ch(1)).state, "person.nobody" to "unknown"), repo.followed.value)

        repo.runThing("script.water").getOrThrow()
        repo.runThing("input_button.bell").getOrThrow()
        repo.runThing("notify.iphone", "Hi").getOrThrow()
        assertEquals(listOf("""script/turn_on {"entity_id":"script.water"}""", """input_button/press {"entity_id":"input_button.bell"}""", """notify/send_message {"entity_id":"notify.iphone","message":"Hi"}"""), sent)
        assertTrue(repo.runThing("notify.iphone").isFailure)
        assertTrue("a backup can't unlock the door", repo.runThing("lock.front_door").isFailure)
        assertEquals(3, sent.size)
    }

    @Test
    fun one_tile_switches_all_lamps_or_one() = runTest {
        val sent = mutableListOf<String>()
        val http = HttpClient(MockEngine { r -> sent += r.url.encodedPath.substringAfter("services/") + " " + (r.body as TextContent).text; respond("[]") })
        val cfg = InMemoryConfigRepository(loose)
        val repo = HaHomeRepository(backgroundScope, HaClient(http, { "http://x" }, { "t" }), cfg, InMemorySecretVault(), { Backoff(ReconnectPolicy.GENTLE) })
        repo.load(states.values.toList(), registry)
        repo.tidy()
        repo.load(states.values.toList(), registry)
        fun now() = repo.devices.value["desk"]!!
        assertTrue(now().on); assertFalse(now().dimmable)
        assertEquals(listOf("off", "on", "off"), now().channels.map { it.value })

        repo.send("desk", DeviceCommand.Control(ch(3), "off")).getOrThrow()
        assertFalse("the last lamp off turns the tile off", now().on)
        repo.send("desk", DeviceCommand.Toggle).getOrThrow()
        assertTrue(now().channels.all { it.on })
        assertEquals("""switch/turn_off {"entity_id":"${ch(3)}"}""", sent[0])
        assertEquals("""switch/turn_on {"entity_id":["${ch(1)}","${ch(3)}","${ch(4)}"]}""", sent[1])

        val f = repo.devices.value["fan"]!!.controls
        assertEquals(ControlKind.LIGHT, f.first { it.entityId == lamp }.kind)
        val a = f.first { it.entityId == angle }
        assertEquals(ControlKind.SELECT, a.kind); assertEquals(listOf("45°", "90°"), a.labels); assertEquals(swing, a.gate)
        repo.send("fan", DeviceCommand.Control(angle, "on")).getOrThrow()
        assertEquals("""switch/turn_on {"entity_id":"$angle"}""", sent[2])
    }

    @Test
    fun the_registry_finds_the_switch_behind_a_channel() {
        val r = RegistryReader(1)
        r.requests()
        fun answer(json: String) = r.accept(Json.parseToJsonElement(json) as JsonObject)
        answer("""{"id":1,"result":[]}"""); answer("""{"id":3,"result":[]}""")
        val reg = answer("""{"id":2,"result":[{"id":"w","name":"Đèn phòng","identifiers":[["tuya","abc"]]},{"id":"c","name":"Channel 1","identifiers":[["tuya","abc_channel_1"]]},{"id":"x","name":"X","identifiers":[["other","abc_channel_1"]]}]}""")!!
        assertEquals("w", reg.devices["c"]!!.parentId)
        assertEquals(null, reg.devices["w"]!!.parentId)
        assertEquals(null, reg.devices["x"]!!.parentId)
    }
}
