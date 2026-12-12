package dev.hearth.domain

import dev.hearth.model.ActionAuth
import dev.hearth.model.CustomAction
import java.util.Base64

/** Turns an action into the headers it will send, and into a curl command for the editor's preview. */
object CurlBuilder {
    /** Headers including auth. [secret] returns the secret value, or a placeholder when previewing. */
    fun headers(action: CustomAction, secret: (String) -> String?): Map<String, String> {
        val h = LinkedHashMap(action.headers)
        when (val a = action.auth) {
            ActionAuth.None -> Unit
            is ActionAuth.Bearer -> h["Authorization"] = "Bearer ${secret(a.secret.name) ?: ""}"
            is ActionAuth.Basic -> {
                val raw = secret(a.secret.name) ?: ""
                // The vault may hold either "password" or "user:password".
                val pair = if (raw.contains(':') && !raw.startsWith("<")) raw else "${a.user}:$raw"
                h["Authorization"] = "Basic " + Base64.getEncoder().encodeToString(pair.toByteArray())
            }
            is ActionAuth.ApiKeyHeader -> h[a.header] = secret(a.secret.name) ?: ""
        }
        return h
    }

    fun build(action: CustomAction, secret: (String) -> String?): String {
        val sb = StringBuilder("curl -X ${action.method.name} '${action.url.replace("'", "'\\''")}'")
        val previewAuth = action.auth
        headers(action) { name -> secret(name) }.forEach { (k, v) ->
            val shown = if (k.equals("Authorization", true) && previewAuth is ActionAuth.Basic && secret(previewAuth.secret.name)?.startsWith("<") == true)
                "Basic <${previewAuth.secret.name}>" else v
            sb.append(" \\\n  -H '").append(k).append(": ").append(shown.replace("'", "'\\''")).append("'")
        }
        if (!action.body.isNullOrBlank()) sb.append(" \\\n  -d '").append(action.body.replace("'", "'\\''")).append("'")
        return sb.toString()
    }
}
