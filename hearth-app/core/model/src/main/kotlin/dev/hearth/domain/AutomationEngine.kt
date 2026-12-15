package dev.hearth.domain

import dev.hearth.model.AlertLevel
import dev.hearth.model.measure
import dev.hearth.model.Automation
import dev.hearth.model.AutomationAction
import dev.hearth.model.Battery
import dev.hearth.model.Health
import dev.hearth.model.Link
import dev.hearth.model.StateOp
import dev.hearth.model.PcPower
import dev.hearth.model.SunEvent
import dev.hearth.model.Trigger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Runs automations on the tablet. Time and sun triggers are checked every 20 seconds;
 * state triggers react to changes in the PC, network and device flows.
 */
class AutomationEngine(
    private val scope: CoroutineScope,
    private val config: ConfigRepository,
    private val pc: PcRepository,
    private val home: HomeRepository,
    private val network: NetworkRepository,
    private val scenes: SceneEngine,
    private val alerts: AlertCenter,
    /** Last time someone touched the tablet. */
    private val lastInteractionMs: StateFlow<Long>,
    private val clock: Clock = SystemClock,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val battery: StateFlow<Battery?> = MutableStateFlow(null),
) {
    private val lastFired = mutableMapOf<String, Long>()
    /** The scheduled minute each one last ran for. Moving a schedule to later the same day is a new minute, so it runs again. */
    private val lastMoment = mutableMapOf<String, LocalDateTime>()
    private val offlineSince = mutableMapOf<String, Long>()
    private var internetDownSince: Long? = null
    private var jobs = listOf<Job>()
    /** Whether each "becomes" trigger held the last time it could be told. A trigger that was edited starts over. */
    private val held = mutableMapOf<String, Pair<Trigger, Boolean>>()

    fun start() {
        stop()
        jobs = listOf(
            scope.launch { tickLoop() },
            scope.launch {
                pc.state.map { it.power }.distinctUntilChanged().collect { power ->
                    if (power == PcPower.ON || power == PcPower.OFF) fireWhere { it is Trigger.PcPowerChanged && it.on == (power == PcPower.ON) }
                }
            },
            scope.launch {
                network.state.map { it.internet }.distinctUntilChanged().collect { h ->
                    if (h == Health.UP) { internetDownSince = null; scenes.flushQueue() }
                    if (h == Health.DOWN && internetDownSince == null) internetDownSince = clock.nowMs()
                }
            },
            scope.launch {
                network.state.map { s -> s.services.filterValues { it.health == Health.DOWN }.keys }.distinctUntilChanged().collect { down ->
                    for (id in down) fireWhere { it is Trigger.ServiceDown && it.serviceId == id }
                }
            },
            scope.launch {
                home.devices.map { d -> d.filterValues { it.personDetected }.keys }.distinctUntilChanged().collect { seen ->
                    for (id in seen) fireWhere { it is Trigger.PersonDetected && it.cameraDeviceId == id }
                }
            },
            scope.launch {
                merge(
                    config.config.map { it.automations }.distinctUntilChanged(),
                    pc.state.map { it.openApps }.distinctUntilChanged(),
                    home.link, home.followed, battery,
                    home.devices.map { d -> d.mapValues { (_, s) -> Triple(s.available, s.on, s.unsure) } }.distinctUntilChanged(),
                    network.state.map { it.internet }.distinctUntilChanged(),
                ).collect { checkChanges() }
            },
        )
    }

    fun stop() { jobs.forEach { it.cancel() }; jobs = emptyList() }

    private suspend fun tickLoop() {
        while (scope.isActive) {
            tick()
            delay(20_000)
        }
    }

    /** UNSURE: can't be told for a moment, so what was true stays. LOST: out of sight, so what was true no longer counts. */
    private enum class Held { YES, NO, UNSURE, LOST }

    private fun Boolean.held() = if (this) Held.YES else Held.NO

    private fun holds(t: Trigger): Held? = when (t) {
        is Trigger.InternetBack -> when (network.state.value.internet) { Health.UP -> Held.YES; Health.DOWN -> Held.NO; else -> Held.UNSURE }
        is Trigger.PcAppChanged -> pc.state.value.openApps?.let { open -> (open.any { it.id == t.appId || it.name.equals(t.name, ignoreCase = true) } == t.opened).held() } ?: Held.LOST
        is Trigger.DeviceSwitched -> {
            val s = home.devices.value[t.deviceId]
            if (home.link.value != Link.CONNECTED) Held.LOST else if (s == null || !s.available || s.unsure) Held.UNSURE else (s.on == t.on).held()
        }
        is Trigger.TabletBattery -> battery.value?.let { (if (t.below) it.percent <= t.percent else it.percent >= t.percent).held() } ?: Held.LOST
        is Trigger.TabletCharging -> battery.value?.let { (it.charging == t.charging).held() } ?: Held.LOST
        is Trigger.HaState -> {
            val now = home.followed.value[t.entityId]
            val limit = t.value.trim().replace(',', '.').toDoubleOrNull()
            val number = now?.toDoubleOrNull()
            when {
                now == null -> Held.LOST
                now == "unavailable" || now == "unknown" -> Held.UNSURE
                t.op == StateOp.IS -> now.equals(t.value.trim(), ignoreCase = true).held()
                t.op == StateOp.IS_NOT -> (!now.equals(t.value.trim(), ignoreCase = true)).held()
                number == null || limit == null -> Held.UNSURE
                t.op == StateOp.ABOVE -> (number > limit).held()
                else -> (number < limit).held()
            }
        }
        else -> null
    }

    /** Fires what has just become true. Public for tests. */
    @Synchronized
    fun checkChanges() {
        val all = config.config.value.automations.filter { it.enabled }
        held.keys.retainAll(all.map { it.id }.toSet())
        for (a in all) {
            val now = holds(a.trigger) ?: continue
            val before = held[a.id]?.takeIf { it.first == a.trigger }?.second
            when (now) {
                Held.LOST -> held.remove(a.id)
                Held.UNSURE -> if (before == null) held.remove(a.id)
                else -> {
                    held[a.id] = a.trigger to (now == Held.YES)
                    if (now == Held.YES && before == false) fire(a)
                }
            }
        }
    }

    /** One pass over time-based triggers. Public for tests. */
    @Synchronized
    fun tick() {
        val now = clock.nowMs()
        val local = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
        val minute = local.hour * 60 + local.minute
        val today = local.toLocalDate()
        val moment = today.atTime(local.hour, local.minute)
        val cfg = config.config.value
        val devices = home.devices.value

        for (a in cfg.automations.filter { it.enabled }) {
            when (val t = a.trigger) {
                is Trigger.Time -> if (minute == t.minuteOfDay && local.dayOfWeek.value in t.days && lastMoment[a.id] != moment) {
                    lastMoment[a.id] = moment; fire(a)
                }
                is Trigger.Sun -> if (minute == sunMinute(t.event, t.offsetMin, today) && lastMoment[a.id] != moment) {
                    lastMoment[a.id] = moment; fire(a)
                }
                is Trigger.DeviceOffline -> {
                    val available = devices[t.deviceId]?.available ?: true
                    if (available) offlineSince.remove(a.id)
                    else {
                        val since = offlineSince.getOrPut(a.id) { now }
                        if (now - since >= t.forMin * 60_000L) fire(a)
                    }
                }
                is Trigger.InternetDown -> internetDownSince?.let { if (now - it >= t.forMin * 60_000L) fire(a) }
                is Trigger.TabletIdle -> if (now - lastInteractionMs.value >= t.minutes * 60_000L) fire(a)
                else -> Unit
            }
        }

        for (s in cfg.scenes) {
            val sch = s.schedule?.takeIf { it.enabled && local.dayOfWeek.value in it.days } ?: continue
            val at = sch.sun?.let { sunMinute(it, sch.sunOffsetMin, today) } ?: sch.minuteOfDay.takeIf { sch.sun == null }
            val key = "scene:${s.id}"
            if (minute != at || lastMoment[key] == moment) continue
            lastMoment[key] = moment
            if (Conditions.all(s.conditions, context(now))) { alerts.log("${s.name}: chạy theo lịch", s.icon); scenes.runWhenFree(s) }
        }
    }

    private fun sunMinute(event: SunEvent, offsetMin: Int, day: LocalDate): Int? {
        val c = config.config.value.connections
        val sun = SunCalc.times(day, c.latitude, c.longitude, zone) ?: return null
        val at = (if (event == SunEvent.SUNRISE) sun.first else sun.second).plusMinutes(offsetMin.toLong())
        return at.hour * 60 + at.minute
    }

    private fun context(now: Long) = ConditionContext(
        pc = pc.state.value,
        net = network.state.value,
        deviceOn = { id -> home.devices.value[id]?.on },
        now = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone).toLocalTime(),
        measure = { id, m -> home.devices.value[id]?.takeIf { it.available }?.measure(m) },
    )

    private fun fireWhere(match: (Trigger) -> Boolean) {
        config.config.value.automations.filter { it.enabled && match(it.trigger) }.forEach { fire(it) }
    }

    @Synchronized
    private fun fire(a: Automation) {
        val now = clock.nowMs()
        val last = lastFired[a.id]
        if (last != null && now - last < a.cooldownMin * 60_000L) return
        if (!Conditions.all(a.conditions, context(now))) return
        lastFired[a.id] = now
        alerts.log("Automation: ${a.name}", "workflow")
        when (val act = a.action) {
            is AutomationAction.RunScene -> config.config.value.scene(act.sceneId)?.let { scenes.runWhenFree(it) }
                ?: alerts.raise("${a.name}: scene not found", AlertLevel.WARN)
            is AutomationAction.RunSteps -> scenes.runStepsWhenFree(a.name, act.steps)
            is AutomationAction.Alert -> alerts.raise(act.title, act.level, source = a.name)
        }
    }
}

