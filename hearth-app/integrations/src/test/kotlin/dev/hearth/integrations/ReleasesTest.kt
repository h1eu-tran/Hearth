package dev.hearth.integrations

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class ReleasesTest {
    private fun newKey(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val key = newKey()
    private val apk = ByteArray(200_000) { (it * 31).toByte() }
    private val files = mutableMapOf<String, ByteArray>()
    private val http = HttpClient(MockEngine { req ->
        files[req.url.encodedPath.substringAfterLast('/')]?.let { respond(it) } ?: respond("", HttpStatusCode.NotFound)
    })
    private val releases = Releases(http, "https://updates.test/", Base64.getEncoder().encodeToString(key.public.encoded))
    private val to = File.createTempFile("hearth", ".apk")

    private fun publish(signer: KeyPair = key) {
        val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        val json = """{"version":"0.3.1","code":31,"apk":{"name":"hearth.apk","size":${apk.size},"sha256":"$sha"},"agent":{"name":"HearthAgent.exe","size":1,"sha256":"00"},"later":1}""".toByteArray()
        files["update.json"] = json
        files["update.json.sig"] = Base64.getEncoder().encode(Signature.getInstance("SHA256withECDSA").run { initSign(signer.private); update(json); sign() }) + '\n'.code.toByte()
        files["hearth.apk"] = apk
    }

    @Test fun takesWhatTheBuildSigned() = runBlocking {
        publish()
        val r = releases.latest()
        assertEquals("0.3.1" to 31L, r.version to r.code)
        releases.downloadApk(r, to)
        assertArrayEquals(apk, to.readBytes())
    }

    @Test fun refusesAnotherSigner() = runBlocking {
        publish(newKey())
        assertTrue(runCatching { releases.latest() }.exceptionOrNull() is BadReleaseException)
    }

    @Test fun refusesAChangedListOrFile() = runBlocking {
        publish()
        val r = releases.latest()
        for (bad in listOf(apk + 0, apk.copyOf(apk.size - 1), apk.copyOf().also { it[5] = (it[5] + 1).toByte() })) {
            files["hearth.apk"] = bad
            assertTrue(runCatching { releases.downloadApk(r, to) }.exceptionOrNull() is BadReleaseException)
            assertFalse(to.exists())
        }
        files["update.json"] = files.getValue("update.json") + ' '.code.toByte()
        assertTrue(runCatching { releases.latest() }.exceptionOrNull() is BadReleaseException)
    }

    @Test fun sameKeyAsTheAgent() {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "hearth-agent").isDirectory) dir = dir.parentFile
        val cs = File(dir!!, "hearth-agent/src/Hearth.Agent.Core/Updater.cs").readText()
        assertTrue(Releases.PUBLIC_KEY in cs && Releases.SOURCE in cs)
    }
}
