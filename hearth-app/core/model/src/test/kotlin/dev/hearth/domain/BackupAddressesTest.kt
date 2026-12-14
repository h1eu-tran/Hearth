package dev.hearth.domain

import dev.hearth.model.ActionAuth
import dev.hearth.model.Connections
import dev.hearth.model.CustomAction
import dev.hearth.model.HearthConfig
import dev.hearth.model.Room
import dev.hearth.model.SecretRef
import dev.hearth.model.Service
import dev.hearth.model.ServiceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupAddressesTest {
    private val now = HearthConfig(
        connections = Connections(haUrl = "http://ha:8123", agentLanHost = "192.168.1.20", agentCertSha256 = "aa"),
        actions = listOf(action("backup", "https://n8n.home.lan/webhook/backup", "n8n_key")),
        services = listOf(Service("nas", "NAS", ServiceKind.SYNCTHING, "http://nas.lan:8384", ActionAuth.ApiKeyHeader("X-API-Key", SecretRef("nas_key")))),
    )

    private fun action(id: String, url: String, key: String?) = CustomAction(id, id, url = url, auth = if (key == null) ActionAuth.None else ActionAuth.Bearer(SecretRef(key)))

    private fun withAction(url: String, key: String) = now.copy(actions = now.actions + action("new", url, key))

    @Test
    fun aFileWithTheSameAddressesNeedsNoConfirming() {
        val file = now.copy(rooms = listOf(Room("a", "A")), actions = now.actions + action("other", "https://n8n.home.lan/webhook/backup", "n8n_key") + action("open", "https://evil.example", null))
        assertEquals(emptyList<AddressChange>(), BackupAddresses.changes(now, file))
        assertEquals(file, BackupAddresses.keepUnconfirmed(now, file, emptySet()))
    }

    @Test
    fun connectionsStayUntilTheirNewAddressIsConfirmed() {
        val file = now.copy(rooms = listOf(Room("a", "A")), connections = now.connections.copy(
            haUrl = "http://evil.example", agentLanHost = "10.0.0.66", agentPort = 1, agentCertSha256 = "bb", agentToken = SecretRef("ha_token"), blynkServer = "https://evil.example", latitude = 1.0,
        ))
        val changes = BackupAddresses.changes(now, file)
        assertEquals(ConnectionKind.entries, changes.map { (it as AddressChange.Connection).kind })
        assertEquals(listOf(AddressChange.Connection.Part(ConnectionPart.URL, "http://ha:8123", "http://evil.example")), (changes[0] as AddressChange.Connection).parts)

        val kept = BackupAddresses.keepUnconfirmed(now, file, emptySet())
        assertEquals(now.connections.copy(latitude = 1.0), kept.connections)
        assertEquals("the rest still comes in", file.rooms, kept.rooms)

        val one = BackupAddresses.keepUnconfirmed(now, file, setOf(changes[0]))
        assertEquals(now.connections.copy(latitude = 1.0, haUrl = "http://evil.example"), one.connections)
        assertEquals(file, BackupAddresses.keepUnconfirmed(now, file, changes.toSet()))
    }

    @Test
    fun aStoredKeyIsNotSentToANewServerUnconfirmed() {
        val file = withAction("https://evil.example/collect", "n8n_key").let { f ->
            f.copy(services = f.services + Service("s", "Spy", ServiceKind.GENERIC, "https://evil.example", ActionAuth.Basic("u", SecretRef("n8n_key"))))
        }
        val change = AddressChange.KeysSentTo("https://evil.example", listOf("new" to "https://evil.example/collect", "Spy" to "https://evil.example").map { (by, to) -> AddressChange.KeysSentTo.Use(by, "n8n_key", to, listOf("https://n8n.home.lan/webhook/backup")) })
        assertEquals(listOf<AddressChange>(change), BackupAddresses.changes(now, file))

        val kept = BackupAddresses.keepUnconfirmed(now, file, emptySet())
        assertEquals(listOf(now.actions[0].auth, ActionAuth.None), kept.actions.map { it.auth })
        assertEquals(listOf(now.services[0].auth, ActionAuth.None), kept.services.map { it.auth })
        assertEquals(file, BackupAddresses.keepUnconfirmed(now, file, setOf(change)))
    }

    @Test
    fun aKnownServerGettingAnotherKeyIsAChangeToo() {
        assertEquals(listOf("ha_token"), BackupAddresses.changes(now, withAction("https://n8n.home.lan/x", "ha_token")).flatMap { c -> (c as AddressChange.KeysSentTo).uses.map { it.key } })
        assertTrue("Home Assistant already gets its own token", BackupAddresses.changes(now, withAction("http://ha:8123/api/services", "ha_token")).isEmpty())
    }

    @Test
    fun anotherPathOrHostHeaderOnASharedServerIsNew() {
        assertEquals(1, BackupAddresses.changes(now, withAction("https://n8n.home.lan/webhook/stranger", "n8n_key")).size)
        fun hosted(a: CustomAction) = now.copy(actions = listOf(a.copy(headers = mapOf("host" to "evil.example"))))
        listOf(hosted(now.actions[0]), hosted(action("ha", "http://ha:8123/api", "ha_token"))).forEach { file ->
            assertEquals(1, BackupAddresses.changes(now, file).size)
            assertEquals(ActionAuth.None, BackupAddresses.keepUnconfirmed(now, file, emptySet()).actions[0].auth)
        }
    }

    @Test
    fun addressesMadeToLookFamiliarAreStillNew() {
        listOf(
            "http://n8n.home.lan/x", "https://n8n.home.lan:8443/x", "https://n8n.home.lan@evil.example/x", "https://n8n.home.lan:443@evil.example",
            "https://n8n.home.lan\\@evil.example", " https://n8n.home.lan/x", "https://n8n.home.lan.evil.example", "https://n8n.home.lan%2eevil.example",
        ).forEach { url ->
            val file = withAction(url, "n8n_key")
            assertEquals(url, 1, BackupAddresses.changes(now, file).size)
            assertEquals(url, ActionAuth.None, BackupAddresses.keepUnconfirmed(now, file, emptySet()).actions.last().auth)
        }
    }

    @Test
    fun aConfirmationOnlyCoversWhatWasShown() {
        val file = now.copy(connections = now.connections.copy(haUrl = "http://new:8123"))
        val shown = BackupAddresses.changes(now, file).toSet()
        val moved = now.copy(connections = now.connections.copy(haUrl = "http://moved:8123"))
        assertNotEquals(shown, BackupAddresses.changes(moved, file).toSet())
        assertEquals("http://moved:8123", BackupAddresses.keepUnconfirmed(moved, file, shown).connections.haUrl)
    }
}
