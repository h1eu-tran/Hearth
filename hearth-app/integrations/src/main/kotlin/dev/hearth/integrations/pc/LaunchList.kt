package dev.hearth.integrations.pc

import dev.hearth.model.LaunchItem
import dev.hearth.model.LaunchKind

/**
 * The launch list to keep on the tablet. The agent decides which items exist, their order, names and kinds.
 * What was chosen on the tablet (pinned, icon, colour) stays with items the agent still has.
 */
internal fun mergeLaunch(saved: List<LaunchItem>, fromAgent: List<AgentLaunchItem>): List<LaunchItem> {
    val byId = saved.associateBy { it.id }
    return fromAgent.distinctBy { it.id }.map { a ->
        val kind = when (a.kind.lowercase()) {
            "url" -> LaunchKind.URL
            "script" -> LaunchKind.SCRIPT
            else -> LaunchKind.APP
        }
        byId[a.id]?.copy(name = a.name, kind = kind) ?: LaunchItem(a.id, a.name, kind, icon = iconFor(a.id, kind))
    }
}

private fun iconFor(id: String, kind: LaunchKind) = when {
    id == "terminal" || kind == LaunchKind.SCRIPT -> "terminal"
    id == "taskmgr" -> "activity"
    kind == LaunchKind.URL -> "globe"
    else -> "app-window"
}
