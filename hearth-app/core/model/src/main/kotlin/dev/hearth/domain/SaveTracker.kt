package dev.hearth.domain

import dev.hearth.model.HearthConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SaveState {
    /** Nothing has been changed since the app started. */
    data object Idle : SaveState
    data object Saving : SaveState
    data class Saved(val atMs: Long) : SaveState
    /** The change is on screen but not on disk, so it would be gone after a restart. */
    data class Failed(val count: Long) : SaveState
}

/**
 * Every change a person makes goes through here, so the screen can always say whether it has reached the disk.
 * "Saved" is only said after the write has returned.
 */
class SaveTracker(private val config: ConfigRepository, private val now: () -> Long = System::currentTimeMillis, private val settleMs: Long = 350) {
    private val _state = MutableStateFlow<SaveState>(SaveState.Idle)
    val state: StateFlow<SaveState> = _state.asStateFlow()
    private val lock = Mutex()
    private var latest = 0L
    private var failures = 0L

    suspend fun update(change: (HearthConfig) -> HearthConfig): Result<Unit> = write(force = false, change)

    /** Writes what is on screen again, after a failure. */
    suspend fun retry(): Result<Unit> = write(force = true) { it }

    private suspend fun write(force: Boolean, change: (HearthConfig) -> HearthConfig): Result<Unit> {
        var mine = 0L
        // One at a time, so a write that failed can never be announced over a later one that worked.
        val r = lock.withLock { try {
            config.update { old ->
                change(old).also { if (mine == 0L && (force || it != old)) { mine = ++latest; _state.value = SaveState.Saving } }
            }
            // Every write holds the whole setup, so one that works also saves what failed before it.
            if (_state.value is SaveState.Failed) _state.value = SaveState.Saved(now())
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = SaveState.Failed(++failures)
            Result.failure(e)
        } }
        if (r.isFailure) return r
        if (mine != 0L) {
            // While someone is typing, stay on "Saving" instead of flickering with every letter.
            delay(settleMs)
            lock.withLock { if (latest == mine && _state.value == SaveState.Saving) _state.value = SaveState.Saved(now()) }
        }
        return r
    }
}
