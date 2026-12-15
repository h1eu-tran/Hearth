package dev.hearth.domain

import dev.hearth.model.AlertLevel
import dev.hearth.model.Condition
import dev.hearth.model.Measure
import dev.hearth.model.measure
import dev.hearth.model.Health
import dev.hearth.model.HearthConfig
import dev.hearth.model.NetState
import dev.hearth.model.PcPower
import dev.hearth.model.PcPowerAction
import dev.hearth.model.PcState
import dev.hearth.model.Requirement
import dev.hearth.model.Scene
import dev.hearth.model.SceneRunState
import dev.hearth.model.Step
import dev.hearth.model.StepRun
import dev.hearth.model.StepStatus
import dev.hearth.model.idempotent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/** Saves scene runs so a run can be resumed or marked cancelled after a crash or restart. */
interface SceneRunStore {
    suspend fun save(run: SceneRunState)
    suspend fun unfinished(): List<SceneRunState>
    suspend fun clear(runId: String)
}

class InMemorySceneRunStore : SceneRunStore {
    private val runs = mutableMapOf<String, SceneRunState>()
    override suspend fun save(run: SceneRunState) { runs[run.runId] = run }
    override suspend fun unfinished() = runs.values.filter { !it.finished }
    override suspend fun clear(runId: String) { runs.remove(runId) }
}

/** Steps that need the internet while it is down wait here and run when it comes back. */
class OfflineQueue {
    private val _items = MutableStateFlow<List<Pair<String, Step>>>(emptyList())
    val items: StateFlow<List<Pair<String, Step>>> = _items.asStateFlow()
    fun add(source: String, step: Step) = _items.update { it + (source to step) }
    fun drain(): List<Pair<String, Step>> { val all = _items.value; _items.value = emptyList(); return all }
}

/** The wait before a failed step is tried again. */
private const val RETRY_GAP_MS = 2_000L

/** Facts conditions are checked against. */
data class ConditionContext(
    val pc: PcState,
    val net: NetState,
    val deviceOn: (String) -> Boolean?,
    val now: LocalTime,
    /** A device's measurement, null when it has none or can't be reached right now. */
    val measure: (String, Measure) -> Double? = { _, _ -> null },
)

object Conditions {
    fun check(c: Condition, ctx: ConditionContext): Boolean = when (c) {
        is Condition.PcIs -> ctx.pc.isOn == c.on
        is Condition.DeviceIs -> ctx.deviceOn(c.deviceId) == c.on
        is Condition.InternetUp -> (ctx.net.internet == Health.UP) == c.up
        is Condition.AtHome -> ctx.net.atHome == c.home
        // Not knowing the number is not the number being high or low.
        is Condition.ReadingIs -> ctx.measure(c.deviceId, c.measure)?.let { if (c.above) it > c.value else it < c.value } ?: false
        is Condition.TimeBetween -> {
            val m = ctx.now.hour * 60 + ctx.now.minute
            if (c.fromMinute <= c.toMinute) m in c.fromMinute until c.toMinute
            else m >= c.fromMinute || m < c.toMinute
        }
    }

    fun all(list: List<Condition>, ctx: ConditionContext) = list.all { check(it, ctx) }
}

