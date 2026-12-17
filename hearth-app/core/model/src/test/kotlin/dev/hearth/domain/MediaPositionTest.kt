package dev.hearth.domain

import dev.hearth.model.MediaState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaPositionTest {
    private fun song(pos: Int?, playing: Boolean = true, at: Long? = 1_000_000L) =
        MediaState("Song", "Artist", "Brave", playing, pos, 200, at)

    @Test
    fun `while playing the position counts on from when it was read`() {
        assertEquals(10, song(10).positionAt(1_000_000L))
        assertEquals(42, song(10).positionAt(1_032_500L))
    }

    @Test
    fun `paused it stays put`() = assertEquals(10, song(10, playing = false).positionAt(1_900_000L))

    @Test
    fun `it stops at the end of the track`() = assertEquals(200, song(190).positionAt(1_600_000L))

    @Test
    fun `without a read time the reported position is used as is`() = assertEquals(10, song(10, at = null).positionAt(9_999_999L))

    @Test
    fun `no position stays none`() = assertNull(song(null).positionAt(1_005_000L))
}
