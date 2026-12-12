package dev.hearth.integrations

import dev.hearth.model.ReconnectPolicy
import kotlin.random.Random

/** Reconnect delays that grow after each failure. Gentle saves battery; aggressive reconnects fast. */
class Backoff(policy: ReconnectPolicy) {
    private val startMs = if (policy == ReconnectPolicy.AGGRESSIVE) 1_000L else 3_000L
    private val maxMs = if (policy == ReconnectPolicy.AGGRESSIVE) 15_000L else 60_000L
    private var current = startMs

    fun next(): Long {
        val d = current
        current = (current * 2).coerceAtMost(maxMs)
        return d + Random.nextLong(d / 4 + 1)
    }

    fun reset() { current = startMs }
}