class SceneEngine(
    private val scope: CoroutineScope,
    private val config: ConfigRepository,
    private val pc: PcRepository,
    private val home: HomeRepository,
    private val network: NetworkRepository,
    private val actions: ActionRunner,
    private val tablet: TabletControl,
    private val alerts: AlertCenter,
    private val store: SceneRunStore,
    private val labeler: StepLabeler,
    private val clock: Clock = SystemClock,
) {
    private val _current = MutableStateFlow<SceneRunState?>(null)
    val current: StateFlow<SceneRunState?> = _current.asStateFlow()
    val offlineQueue = OfflineQueue()
    private var job: Job? = null
    private val waiting = ArrayDeque<() -> Unit>()

    fun run(scene: Scene): String = start(scene.id, scene.name, scene.steps, scene.skipOnFail, scene.retries)

    fun runSteps(name: String, steps: List<Step>): String = start("adhoc", name, steps, skipOnFail = true)

    /** For schedules and automations: waits for the run in progress instead of cutting it off. */
    fun runWhenFree(scene: Scene) = whenFree { run(scene) }
    fun runStepsWhenFree(name: String, steps: List<Step>) = whenFree { runSteps(name, steps) }

    private fun whenFree(start: () -> Unit) {
        synchronized(waiting) { waiting.addLast(start) }
        startNext()
    }

    private fun startNext() = synchronized(waiting) {
        if (job?.isActive != true) waiting.removeFirstOrNull()?.invoke()
    }

    fun cancel() {
        job?.cancel()
    }

    fun dismiss() {
        if (_current.value?.finished == true) _current.value = null
    }

    /** Called once at start-up. Resumes runs whose remaining steps are all safe to repeat, cancels the rest. */
    suspend fun recover() {
        for (run in store.unfinished()) {
            val cfg = config.config.value
            val scene = cfg.scene(run.sceneId)
            fun StepRun.waiting() = status == StepStatus.PENDING || status == StepStatus.RUNNING
            // Halfway through an "if" there is no going on: asking again could now pick its other side.
            val inside = run.steps.any { it.depth > 0 && it.waiting() }
            val next = run.steps.filter { it.depth == 0 }.indexOfFirst { it.waiting() }
            val remaining = if (next < 0) emptyList() else scene?.steps?.drop(next).orEmpty()
            if (scene != null && !inside && remaining.isNotEmpty() && remaining.all { it.idempotent }) {
                alerts.log("Resumed ${run.sceneName}", "rotate-ccw")
                store.clear(run.runId)
                start(scene.id, scene.name, remaining, scene.skipOnFail, scene.retries)
            } else {
                store.save(run.copy(finished = true, cancelled = true))
                store.clear(run.runId)
                alerts.raise("${run.sceneName} was interrupted", AlertLevel.WARN, "The app restarted during the scene, so it was stopped.")
            }
        }
    }

    /** Runs queued cloud steps once the internet is back. */
    fun flushQueue() {
        val items = offlineQueue.drain()
        if (items.isEmpty()) return
        scope.launch {
            for ((source, step) in items) {
                runCatching { execute(step) }.onFailure { alerts.raise("Queued step failed: ${labeler.label(step)}", AlertLevel.WARN, source = source) }
            }
        }
    }

    private fun start(sceneId: String, name: String, steps: List<Step>, skipOnFail: Boolean, retries: Int = 0): String {
        job?.cancel()
        val runId = UUID.randomUUID().toString()
        val initial = SceneRunState(
            runId = runId, sceneId = sceneId, sceneName = name,
            steps = steps.map { StepRun(labeler.label(it), StepStatus.PENDING) },
            startedMs = clock.nowMs(),
        )
        _current.value = initial
        job = scope.launch {
            store.save(initial)
            var stopped = false
            try {
                // Grows while running: an "if" puts the steps of the side it picked right behind itself.
                val todo = steps.map { it to 0 }.toMutableList()
                var i = -1
                while (++i < todo.size) {
                    val (step, depth) = todo[i]
                    // Another run may have taken over while this one was between two steps.
                    ensureActive()
                    if (stopped) { mark(i, StepStatus.SKIPPED); continue }
                    if (step is Step.If) {
                        val held = Conditions.all(step.conditions, context())
                        val picked = if (held) step.then else step.otherwise
                        todo.addAll(i + 1, picked.map { it to depth + 1 })
                        val added = picked.map { StepRun(labeler.label(it), StepStatus.PENDING, depth = depth + 1) }
                        _current.update { s -> if (s == null || s.runId != runId || i !in s.steps.indices) s else s.copy(steps = s.steps.take(i) + s.steps[i].copy(label = labeler.answer(step, held), status = if (picked.isEmpty()) StepStatus.SKIPPED else StepStatus.DONE) + added + s.steps.drop(i + 1)) }
                        _current.value?.takeIf { it.runId == runId }?.let { store.save(it) }
                        continue
                    }
                    mark(i, StepStatus.RUNNING)
                    var outcome = attempt(step)
                    var tried = 0
                    // A device that didn't answer or a PC still waking up often works a moment later.
                    while (outcome is StepOutcome.Failed && tried < retries) {
                        tried++
                        mark(i, StepStatus.RUNNING, "Retry $tried of $retries: ${outcome.reason}")
                        delay(RETRY_GAP_MS)
                        outcome = attempt(step)
                    }
                    when (outcome) {
                        is StepOutcome.Done -> mark(i, StepStatus.DONE, outcome.detail ?: if (tried > 0) "Worked on retry $tried" else null)
                        is StepOutcome.Queued -> mark(i, StepStatus.SKIPPED, outcome.detail)
                        is StepOutcome.Failed -> {
                            mark(i, StepStatus.FAILED, outcome.reason)
                            if (!skipOnFail) stopped = true
                        }
                    }
                    _current.value?.let { store.save(it) }
                }
                val done = _current.value!!.copy(finished = true)
                _current.value = done
                store.clear(runId)
                if (done.failed) alerts.raise("$name finished with errors", AlertLevel.WARN, source = "scene")
                else alerts.log("Ran $name", "sparkles")
            } catch (e: CancellationException) {
                // When another scene took over, the state already belongs to that one.
                _current.update { s -> if (s == null || s.runId != runId) s else s.copy(finished = true, cancelled = true, steps = s.steps.map { if (it.status == StepStatus.PENDING || it.status == StepStatus.RUNNING) it.copy(status = StepStatus.CANCELLED) else it }) }
                store.clear(runId)
                alerts.log("Cancelled $name", "x")
                throw e
            }
        }.also { j -> j.invokeOnCompletion { scope.launch { startNext() } } }
        return runId
    }

    private fun context() = ConditionContext(
        pc = pc.state.value,
        net = network.state.value,
        deviceOn = { id -> home.devices.value[id]?.on },
        now = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.nowMs()), ZoneId.systemDefault()).toLocalTime(),
        measure = { id, m -> home.devices.value[id]?.takeIf { it.available }?.measure(m) },
    )

    private fun mark(i: Int, status: StepStatus, detail: String? = null) {
        _current.update { s ->
            s?.copy(steps = s.steps.mapIndexed { idx, r -> if (idx == i) r.copy(status = status, detail = detail) else r })
        }
    }

    private suspend fun attempt(step: Step): StepOutcome = try {
        withTimeout(step.timeoutSec * 1000L) { execute(step) }
    } catch (e: TimeoutCancellationException) {
        StepOutcome.Failed("Timed out after ${step.timeoutSec}s")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        StepOutcome.Failed(e.message ?: e::class.simpleName.orEmpty())
    }

    private sealed interface StepOutcome {
        data class Done(val detail: String? = null) : StepOutcome
        data class Queued(val detail: String) : StepOutcome
        data class Failed(val reason: String) : StepOutcome
    }

    private suspend fun needAgent(step: Step): StepOutcome? {
        if (pc.state.value.isOn && pc.state.value.agent == dev.hearth.model.Link.CONNECTED) return null
        // Wait for the agent (for example right after a power-on step).
        return if (pc.awaitAgent(step.timeoutSec)) null else StepOutcome.Failed("PC is not reachable")
    }

    private suspend fun execute(step: Step): StepOutcome = when (step) {
        is Step.Delay -> { delay(step.seconds * 1000L); StepOutcome.Done() }
        is Step.PcPower -> {
            val r = pc.run(step.action)
            when {
                r.isFailure -> StepOutcome.Failed(r.exceptionOrNull()?.message ?: "Failed")
                step.action == PcPowerAction.ON -> if (pc.awaitAgent(step.timeoutSec)) StepOutcome.Done() else StepOutcome.Failed("Agent did not connect")
                else -> StepOutcome.Done()
            }
        }
        is Step.DeviceSet -> home.send(step.deviceId, step.command).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.OpenOnPc -> needAgent(step) ?: pc.launch(step.launchId).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.OpenApp -> needAgent(step) ?: pc.openApp(step.appId, step.name).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        // A PC that is off has nothing open, and waiting for it would only hold up the rest of a "good night" scene.
        is Step.CloseApp -> if (pc.state.value.power in setOf(PcPower.OFF, PcPower.SLEEPING, PcPower.SHUTTING_DOWN)) StepOutcome.Done() else needAgent(step) ?: pc.closeApp(step.appId, step.name).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.PcVolume -> needAgent(step) ?: pc.setVolume(step.level).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.OpenLink -> needAgent(step) ?: pc.openLink(step.url).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.PcKeys -> needAgent(step) ?: pc.sendKeys(step.combo).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.PcText -> needAgent(step) ?: pc.sendText(step.text).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.PcMedia -> needAgent(step) ?: pc.media(step.cmd).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.HaRun -> home.runThing(step.entityId, step.message).fold({ StepOutcome.Done() }, { StepOutcome.Failed(it.message ?: "Failed") })
        is Step.Notice -> { alerts.raise(step.text, AlertLevel.INFO); StepOutcome.Done() }
        // start() replaces it with the steps of one side, so it never gets here by itself.
        is Step.If -> StepOutcome.Failed("Nothing to run")
        is Step.TabletBrightness -> { tablet.setBrightness(step.percent); StepOutcome.Done() }
        is Step.RunAction -> {
            val action = config.config.value.action(step.actionId)
            when {
                action == null -> StepOutcome.Failed("Action not found")
                Requirement.INTERNET in action.requires && network.state.value.internet == Health.DOWN -> {
                    offlineQueue.add(action.name, step); StepOutcome.Queued("Queued until the internet is back")
                }
                Requirement.PC_ON in action.requires && !pc.state.value.isOn -> StepOutcome.Failed("PC is off")
                else -> {
                    val r = actions.run(action)
                    if (r.ok) StepOutcome.Done(r.message) else StepOutcome.Failed(r.message)
                }
            }
        }
    }
}