/** Sunrise and sunset from latitude and longitude (NOAA approximation, accurate to a minute or two). */
object SunCalc {
    fun times(date: LocalDate, lat: Double, lon: Double, zone: ZoneId): Pair<LocalDateTime, LocalDateTime>? {
        val rise = calc(date, lat, lon, true) ?: return null
        val set = calc(date, lat, lon, false) ?: return null
        fun toLocal(utcHours: Double): LocalDateTime {
            val base = date.atStartOfDay(ZoneId.of("UTC")).plusSeconds((utcHours * 3600).toLong())
            // East of Greenwich the UTC sum can land on the next day, so keep the time and the day that was asked for.
            return date.atTime(base.withZoneSameInstant(zone).toLocalTime())
        }
        return toLocal(rise) to toLocal(set)
    }

    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)

    private fun calc(date: LocalDate, lat: Double, lon: Double, rising: Boolean): Double? {
        val n = date.dayOfYear
        val lngHour = lon / 15.0
        val t = n + ((if (rising) 6.0 else 18.0) - lngHour) / 24.0
        val m = 0.9856 * t - 3.289
        var l = m + 1.916 * sin(rad(m)) + 0.020 * sin(rad(2 * m)) + 282.634
        l = (l % 360 + 360) % 360
        var ra = deg(kotlin.math.atan(0.91764 * tan(rad(l))))
        ra = (ra % 360 + 360) % 360
        val lQuadrant = floor(l / 90) * 90
        val raQuadrant = floor(ra / 90) * 90
        ra = (ra + (lQuadrant - raQuadrant)) / 15.0
        val sinDec = 0.39782 * sin(rad(l))
        val cosDec = cos(asin(sinDec))
        val cosH = (cos(rad(90.833)) - sinDec * sin(rad(lat))) / (cosDec * cos(rad(lat)))
        if (cosH > 1 || cosH < -1) return null
        val h = (if (rising) 360 - deg(acos(cosH)) else deg(acos(cosH))) / 15.0
        val localT = h + ra - 0.06571 * t - 6.622
        return ((localT - lngHour) % 24 + 24) % 24
    }
}
