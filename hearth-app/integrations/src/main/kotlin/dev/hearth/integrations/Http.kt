package dev.hearth.integrations

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

val WireJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    isLenient = true
}

object Http {
    /** A normal client for public and LAN services. */
    fun client(timeoutMs: Long = 10_000): HttpClient = HttpClient(OkHttp) {
        install(ContentNegotiation) { json(WireJson) }
        install(WebSockets) { pingIntervalMillis = 20_000 }
        install(HttpTimeout) { requestTimeoutMillis = timeoutMs; connectTimeoutMillis = timeoutMs.coerceAtMost(5_000) }
        expectSuccess = false
    }

    /**
     * A client that trusts exactly one certificate: the agent's self-signed one, whose SHA-256
     * fingerprint came from the pairing QR code. Anything else is refused.
     */
    fun pinnedClient(certSha256: String, timeoutMs: Long = 10_000): HttpClient {
        val tm = PinnedTrustManager(certSha256)
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(tm), null) }
        return HttpClient(OkHttp) {
            engine {
                config {
                    sslSocketFactory(ssl.socketFactory, tm)
                    // The cert is pinned by fingerprint, so the host name (often an IP) does not matter.
                    hostnameVerifier { _, _ -> true }
                }
            }
            install(ContentNegotiation) { json(WireJson) }
            install(WebSockets) { pingIntervalMillis = 15_000 }
            install(HttpTimeout) { requestTimeoutMillis = timeoutMs; connectTimeoutMillis = timeoutMs.coerceAtMost(4_000) }
            expectSuccess = false
        }
    }
}

class PinnedTrustManager(fingerprint: String) : X509TrustManager {
    private val expected = normalize(fingerprint)

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw UnsupportedOperationException()

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
        val leaf = chain.firstOrNull() ?: throw java.security.cert.CertificateException("No certificate")
        val got = sha256Hex(leaf.encoded)
        if (got != expected) throw java.security.cert.CertificateException("Certificate does not match the paired PC")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        fun normalize(s: String) = s.replace(":", "").replace(" ", "").lowercase()
        fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
