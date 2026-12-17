package dev.hearth.domain

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The kiosk exit PIN. It is kept as "pbkdf2$<rounds>$<salt>$<hash>", with a salt of its own, so a copy of the settings
 * doesn't give the PIN away at a glance. With 4 to 8 digits that alone is little, so [PinGuard] makes guessing slow.
 */
object KioskPin {
    private const val ROUNDS = 120_000
    private const val PREFIX = "pbkdf2"

    fun hash(pin: String, salt: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }, rounds: Int = ROUNDS): String {
        val b64 = Base64.getEncoder()
        return "$PREFIX\$$rounds\$${b64.encodeToString(salt)}\$${b64.encodeToString(derive(pin, salt, rounds))}"
    }

    /** Also takes the hash of older versions: SHA-256 of "hearth-pin:" and the PIN. [isOld] says when to store it again. */
    fun matches(pin: String, stored: String): Boolean {
        val parts = stored.split('$')
        if (parts.size == 4 && parts[0] == PREFIX) {
            val rounds = parts[1].toIntOrNull() ?: return false
            val d = Base64.getDecoder()
            val (salt, want) = runCatching { d.decode(parts[2]) to d.decode(parts[3]) }.getOrElse { return false }
            return MessageDigest.isEqual(derive(pin, salt, rounds), want)
        }
        return MessageDigest.isEqual(stored.toByteArray(), legacy(pin).toByteArray())
    }

    fun isOld(stored: String) = !stored.startsWith("$PREFIX\$")

    private fun derive(pin: String, salt: ByteArray, rounds: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, rounds, 256)).encoded

    private fun legacy(pin: String) = MessageDigest.getInstance("SHA-256").digest("hearth-pin:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
}

/**
 * How long a wrong PIN makes the next try wait. The first [FREE] wrong ones in a row cost nothing, for fingers that slip.
 * After that each one waits twice as long as the last, from 30 seconds up to an hour, so 10 000 four-digit PINs take weeks.
 */
object PinGuard {
    const val FREE = 4
    private const val FIRST_MS = 30_000L
    private const val MOST_MS = 3_600_000L

    /** The wait after the [failures]th wrong PIN in a row. */
    fun waitAfter(failures: Int): Long {
        if (failures <= FREE) return 0
        val steps = (failures - FREE - 1).coerceAtMost(10)
        return (FIRST_MS shl steps).coerceAtMost(MOST_MS)
    }
}
