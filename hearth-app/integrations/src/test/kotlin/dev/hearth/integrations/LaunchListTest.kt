package dev.hearth.integrations

import dev.hearth.domain.DemoConfig
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.InMemorySecretVault
import dev.hearth.integrations.pc.AgentLaunchItem
import dev.hearth.integrations.pc.BlynkClient
import dev.hearth.integrations.pc.RealPcRepository
import dev.hearth.integrations.pc.mergeLaunch
import dev.hearth.model.LaunchItem
import dev.hearth.model.LaunchKind
import dev.hearth.model.ReconnectPolicy
import dev.hearth.model.Tint
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchListTest {
    @Test
    fun keepsTheTabletsChoicesAndDropsWhatTheAgentNoLongerHas() {
        val saved = listOf(
            LaunchItem("gone", "Old app", pinned = true),
            LaunchItem("browser", "Browser", LaunchKind.APP, "star", Tint.MINT, pinned = true),
        )
        val merged = mergeLaunch(saved, listOf(
            AgentLaunchItem("explorer", "File Explorer"),
            AgentLaunchItem("browser", "Trình duyệt", "url"),
            AgentLaunchItem("backup", "backup.ps1", "script"),
            AgentLaunchItem("explorer", "Twice"),
        ))
        assertEquals(listOf("explorer", "browser", "backup"), merged.map { it.id })
        assertEquals(LaunchItem("browser", "Trình duyệt", LaunchKind.URL, "star", Tint.MINT, pinned = true), merged[1])
        assertEquals(LaunchKind.SCRIPT, merged[2].kind)
    }

    @Test
    fun connectingSavesTheAgentsList() = runTest {
        val base = DemoConfig.config
        val config = InMemoryConfigRepository(base.copy(
            launch = emptyList(),
            connections = base.connections.copy(agentLanHost = "pc", agentCertSha256 = "aa"),
        ))
        val vault = InMemorySecretVault().apply { put(base.connections.agentToken.name, "t") }
        val http = HttpClient(MockEngine { r ->
            if (r.url.encodedPath == "/v1/info") respond("""{"hostname":"PC","launch":[{"id":"terminal","name":"Terminal","kind":"app"}]}""")
            else respond("", HttpStatusCode.NotFound)
        })
        val repo = RealPcRepository(backgroundScope, config, vault, BlynkClient(http, { "http://x" }, { null }), MutableStateFlow(true), { null }, { Backoff(ReconnectPolicy.GENTLE) }, { _, _ -> http }) { _, _ -> }
        repo.start()
        assertEquals(listOf("Terminal"), config.config.first { it.launch.isNotEmpty() }.launch.map { it.name })
    }

    /** Screen preview is switched on at the PC, often long after the tablet connected. */
    @Test
    fun refreshSeesWhatChangedOnThePc() = runTest {
        val base = DemoConfig.config
        val config = InMemoryConfigRepository(base.copy(launch = emptyList(), connections = base.connections.copy(agentLanHost = "pc", agentCertSha256 = "aa")))
        val vault = InMemorySecretVault().apply { put(base.connections.agentToken.name, "t") }
        var info = """{"hostname":"PC","screenPreview":false,"launch":[{"id":"a","name":"A"}]}"""
        val http = HttpClient(MockEngine { r -> if (r.url.encodedPath == "/v1/info") respond(info) else respond("", HttpStatusCode.NotFound) })
        val repo = RealPcRepository(backgroundScope, config, vault, BlynkClient(http, { "http://x" }, { null }), MutableStateFlow(true), { null }, { Backoff(ReconnectPolicy.GENTLE) }, { _, _ -> http }) { _, _ -> }
        repo.start()
        config.config.first { it.launch.isNotEmpty() }
        repo.stop()
        assertEquals(false, repo.state.value.screenPreviewAllowed)
        info = """{"hostname":"PC","screenPreview":true,"launch":[{"id":"b","name":"B"}]}"""
        repo.refresh()
        assertEquals(true, repo.state.value.screenPreviewAllowed)
        assertEquals(listOf("B"), config.config.value.launch.map { it.name })
    }
}
