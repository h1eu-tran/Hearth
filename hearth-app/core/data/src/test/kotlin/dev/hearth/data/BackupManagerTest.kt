package dev.hearth.data

import dev.hearth.domain.Backup
import dev.hearth.domain.SaveTracker
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.model.Connections
import dev.hearth.model.HearthConfig
import dev.hearth.model.Room
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {
    private val config = InMemoryConfigRepository(HearthConfig(connections = Connections(haUrl = "http://ha:8123")))
    private val backup = BackupManager(config, SaveTracker(config, settleMs = 0))
    private val file = Backup.encode(HearthConfig(rooms = listOf(Room("a", "Phòng ngủ")), connections = Connections(haUrl = "http://evil.example")))

    @Test
    fun a_new_address_is_shown_and_only_taken_when_confirmed() = runBlocking {
        val p = backup.preview(file)
        assertEquals(1, p.addresses.size)
        assertTrue(backup.import(p, emptySet()))
        assertEquals("http://ha:8123", config.config.value.connections.haUrl)
        assertEquals(listOf("a"), config.config.value.rooms.map { it.id })

        assertTrue(backup.import(p, p.addresses.toSet()))
        assertEquals("http://evil.example", config.config.value.connections.haUrl)
    }

    @Test
    fun an_unreadable_file_changes_nothing() = runBlocking {
        val before = config.config.value
        assertFalse(backup.import(backup.preview("{ half"), emptySet()))
        assertEquals(before, config.config.value)
    }
}