fun interface StepLabeler {
    fun label(step: Step): String
    /** What an "if" reads once it has looked, so a tick beside it isn't taken for a yes. */
    fun answer(step: Step.If, held: Boolean): String = label(step)
}

/** English labels, used by tests and as a fallback. The app supplies translated ones. */
class DefaultStepLabeler(private val cfg: () -> HearthConfig) : StepLabeler {
    override fun label(step: Step): String = when (step) {
        is Step.PcPower -> "PC: ${step.action.name.lowercase()}"
        is Step.DeviceSet -> "${cfg().device(step.deviceId)?.name ?: step.deviceId}: ${describe(step.command)}"
        is Step.OpenOnPc -> "Open ${cfg().launch.firstOrNull { it.id == step.launchId }?.name ?: step.launchId}"
        is Step.OpenApp -> "Open ${step.name}"
        is Step.CloseApp -> "Close ${step.name}"
        is Step.OpenLink -> "Open ${step.url}"
        is Step.PcKeys -> "Press ${step.combo}"
        is Step.PcText -> "Type “${step.text}”"
        is Step.PcMedia -> "Media: ${step.cmd.name.lowercase().replace('_', ' ')}"
        is Step.HaRun -> "Home Assistant: ${step.name}"
        is Step.Notice -> "Notify “${step.text}”"
        is Step.RunAction -> cfg().action(step.actionId)?.name ?: step.actionId
        is Step.Delay -> "Wait ${step.seconds}s"
        is Step.PcVolume -> "PC volume ${step.level}%"
        is Step.TabletBrightness -> "Tablet brightness ${step.percent}%"
        is Step.If -> "If ${ConditionWords.all(step.conditions, cfg(), dev.hearth.model.Language.EN)}"
    }

