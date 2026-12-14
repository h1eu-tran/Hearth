package dev.hearth.integrations

import dev.hearth.integrations.ha.HaImport
import dev.hearth.integrations.ha.HaState
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.InMemorySecretVault
import dev.hearth.integrations.ha.HaClient
import dev.hearth.integrations.ha.HaHomeRepository
import dev.hearth.integrations.ha.HaRegDevice
import dev.hearth.integrations.ha.HaRegEntity
import dev.hearth.integrations.ha.HaRegistry
import dev.hearth.integrations.ha.RegistryReader
import dev.hearth.model.ControlKind
import dev.hearth.model.Device
import dev.hearth.model.FanLevels
import dev.hearth.model.HearthConfig
import dev.hearth.model.ReadingKind
import dev.hearth.model.ReconnectPolicy
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceType
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HaImportTest {
    private fun st(id: String, name: String, vararg attrs: Pair<String, String>) =
        HaState(id, "on", buildJsonObject { put("friendly_name", JsonPrimitive(name)); attrs.forEach { (k, v) -> put(k, JsonPrimitive(v)) } })

    @Test
    fun picks_types_and_skips_noise_and_existing() {
        val states = listOf(
            st("light.desk_lamp", "Đèn bàn"),
            st("light.tv_led_strip", "LED tivi"),
            st("fan.xiaomi_air_purifier_4", "Máy lọc khí"),
            st("fan.xiaomi_fan", "Quạt"),
            st("climate.tuya_ir_ac", "Điều hòa"),
            st("switch.tuya_socket_1", "Ổ cắm 1"),
            st("sensor.room_temperature", "Nhiệt độ", "device_class" to "temperature"),
            st("sensor.sun_next_dawn", "Next dawn"),
            st("automation.morning", "Morning"),
            st("button.ac_cool_24", "Mát 24"),
        )
        val existing = listOf(Device("lamp", "Đèn bàn", "r", DeviceType.LIGHT, DeviceSource.Ha("light.desk_lamp")))
        val c = HaImport.candidates(states, existing).associateBy { it.entityId }
        assertFalse("light.desk_lamp" in c)
        assertFalse("automation.morning" in c)
        assertFalse("sensor.sun_next_dawn" in c)
        assertEquals(DeviceType.STRIP, c["light.tv_led_strip"]!!.type)
        assertEquals(DeviceType.PURIFIER, c["fan.xiaomi_air_purifier_4"]!!.type)
        assertEquals(DeviceType.FAN, c["fan.xiaomi_fan"]!!.type)
        assertEquals(DeviceType.CLIMATE, c["climate.tuya_ir_ac"]!!.type)
        assertEquals(DeviceType.PLUG, c["switch.tuya_socket_1"]!!.type)
        assertEquals(DeviceType.SENSOR, c["sensor.room_temperature"]!!.type)
        assertEquals(DeviceType.SCENE_BUTTON, c["button.ac_cool_24"]!!.type)
    }

    @Test
    fun device_ids_stay_unique_and_buttons_get_their_entity() {
        val e = HaImport.candidates(listOf(st("button.ac_cool_24", "Mát 24")), emptyList()).single()
        val d = HaImport.toDevice(e, "bedroom", setOf("ac_cool_24"))
        assertEquals("ac_cool_24_2", d.id)
        assertEquals("button.ac_cool_24", d.buttons.single().entityId)
        assertEquals(DeviceSource.Ha("button.ac_cool_24"), d.source)
    }

    private fun state(id: String, name: String, value: String, vararg attrs: Pair<String, Any>) = HaState(
        id, value,
        buildJsonObject {
            put("friendly_name", JsonPrimitive(name))
            attrs.forEach { (k, v) -> put(k, when (v) { is Number -> JsonPrimitive(v); is List<*> -> JsonArray(v.map { JsonPrimitive(it as String) }); else -> JsonPrimitive(v as String) }) }
        },
    )

    @Test
    fun a_phone_is_one_tile_and_keeps_private_things_private() = runTest {
        val p = "iphone_15"
        val phone = listOf(
            state("device_tracker.$p", "iPhone 15", "home", "latitude" to 10.5), state("sensor.${p}_battery_level", "iPhone 15 Battery Level", "30", "unit_of_measurement" to "%", "device_class" to "battery"),
            state("sensor.${p}_battery_state", "iPhone 15 Battery State", "Not Charging"), state("sensor.${p}_steps", "iPhone 15 Steps", "1344", "unit_of_measurement" to "steps"),
            state("sensor.${p}_distance", "iPhone 15 Distance", "838", "unit_of_measurement" to "m"), state("sensor.${p}_storage", "iPhone 15 Storage", "48.90", "unit_of_measurement" to "% available"),
            state("sensor.${p}_geocoded_location", "iPhone 15 Geocoded Location", "1 Secret Street"), state("sensor.${p}_heart_rate", "iPhone 15 Heart Rate", "70", "unit_of_measurement" to "bpm"),
            state("binary_sensor.${p}_focus", "iPhone 15 Focus", "on"), state("device_tracker.router_tv", "TV", "home"),
        )
        val reg = HaRegistry(phone.filter { p in it.entity_id }.map { HaRegEntity(it.entity_id, "ph", null, null, null, false) }.associateBy { it.entityId }, mapOf("ph" to HaRegDevice("ph", "iPhone 15 Pro", null, "iPhone16,2")))
        val found = HaImport.candidates(phone, emptyList(), reg).single()
        assertEquals("device_tracker.$p" to DeviceType.PHONE, found.entityId to found.type)
        assertEquals("iPhone 15 Pro", found.name)

        val cfg = InMemoryConfigRepository(HearthConfig(devices = listOf(HaImport.toDevice(found, "bedroom", emptySet()))))
        val repo = HaHomeRepository(backgroundScope, HaClient(HttpClient(MockEngine { respond("") }), { "http://x" }, { "t" }), cfg, InMemorySecretVault(), { Backoff(ReconnectPolicy.GENTLE) })
        repo.load(phone, reg)
        val s = repo.devices.value.values.single()
        assertEquals(dev.hearth.model.PhoneState("home", 30, false, true, 1344, 838, 0, 49, 0), s.phone)
        assertFalse(s.toString(), "Secret" in s.toString() || "10.5" in s.toString())
    }

    /** A purifier, a fan and a four-gang switch, filed the way Xiaomi Home and Tuya file them. */
    private val states = listOf(
        state("fan.zhimi_vb4", "Air Purifier", "on", "percentage" to 33, "percentage_step" to 33.333, "preset_mode" to "Auto", "preset_modes" to listOf("Auto", "Sleep", "Manual", "Level")),
        state("sensor.zhimi_vb4_pm2_5_density_p_3_4", "Air Purifier PM2.5 Density", "29", "unit_of_measurement" to "µg/m³", "device_class" to "pm25"),
        state("sensor.zhimi_vb4_relative_humidity", "Air Purifier Relative Humidity", "41", "unit_of_measurement" to "%", "device_class" to "humidity"),
        state("sensor.zhimi_vb4_temperature", "Air Purifier Temperature", "29.2", "unit_of_measurement" to "°C", "device_class" to "temperature"),
        state("sensor.zhimi_vb4_filter_life", "Air Purifier Filter Life Level", "99", "unit_of_measurement" to "%"),
        state("sensor.zhimi_vb4_filter_left", "Air Purifier Filter Left Time", "291", "unit_of_measurement" to "d"),
        state("sensor.zhimi_vb4_filter_used", "Air Purifier Filter Used Time", "6", "unit_of_measurement" to "h"),
        state("sensor.zhimi_vb4_rpm", "Air Purifier * moto-speed-rpm", "492", "unit_of_measurement" to "rpm"),
        state("switch.zhimi_vb4_child", "Air Purifier Physical Control Locked Child lock", "off"),
        state("select.zhimi_vb4_screen", "Air Purifier Screen Brightness", "Dim", "options" to listOf("On", "Dim", "Off")),
        state("button.zhimi_vb4_toggle", "Air Purifier Toggle", "unknown"),
        state("number.zhimi_vb4_debug", "Air Purifier * favorite-speed", "1650"),
        state("fan.nwt_lusf09", "fan", "on", "percentage" to 37, "percentage_step" to 12.5, "preset_modes" to listOf("Natural", "Sleep", "Normal")),
        state("light.nwt_lusf09", "fan Light", "off"),
        state("switch.den_ban", "Đèn Bàn Switch 1", "on"),
        state("scene.ac_on", "AC On", "unknown"), state("scene.ac_off", "AC Off", "unknown"), state("scene.ac_05", "AC 0.5 hours timer", "unknown"),
        state("scene.ac_2", "AC 2 hours timer", "unknown"), state("scene.ac_cancel", "AC cancel timer", "unknown"), state("scene.desk_on", "Desk Light On", "unknown"),
    )
    private fun reg(vararg of: Pair<String, String>) = states.mapNotNull { s -> of.firstOrNull { it.first in s.entity_id }?.let { HaRegEntity(s.entity_id, it.second, null, null, if (s.entity_id == "light.nwt_lusf09") "config" else null, false) } }.associateBy { it.entityId }
    private val registry = HaRegistry(
        reg("zhimi" to "p", "nwt" to "f", "den_ban" to "b"),
        listOf(HaRegDevice("p", "Air Purifier", "a", "zhimi.airp.vb4"), HaRegDevice("f", "fan", "a", "nwt.fan.lusf09"), HaRegDevice("b", "Đèn Bàn", "a", null)).associateBy { it.id },
        mapOf("a" to "Bedroom"),
    )

    @Test
    fun a_device_is_one_line_and_an_infrared_ac_is_one_remote() {
        val c = HaImport.candidates(states, emptyList(), registry)
        assertEquals(setOf("fan.zhimi_vb4", "fan.nwt_lusf09", "switch.den_ban", "scene.ac_on"), c.filter { it.main }.map { it.entityId }.toSet())
        assertEquals(listOf("scene.desk_on"), c.filter { !it.main }.map { it.entityId })
        val by = c.associateBy { it.entityId }
        assertEquals(DeviceType.PURIFIER, by["fan.zhimi_vb4"]!!.type)
        assertEquals("Bedroom", by["fan.zhimi_vb4"]!!.area)
        assertEquals("Đèn Bàn", by["switch.den_ban"]!!.name)
        assertEquals(DeviceType.LIGHT, by["switch.den_ban"]!!.type)
        assertEquals(listOf("Bật", "Tắt", "Hẹn 30 phút", "Hẹn 2 giờ", "Hủy hẹn giờ"), by["scene.ac_on"]!!.buttons.map { it.label })
    }

    /** The whole way: Home Assistant's lists in, one tile with its own readings and controls out. */
    @Test
    fun a_tile_gets_the_speeds_modes_readings_and_switches_of_its_device() = runTest {
        val cfg = InMemoryConfigRepository(HearthConfig(devices = listOf(
            Device("p", "Lọc", "r", DeviceType.PURIFIER, DeviceSource.Ha("fan.zhimi_vb4")), Device("f", "Quạt", "r", DeviceType.FAN, DeviceSource.Ha("fan.nwt_lusf09")),
        )))
        val repo = HaHomeRepository(backgroundScope, HaClient(HttpClient(MockEngine { respond("") }), { "http://x" }, { "t" }), cfg, InMemorySecretVault(), { Backoff(ReconnectPolicy.GENTLE) })
        repo.load(states, registry)
        val p = repo.devices.value["p"]!!
        assertEquals(3, p.speedLevels); assertEquals(1, p.level)
        assertEquals(29, p.pm25); assertEquals(41, p.humidity); assertEquals(29.2, p.currentTempC!!, 0.01)
        assertEquals(listOf(ReadingKind.PM25, ReadingKind.TEMPERATURE, ReadingKind.HUMIDITY, ReadingKind.FILTER_LIFE, ReadingKind.FILTER_DAYS, ReadingKind.FILTER_USED), p.readings.map { it.kind })
        assertEquals("291", p.reading(ReadingKind.FILTER_DAYS)!!.value)
        assertEquals("6", p.reading(ReadingKind.FILTER_USED)!!.value)
        assertEquals(listOf("select.zhimi_vb4_screen", "switch.zhimi_vb4_child"), p.controls.map { it.entityId })
        val f = repo.devices.value["f"]!!
        assertEquals(8, f.speedLevels); assertEquals(3, f.level)
        assertEquals(listOf(ControlKind.LIGHT), f.controls.map { it.kind })
    }

    /** An AC hides its own switches from the picker, but never a camera or another fan on the same device. */
    @Test
    fun only_what_the_owner_tile_shows_is_hidden() {
        val s = listOf(state("fan.x", "Quạt trần", "on"), state("switch.x_lamp", "Đèn nền", "on"), state("climate.x", "Máy lạnh", "cool"), state("camera.x", "Cam", "idle"))
        val reg = HaRegistry(s.map { HaRegEntity(it.entity_id, "d", null, null, null, false) }.associateBy { it.entityId }, mapOf("d" to HaRegDevice("d", "Máy", null, null)), emptyMap())
        assertEquals(setOf("fan.x", "climate.x", "camera.x"), HaImport.candidates(s, emptyList(), reg).map { it.entityId }.toSet())
    }

    /** A humidity sensor shows its own number, and nothing looks current before a connection. */
    @Test
    fun a_sensor_tile_is_about_itself() = runTest {
        val cfg = InMemoryConfigRepository(HearthConfig(devices = listOf(
            Device("h", "Ẩm", "r", DeviceType.SENSOR, DeviceSource.Ha("sensor.hum")), Device("e", "Điện", "r", DeviceType.SENSOR, DeviceSource.Ha("sensor.kwh")),
        )))
        val repo = HaHomeRepository(backgroundScope, HaClient(HttpClient(MockEngine { respond("") }), { "http://x" }, { "t" }), cfg, InMemorySecretVault(), { Backoff(ReconnectPolicy.GENTLE) })
        repo.load(listOf(state("sensor.hum", "Ẩm", "61", "device_class" to "humidity", "unit_of_measurement" to "%"), state("sensor.kwh", "Điện", "12.5", "device_class" to "energy", "unit_of_measurement" to "kWh")), HaRegistry())
        assertEquals(61, repo.devices.value["h"]!!.humidity)
        assertEquals("12.5 kWh", repo.devices.value["e"]!!.mode)
    }

    @Test
    fun every_speed_survives_the_trip_to_percent_and_back() {
        for (n in 2..12) for (l in 1..n) assertEquals(l, FanLevels.level(FanLevels.percent(l, n), n))
        assertEquals(8, FanLevels.count(12.5)); assertEquals(3, FanLevels.count(33.333)); assertEquals(null, FanLevels.count(1.0)); assertEquals(null, FanLevels.count(null))
    }

    @Test
    fun the_registry_is_put_together_from_three_answers() {
        val r = RegistryReader(5)
        assertEquals(3, r.requests().size)
        fun answer(json: String) = r.accept(Json.parseToJsonElement(json) as JsonObject)
        assertEquals(null, answer("""{"id":5,"type":"result","success":true,"result":[{"entity_id":"fan.a","device_id":"d","original_name":"* x","hidden_by":null},{"entity_id":"fan.b","device_id":"d","disabled_by":"user"}]}"""))
        assertEquals(null, answer("""{"id":7,"type":"result","success":true,"result":[{"area_id":"k","name":"Bếp"}]}"""))
        val reg = answer("""{"id":6,"type":"result","success":true,"result":[{"id":"d","name":"Fan","name_by_user":"Quạt","area_id":"k"}]}""")!!
        assertEquals(setOf("fan.a"), reg.entities.keys)
        assertEquals("Quạt", reg.device("fan.a")!!.name); assertEquals("Bếp", reg.area("fan.a"))
    }
}
