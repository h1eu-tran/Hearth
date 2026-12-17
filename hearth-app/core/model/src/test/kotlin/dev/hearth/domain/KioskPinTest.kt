package dev.hearth.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KioskPinTest {
    @Test
    fun `a PIN matches its own hash and no other`() {
        val h = KioskPin.hash("2580", rounds = 1000)
        assertTrue(KioskPin.matches("2580", h))
        assertFalse(KioskPin.matches("2581", h))
        assertFalse(KioskPin.isOld(h))
    }

    @Test
    fun `the same PIN gets a different hash each time`() {
        assertNotEquals(KioskPin.hash("2580", rounds = 1000), KioskPin.hash("2580", rounds = 1000))
    }

    @Test
    fun `a PIN stored by an older version still works and is marked for storing again`() {
        val old = java.security.MessageDigest.getInstance("SHA-256").digest("hearth-pin:1234".toByteArray()).joinToString("") { "%02x".format(it) }
        assertTrue(KioskPin.matches("1234", old))
        assertFalse(KioskPin.matches("4321", old))
        assertTrue(KioskPin.isOld(old))
    }

    @Test
    fun `a broken hash matches nothing`() {
        assertFalse(KioskPin.matches("1234", "pbkdf2\$x\$y\$z"))
        assertFalse(KioskPin.matches("1234", "pbkdf2\$1000\$!!!\$!!!"))
    }

    @Test
    fun `wrong PINs wait longer and longer`() {
        for (i in 0..PinGuard.FREE) assertEquals(0L, PinGuard.waitAfter(i))
        assertEquals(30_000L, PinGuard.waitAfter(PinGuard.FREE + 1))
        assertEquals(60_000L, PinGuard.waitAfter(PinGuard.FREE + 2))
        assertEquals(3_600_000L, PinGuard.waitAfter(1000))
    }
}
