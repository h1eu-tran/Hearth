package dev.hearth.domain

import dev.hearth.model.ActionAuth
import dev.hearth.model.Connections
import dev.hearth.model.CustomAction
import dev.hearth.model.HearthConfig
import java.net.URI

enum class ConnectionKind { HOME_ASSISTANT, AGENT, BLYNK }

enum class ConnectionPart { URL, HOME_HOST, TAILSCALE_HOST, PORT, CERTIFICATE, KEY_NAME }

/** A place a backup file wants this tablet to connect to, or send a stored key to, that the current setup doesn't. */
sealed interface AddressChange {
    /** The parts of one connection that differ. They are taken or left together: a new host with the old certificate is no use. */
    data class Connection(val kind: ConnectionKind, val parts: List<Part>) : AddressChange {
        data class Part(val part: ConnectionPart, val from: String, val to: String)
    }

    /** Buttons and services in the file send stored keys to the server [to]. */
    data class KeysSentTo(val to: String, val uses: List<Use>) : AddressChange {
        /** [usedBy] sends the key named [key] to exactly [address]. [from] is where that key goes now, empty when nowhere. */
        data class Use(val usedBy: String, val key: String, val address: String, val from: List<String>)
    }
}

/**
 * A backup file holds no keys, but it does name them and say where they are sent. One from someone else could point the
 * stored Home Assistant token at their own server, so every new address has to be confirmed by whoever restores the file.
 */
object BackupAddresses {
    fun changes(now: HearthConfig, file: HearthConfig): List<AddressChange> {
        val links = ConnectionKind.entries.mapNotNull { kind ->
            val old = parts(kind, now.connections); val new = parts(kind, file.connections)
            val diff = old.zip(new).filter { (a, b) -> a.second != b.second }.map { (a, b) -> AddressChange.Connection.Part(a.first, a.second, b.second) }
            if (diff.isEmpty()) null else AddressChange.Connection(kind, diff)
        }
        val known = sent(now).map { it.key to it.address }.toSet()
        // These two servers belong to the owner of the key, so anything on them may have it. Other servers can be shared with strangers.
        val own = setOf(now.connections.haToken.name to target(now.connections.haUrl), now.connections.blynkToken.name to target(now.connections.blynkServer))
        val keys = sent(file).filter { (it.key to it.address) !in known && (it.key to target(it.address)) !in own }.groupBy { target(it.address) }.map { (to, uses) ->
            AddressChange.KeysSentTo(to, uses.map { u -> AddressChange.KeysSentTo.Use(u.usedBy, u.key, u.address, (known + own).filter { it.first == u.key }.map { it.second }.distinct().sorted()) })
        }
        return links + keys
    }

    /**
     * The file's setup with every change that is not in [confirmed] left out: the connection stays as it is [now], and a
     * button or service comes in without its key. Changes are compared whole, so a confirmation never covers anything but what was shown.
     */
    fun keepUnconfirmed(now: HearthConfig, file: HearthConfig, confirmed: Set<AddressChange>): HearthConfig {
        val refused = changes(now, file).filter { it !in confirmed }
        val connections = refused.filterIsInstance<AddressChange.Connection>().fold(file.connections) { c, r -> keep(r.kind, now.connections, c) }
        val keys = refused.filterIsInstance<AddressChange.KeysSentTo>().flatMap { r -> r.uses.map { it.key to it.address } }.toSet()
        fun safe(auth: ActionAuth, address: String) = if (auth.key?.let { it to address } in keys) ActionAuth.None else auth
        return file.copy(
            connections = connections,
            actions = file.actions.map { it.copy(auth = safe(it.auth, it.address)) },
            services = file.services.map { it.copy(auth = safe(it.auth, it.url)) },
        )
    }

    private fun parts(kind: ConnectionKind, c: Connections): List<Pair<ConnectionPart, String>> = when (kind) {
        ConnectionKind.HOME_ASSISTANT -> listOf(ConnectionPart.URL to c.haUrl, ConnectionPart.KEY_NAME to c.haToken.name)
        ConnectionKind.AGENT -> listOf(
            ConnectionPart.HOME_HOST to c.agentLanHost, ConnectionPart.TAILSCALE_HOST to c.agentTailscaleHost, ConnectionPart.PORT to c.agentPort.toString(),
            ConnectionPart.CERTIFICATE to c.agentCertSha256, ConnectionPart.KEY_NAME to c.agentToken.name,
        )
        ConnectionKind.BLYNK -> listOf(ConnectionPart.URL to c.blynkServer, ConnectionPart.KEY_NAME to c.blynkToken.name)
    }

    private fun keep(kind: ConnectionKind, now: Connections, c: Connections) = when (kind) {
        ConnectionKind.HOME_ASSISTANT -> c.copy(haUrl = now.haUrl, haToken = now.haToken)
        ConnectionKind.AGENT -> c.copy(
            agentLanHost = now.agentLanHost, agentTailscaleHost = now.agentTailscaleHost, agentPort = now.agentPort,
            agentCertSha256 = now.agentCertSha256, agentToken = now.agentToken,
        )
        ConnectionKind.BLYNK -> c.copy(blynkServer = now.blynkServer, blynkToken = now.blynkToken)
    }

    private class Sent(val key: String, val address: String, val usedBy: String)

    /** A Host header can make a shared server pass the request on to another site, so it counts as part of the address. */
    private val CustomAction.address get() = headers.entries.filter { it.key.trim().equals("Host", true) }.fold(url) { a, h -> "$a (Host: ${h.value})" }

    private val ActionAuth.key get() = when (this) {
        ActionAuth.None -> null
        is ActionAuth.Bearer -> secret.name
        is ActionAuth.Basic -> secret.name
        is ActionAuth.ApiKeyHeader -> secret.name
    }

    private fun sent(c: HearthConfig): List<Sent> =
        c.actions.mapNotNull { a -> a.auth.key?.let { Sent(it, a.address, a.name) } } + c.services.mapNotNull { s -> s.auth.key?.let { Sent(it, s.url, s.name) } }

    /**
     * The server an address reaches, such as "http://nas.lan:8384". An address that could be read in more than one way, such as
     * "http://nas.lan@evil.example", stays whole, so it is shown as it is and never passes for a server that is already known.
     */
    internal fun target(url: String): String {
        val u = runCatching { URI(url) }.getOrNull()
        val scheme = u?.scheme?.lowercase()
        val standard = when (scheme) { "http" -> 80; "https" -> 443; else -> return url }
        if (u.host == null || u.rawUserInfo != null) return url
        return "$scheme://${u.host.lowercase()}" + if (u.port == -1 || u.port == standard) "" else ":${u.port}"
    }
}
