package dev.hearth.integrations

import dev.hearth.domain.InMemoryMonitorHistory
import dev.hearth.domain.fake.InMemoryAlertCenter
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.InMemorySecretVault
import dev.hearth.integrations.net.RealNetworkRepository
import dev.hearth.integrations.net.ServiceProbe
import dev.hearth.integrations.net.SpeedTest
import dev.hearth.model.ActionAuth
import dev.hearth.model.Connections
import dev.hearth.model.Health
import dev.hearth.model.HearthConfig
import dev.hearth.model.SecretRef
import dev.hearth.model.Service
import dev.hearth.model.ServiceKind
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class ServiceWatchTest {
    @Test
    fun home_assistant_is_checked_at_the_address_on_the_connections_page() = runTest {
        val old = "http://192.168.1.199:8123"
        val config = InMemoryConfigRepository(HearthConfig(
            connections = Connections(haUrl = old),
            services = listOf(
                Service("ha", "Home Assistant", ServiceKind.HOME_ASSISTANT, old, ActionAuth.Bearer(SecretRef("k"))),
                Service("nas", "NAS", ServiceKind.GENERIC, "http://nas.lan", ActionAuth.Bearer(SecretRef("k"))),
            ),
        ))
        val asked = CopyOnWriteArrayList<String>()
        val http = HttpClient(MockEngine.create {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { req ->
                asked += req.url.host
                assertEquals("only the NAS gets its key", if (req.url.host == "nas.lan") "Bearer secret" else null, req.headers["Authorization"])
                if (req.url.host == "192.168.1.198" || req.url.host == "nas.lan") respond("{}") else throw IOException("gone")
            }
        })
        val net = RealNetworkRepository(
            backgroundScope, config, ServiceProbe(http, InMemorySecretVault(mapOf("k" to "secret"))), SpeedTest(http),
            InMemoryMonitorHistory(), InMemoryAlertCenter(), MutableStateFlow(true), MutableStateFlow(null),
        ) { null }
        backgroundScope.launch { net.watchServices() }

        assertEquals("No answer at the old address", Health.DOWN, net.state.first { it.services.isNotEmpty() }.services["ha"]?.health)
        asked.clear()
        val changed = currentTime
        // The field saves on every key.
        for (typed in listOf("http://192.168.1.1", "http://192.168.1.19", "http://192.168.1.198:8123")) {
            config.update { it.copy(connections = it.connections.copy(haUrl = typed)) }
            testScheduler.runCurrent()
        }
        val up = net.state.first { it.services["ha"]?.health == Health.UP }
        assertNull(up.services["ha"]?.detail)
        assertTrue("without waiting for the next round", currentTime - changed < 5_000)
        assertEquals("half-typed addresses are left alone", setOf("192.168.1.198", "nas.lan"), asked.toSet())
        assertEquals(Health.UP, up.services["nas"]?.health)
    }
}