    override fun answer(step: Step.If, held: Boolean) = (if (held) "Yes: " else "No: ") + ConditionWords.all(step.conditions, cfg(), dev.hearth.model.Language.EN)

    companion object {
        fun describe(c: dev.hearth.model.DeviceCommand): String = when (c) {
            is dev.hearth.model.DeviceCommand.Power -> if (c.on) "on" else "off"
            dev.hearth.model.DeviceCommand.Toggle -> "toggle"
            is dev.hearth.model.DeviceCommand.Brightness -> "${c.percent}%"
            is dev.hearth.model.DeviceCommand.ColorTemp -> "${c.kelvin}K"
            is dev.hearth.model.DeviceCommand.Color -> "#%06X".format(c.rgb and 0xFFFFFF)
            is dev.hearth.model.DeviceCommand.Effect -> c.name
            is dev.hearth.model.DeviceCommand.Speed -> c.level?.let { "speed $it" } ?: "speed ${c.percent}%"
            is dev.hearth.model.DeviceCommand.Mode -> c.name
            is dev.hearth.model.DeviceCommand.Preset -> "preset ${DeviceWords.ac(c.name)}"
            is dev.hearth.model.DeviceCommand.FanMode -> "fan ${DeviceWords.ac(c.name)}"
            is dev.hearth.model.DeviceCommand.Temperature -> "${c.celsius}°"
            is dev.hearth.model.DeviceCommand.Press -> c.buttonLabel
            is dev.hearth.model.DeviceCommand.Oscillate -> if (c.on) "swing on" else "swing off"
            is dev.hearth.model.DeviceCommand.Control -> "${DeviceWords.control(c.name, dev.hearth.model.Language.EN)} ${c.valueName ?: DeviceWords.option(c.value, dev.hearth.model.Language.EN)}".trim()
        }
    }
}
