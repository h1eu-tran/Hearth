package dev.hearth.integrations

import dev.hearth.domain.ActionRunner
import dev.hearth.domain.CurlBuilder
import dev.hearth.domain.SecretResolver
import dev.hearth.model.ActionResult
import dev.hearth.model.CustomAction
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException

/** Runs a user-built HTTP action. Secrets are read from the vault at send time and never logged. */
class HttpActionRunner(private val http: HttpClient, private val secrets: SecretResolver) : ActionRunner {
    override suspend fun run(action: CustomAction): ActionResult {
        val t0 = System.currentTimeMillis()
        return try {
            val r = http.request(action.url) {
                method = HttpMethod.parse(action.method.name)
                timeout { requestTimeoutMillis = action.timeoutSec * 1000L }
                CurlBuilder.headers(action) { secrets.get(it) }.forEach { (k, v) -> header(k, v) }
                if (!action.body.isNullOrBlank() && action.method.name != "GET") setBody(action.body!!)
            }
            val body = runCatching { r.bodyAsText() }.getOrNull()?.take(400)
            val ok = r.status.value in 200..299
            ActionResult(ok, r.status.value, System.currentTimeMillis() - t0, if (ok) action.successMessage else "${action.failMessage} (${r.status.value})", body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ActionResult(false, null, System.currentTimeMillis() - t0, "${action.failMessage}: ${e.message ?: e::class.simpleName}")
        }
    }

    override fun curl(action: CustomAction, revealSecrets: Boolean): String =
        CurlBuilder.build(action) { name -> if (revealSecrets) secrets.get(name) else "<$name>" }
}
