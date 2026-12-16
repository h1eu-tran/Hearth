package dev.hearth.domain

import dev.hearth.model.DeckKey
import dev.hearth.model.KeyDecks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyDecksTest {
    private fun shown(process: String?, changed: List<dev.hearth.model.KeyDeck> = emptyList()) = KeyDecks.forProcess(KeyDecks.all(changed), process).id

    @Test fun theSetFollowsTheProgramInFront() {
        assertEquals("premiere", shown("Adobe Premiere Pro.exe"))
        assertEquals("excel", shown("excel.exe"))
        assertEquals("illustrator", shown("Illustrator.exe"))
        assertEquals("generic", shown("chrome.exe"))
        assertEquals("generic", shown(null))
    }

    @Test fun aChangedSetReplacesItsOwnAndANewAppGetsOne() {
        val photoshop = KeyDecks.builtIn.first { it.id == "photoshop" }
        val changed = photoshop.withKey(0, null, DeckKey("Của tôi", "Mine", "Ctrl+Alt+P")).withoutKey(1, 0)
        assertEquals(photoshop.groups[0].keys.size + 1, KeyDecks.all(listOf(changed)).first { it.id == "photoshop" }.groups[0].keys.size)
        assertEquals(KeyDecks.builtIn.size, KeyDecks.all(listOf(changed)).size)
        val own = KeyDecks.newFor("Figma.exe", "Figma", KeyDecks.builtIn.last())
        assertEquals(own.id, shown("figma.exe", listOf(changed, own)))
    }

    /** Everyone has these in their fingers already, so a button for them is only in the way. */
    @Test fun noSetHasTheKeysEveryoneKnows() {
        val known = setOf("Ctrl+C", "Ctrl+V", "Ctrl+X", "Ctrl+Z", "Ctrl+S", "Ctrl+A", "Ctrl+F", "Ctrl+B", "Ctrl+I", "Ctrl+U", "Space", "C", "V")
        KeyDecks.builtIn.forEach { d -> d.groups.forEach { g -> g.keys.forEach { assertFalse("${d.id}: ${it.combo}", it.combo in known) } } }
    }

    @Test fun everyKeyThatComesWithTheAppCanBeSent() {
        KeyDecks.builtIn.forEach { d ->
            (d.groups.flatMap { g -> g.keys.map { it.combo } } + d.knobs.flatMap { listOfNotNull(it.up, it.down, it.fastUp, it.fastDown, it.press) } +
                d.pads.flatMap { listOfNotNull(it.zoomIn, it.zoomOut, it.fit, it.right, it.left, it.fastRight, it.fastLeft, it.hold) })
                .forEach { assertTrue("${d.id}: $it", KeyDecks.canSend(it)) }
        }
        listOf("Ctrl++", "ctrl + shift + k", "\\", "U U", "Ctrl+WheelUp", "F24").forEach { assertTrue(it, KeyDecks.canSend(it)) }
        listOf("", "Ctrl+", "Ctrl+Nope", "F25", "WheelUp+A", "é", "A B C D E F G H I").forEach { assertFalse(it, KeyDecks.canSend(it)) }
    }
}
