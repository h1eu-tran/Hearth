package dev.hearth.domain

import dev.hearth.model.Device
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.Room
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RoomOpsTest {
    private fun dev(id: String, room: String) = Device(id, id, room, DeviceType.LIGHT, DeviceSource.Ha("light.$id"))
    private val base = HearthConfig(
        rooms = listOf(Room("a", "A"), Room("b", "B"), Room("c", "C")),
        devices = listOf(dev("d1", "a"), dev("d2", "b"), dev("d3", "b")),
    )

    @Test fun addMakesUniqueIdsFromVietnameseNames() {
        val (c1, id1) = RoomOps.add(HearthConfig(), "Phòng ngủ", "bed")
        val (c2, id2) = RoomOps.add(c1, "phong ngu")
        assertEquals("phong_ngu", id1)
        assertEquals("phong_ngu_2", id2)
        assertEquals(listOf("Phòng ngủ", "phong ngu"), c2.rooms.map { it.name })
        assertEquals("bed", c2.rooms[0].icon)
        assertNull(RoomOps.add(c2, "   ").second)
    }

    @Test fun editKeepsIdAndIgnoresBlankName() {
        val c = RoomOps.edit(base, "b", " Bếp ", "utensils")
        assertEquals(Room("b", "Bếp", "utensils"), c.room("b"))
        assertSame(c, RoomOps.edit(c, "b", "", "bed"))
    }

    @Test fun moveStopsAtEnds() {
        assertEquals(listOf("b", "a", "c"), RoomOps.move(base, "b", -1).rooms.map { it.id })
        assertEquals(listOf("a", "c", "b"), RoomOps.move(base, "b", 1).rooms.map { it.id })
        assertSame(base, RoomOps.move(base, "a", -1))
        assertSame(base, RoomOps.move(base, "c", 5))
    }

    @Test fun deleteMovesDevicesToNeighbour() {
        val c = RoomOps.delete(base, "b")
        assertEquals(listOf("a", "c"), c.rooms.map { it.id })
        assertEquals(listOf("a", "a", "a"), c.devices.map { it.roomId })
        val first = RoomOps.delete(base, "a")
        assertEquals("b", first.device("d1")?.roomId)
    }

    @Test fun deletingTheLastRoomRemovesItsTiles() {
        val one = HearthConfig(rooms = listOf(Room("a", "A")), devices = listOf(dev("d1", "a")))
        val c = RoomOps.delete(one, "a")
        assertEquals(0, c.rooms.size)
        assertEquals(0, c.devices.size)
    }

    @Test fun moveDeviceOnlyToExistingRoom() {
        assertEquals("c", RoomOps.moveDevice(base, "d2", "c").device("d2")?.roomId)
        assertSame(base, RoomOps.moveDevice(base, "d2", "nope"))
    }
}
