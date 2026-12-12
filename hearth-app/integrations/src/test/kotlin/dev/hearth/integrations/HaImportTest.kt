package dev.hearth.integrations

import dev.hearth.integrations.ha.HaImport
import dev.hearth.integrations.ha.HaState
import dev.hearth.model.Device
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
}
