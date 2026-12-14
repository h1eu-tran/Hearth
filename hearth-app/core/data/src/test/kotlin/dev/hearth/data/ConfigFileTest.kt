package dev.hearth.data

import dev.hearth.domain.Backup
import dev.hearth.model.HearthConfig
import dev.hearth.model.Room
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ConfigFileTest {
    @get:Rule val dir = TemporaryFolder()
    private val setup = HearthConfig(rooms = listOf(Room("a", "Phòng ngủ")))

    @Test
    fun writes_replace_the_old_file_and_read_back() {
        val f = File(dir.root, "c.json")
        AtomicFile.write(f, Backup.encode(HearthConfig()))
        AtomicFile.write(f, Backup.encode(setup))
        assertEquals(setup.rooms, ConfigFile.load(f).config!!.rooms)
        assertEquals(listOf("c.json"), dir.root.list()!!.toList())
    }

    @Test
    fun a_file_that_cannot_be_read_is_kept() {
        val f = File(dir.root, "c.json").apply { writeText("{ half") }
        val r = ConfigFile.load(f)
        assertNull(r.config)
        assertEquals("{ half", r.damaged!!.readText())
    }

    @Test
    fun a_finished_spare_copy_is_used_when_the_file_is_broken() {
        val f = File(dir.root, "c.json").apply { writeText("") }
        File(dir.root, "c.json.tmp").writeText(Backup.encode(setup))
        val r = ConfigFile.load(f)
        assertEquals(setup.rooms, r.config!!.rooms)
        assertNotNull(r.damaged)
    }
}
