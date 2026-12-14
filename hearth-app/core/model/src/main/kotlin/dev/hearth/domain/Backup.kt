package dev.hearth.domain

import dev.hearth.model.ActionAuth
import dev.hearth.model.AutomationAction
import dev.hearth.model.HearthConfig
import dev.hearth.model.Step
import dev.hearth.model.Trigger
import kotlinx.serialization.json.Json

val HearthJson: Json = Json {
    prettyPrint = true
    encodeDefaults = true
    ignoreUnknownKeys = true
    classDiscriminator = "type"
    explicitNulls = false
}

/** Problems found in a config. Errors block a restore; warnings are shown but allowed. */
data class ConfigIssue(val error: Boolean, val message: String)

object Backup {
    fun encode(config: HearthConfig): String = HearthJson.encodeToString(HearthConfig.serializer(), config)

    fun decode(text: String): Result<HearthConfig> = runCatching { HearthJson.decodeFromString(HearthConfig.serializer(), text) }

    private val tokenLike = Regex("""(?i)^(bearer|basic)\s+\S{8,}|^[A-Za-z0-9_\-]{32,}$""")

    fun validate(c: HearthConfig): List<ConfigIssue> {
        val issues = mutableListOf<ConfigIssue>()
        fun err(m: String) = issues.add(ConfigIssue(true, m))
        fun warn(m: String) = issues.add(ConfigIssue(false, m))

        if (c.schema > HearthConfig.SCHEMA) err("This backup is from a newer version of Hearth (schema ${c.schema}).")
        fun dupes(name: String, ids: List<String>) = ids.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { err("$name id \"$it\" is used twice.") }
        dupes("Room", c.rooms.map { it.id })
        dupes("Device", c.devices.map { it.id })
        dupes("Scene", c.scenes.map { it.id })
        dupes("Automation", c.automations.map { it.id })
        dupes("Action", c.actions.map { it.id })
        dupes("Service", c.services.map { it.id })
        dupes("Monitor", c.monitors.map { it.id })

        val roomIds = c.rooms.map { it.id }.toSet()
        val deviceIds = c.devices.map { it.id }.toSet()
        val actionIds = c.actions.map { it.id }.toSet()
        val launchIds = c.launch.map { it.id }.toSet()
        val sceneIds = c.scenes.map { it.id }.toSet()

        c.devices.filter { it.roomId !in roomIds }.forEach { warn("${it.name} is in a room that does not exist.") }

        fun checkSteps(owner: String, steps: List<Step>) = steps.forEach { s ->
            when (s) {
                is Step.DeviceSet -> if (s.deviceId !in deviceIds) warn("$owner uses a device that does not exist.")
                is Step.RunAction -> if (s.actionId !in actionIds) warn("$owner uses an action that does not exist.")
                is Step.OpenOnPc -> if (s.launchId !in launchIds) warn("$owner opens an app that is not in the launcher.")
                is Step.OpenLink -> if (!s.url.startsWith("http://", true) && !s.url.startsWith("https://", true)) warn("$owner opens a link that isn't a web address.")
                else -> Unit
            }
        }
        c.scenes.forEach { checkSteps("Scene \"${it.name}\"", it.steps) }
        c.automations.forEach { a ->
            (a.trigger as? Trigger.DeviceSwitched)?.let { if (it.deviceId !in deviceIds) warn("Automation \"${a.name}\" waits for a device that does not exist.") }
            when (val act = a.action) {
                is AutomationAction.RunScene -> if (act.sceneId !in sceneIds) warn("Automation \"${a.name}\" runs a scene that does not exist.")
                is AutomationAction.RunSteps -> checkSteps("Automation \"${a.name}\"", act.steps)
                is AutomationAction.Alert -> Unit
            }
        }
        c.actions.forEach { a ->
            if (!a.url.startsWith("http://") && !a.url.startsWith("https://")) err("Action \"${a.name}\" needs a URL that starts with http:// or https://.")
            a.headers.forEach { (k, v) ->
                if (tokenLike.containsMatchIn(v.trim())) warn("Action \"${a.name}\" has a header \"$k\" that looks like a secret. Move it to the vault and use Auth instead.")
            }
        }
        return issues
    }

    /** Names of every vault secret the config refers to, so the restore screen can list what to re-enter. */
    fun secretNames(c: HearthConfig): Set<String> {
        val names = mutableSetOf(c.connections.haToken.name, c.connections.agentToken.name, c.connections.blynkToken.name)
        fun auth(a: ActionAuth) = when (a) {
            ActionAuth.None -> Unit
            is ActionAuth.Bearer -> names += a.secret.name
            is ActionAuth.Basic -> names += a.secret.name
            is ActionAuth.ApiKeyHeader -> names += a.secret.name
        }
        c.actions.forEach { auth(it.auth) }
        c.services.forEach { auth(it.auth) }
        return names
    }
}
