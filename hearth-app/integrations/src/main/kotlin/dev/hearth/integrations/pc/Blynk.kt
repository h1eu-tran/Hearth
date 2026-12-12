package dev.hearth.integrations.pc

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess

/**
 * Blynk Cloud HTTP API with the device auth token. Blynk Free allows about 30k messages a month,
 * so callers must poll sparingly.
 */
class BlynkClient(private val http: HttpClient, private val server: () -> String, private val token: () -> String?) {
    private fun base() = server().trimEnd('/') + "/external/api"
    private fun tok() = token()?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Chưa nhập token Blynk")

    suspend fun write(pin: String, value: String) {
        val r = http.get("${base()}/update") { parameter("token", tok()); parameter(pin, value) }
        if (!r.status.isSuccess()) throw IllegalStateException("Blynk trả lỗi ${r.status.value}: ${r.bodyAsText().take(120)}")
    }

    suspend fun read(pin: String): String? {
        val r = http.get("${base()}/get") { parameter("token", tok()); parameter(pin, "") }
        return if (r.status.isSuccess()) r.bodyAsText().trim().trim('[', ']', '"') else null
    }

    suspend fun deviceOnline(): Boolean? = runCatching {
        val r = http.get("${base()}/isHardwareConnected") { parameter("token", tok()) }
        if (r.status.isSuccess()) r.bodyAsText().trim().toBooleanStrictOrNull() else null
    }.getOrNull()

    fun hasToken() = !token().isNullOrBlank()
}
