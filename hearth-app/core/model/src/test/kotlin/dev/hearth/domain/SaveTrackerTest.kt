package dev.hearth.domain

import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.model.HearthConfig
import dev.hearth.model.Room
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SaveTrackerTest {
    private fun room(n: String): (HearthConfig) -> HearthConfig = { it.copy(rooms = it.rooms + Room(n, n)) }

    @Test
    fun says_saved_only_after_typing_stops() = runTest {
        val t = SaveTracker(InMemoryConfigRepository(HearthConfig()), now = { 42 })
        assertEquals(SaveState.Idle, t.state.value)
        launch { t.update(room("a")) }; runCurrent()
        assertEquals(SaveState.Saving, t.state.value)
        advanceTimeBy(200); launch { t.update(room("b")) }; runCurrent()
        advanceTimeBy(200)
        assertEquals("the second change is still settling", SaveState.Saving, t.state.value)
        advanceTimeBy(200)
        assertEquals(SaveState.Saved(42), t.state.value)
    }

    @Test
    fun a_change_that_changes_nothing_says_nothing() = runTest {
        val t = SaveTracker(InMemoryConfigRepository(HearthConfig()))
        assertTrue(t.update { it }.isSuccess)
        assertEquals(SaveState.Idle, t.state.value)
    }

    /** Keeps the change on screen but can't write it, like a full disk. */
    private class FullDisk : ConfigRepository {
        var full = true
        override val config = MutableStateFlow(HearthConfig())
        override suspend fun update(transform: (HearthConfig) -> HearthConfig) { config.value = transform(config.value); if (full) throw java.io.IOException("full") }
    }

    @Test
    fun a_failure_is_forgotten_once_a_waiting_change_has_saved_everything() = runTest {
        val disk = object : ConfigRepository {
            var first = true
            override val config = MutableStateFlow(HearthConfig())
            override suspend fun update(transform: (HearthConfig) -> HearthConfig) {
                config.value = transform(config.value)
                kotlinx.coroutines.delay(50)
                if (first) { first = false; throw java.io.IOException("full") }
            }
        }
        val t = SaveTracker(disk, now = { 9 })
        launch { t.update(room("a")) }
        launch { t.update(room("b")) }
        advanceTimeBy(1_000)
        assertEquals(2, disk.config.value.rooms.size)
        assertEquals(SaveState.Saved(9), t.state.value)
    }

    @Test
    fun a_failed_write_stays_visible_until_it_is_saved() = runTest {
        val disk = FullDisk()
        val t = SaveTracker(disk, now = { 7 })
        assertTrue(t.update(room("a")).isFailure)
        assertEquals(SaveState.Failed(1), t.state.value)
        t.update { it }
        assertEquals(SaveState.Failed(2), t.state.value)
        disk.full = false
        assertTrue(t.retry().isSuccess)
        assertEquals(SaveState.Saved(7), t.state.value)
        assertEquals(1, disk.config.value.rooms.size)
    }
}
