package dev.hearth.integrations

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

@Serializable data class ReleaseFile(val name: String, val size: Long, val sha256: String)
/** One published version: the tablet's APK and the PC's exe. [code] is the APK's version code. */
@Serializable data class Release(val version: String, val code: Long, val apk: ReleaseFile, val agent: ReleaseFile, val notes: String? = null)

/** The list or the file isn't what the project's build signed. */
class BadReleaseException(message: String) : Exception(message)

/** The newest version among the project's GitHub releases. Takes only what the build signed, wherever it came from. */
class Releases(private val http: HttpClient, private val source: String = SOURCE, private val publicKey: String = PUBLIC_KEY) {

    suspend fun latest(): Release {
        val json = small("update.json")
        val sig = runCatching { Base64.getDecoder().decode(small("update.json.sig").decodeToString().trim()) }.getOrElse { if (it is IllegalArgumentException) byteArrayOf() else throw it }
        if (!signed(json, sig)) throw BadReleaseException("Wrong signature")
        return WireJson.decodeFromString(json.decodeToString())
    }

    private fun signed(data: ByteArray, sig: ByteArray) = runCatching {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)))
        Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(data); verify(sig) }
    }.getOrDefault(false)

    private suspend fun small(name: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        read(name) { b, n -> out.write(b, 0, n); if (out.size() > MAX_LIST) throw BadReleaseException("Too large") }
        return out.toByteArray()
    }

    /** Puts the checked APK in [to]. Nothing is left there when it fails. */
    suspend fun downloadApk(r: Release, to: File, progress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            var total = 0L
            to.parentFile?.mkdirs()
            to.outputStream().use { out ->
                read("hearth.apk") { b, n ->
                    total += n
                    if (total > r.apk.size) throw BadReleaseException("Larger than announced")
                    hash.update(b, 0, n); out.write(b, 0, n)
                    progress(total.toFloat() / r.apk.size)
                }
            }
            val got = hash.digest().joinToString("") { "%02x".format(it) }
            if (total != r.apk.size || !got.equals(r.apk.sha256, ignoreCase = true)) throw BadReleaseException("Not the announced file")
        } catch (e: Throwable) {
            to.delete()
            throw e
        }
    }

    private suspend fun read(name: String, each: (ByteArray, Int) -> Unit) = http.prepareGet(source + name).execute { res ->
        if (!res.status.isSuccess()) throw IOException("$name: ${res.status.value}")
        val body = res.bodyAsChannel()
        val buffer = ByteArray(64 * 1024)
        while (true) { val n = body.readAvailable(buffer); if (n < 0) break; each(buffer, n) }
    }

    companion object {
        const val SOURCE = "https://github.com/h1eu-tran/Hearth/releases/latest/download/"
        /** The other half is only in the repo's Actions secrets. The PC agent has the same key in Updater.cs. */
        const val PUBLIC_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEvXJx3Cfky7MGrqrAyfJcE+6cE8zXix22XtvGOpMA6PSBbI7FW8mJ8K1G+JCl9DHFe0SoBAoYs2rMkwQplOcHwQ=="
        private const val MAX_LIST = 64 * 1024
    }
}
