package dev.hearth.model

import kotlinx.serialization.Serializable

/** What the PC's agent says about itself. [phase]: idle, checking, downloading, installing or failed. [available] is a newer version, if any. */
@Serializable data class AgentUpdate(val version: String, val available: String? = null, val phase: String = "idle", val error: String? = null, val canInstall: Boolean = true)
