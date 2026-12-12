package dev.hearth.domain

import dev.hearth.model.AlertLevel
import dev.hearth.model.Automation
import dev.hearth.model.AutomationAction
import dev.hearth.model.Health
import dev.hearth.model.PcPower
import dev.hearth.model.SunEvent
import dev.hearth.model.Trigger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
) {
    private val lastFired = mutableMapOf<String, Long>()
    private val firedToday = mutableMapOf<String, LocalDate>()
    private val offlineSince = mutableMapOf<String, Long>()
    private var internetDownSince: Long? = null
    private var jobs = listOf<Job>()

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
        )
    }

    fun stop() { jobs.forEach { it.cancel() }; jobs = emptyList() }

    private suspend fun tickLoop() {
        while (scope.isActive) {
            tick()
            delay(20_000)
        }
    }

    /** One pass over time-based triggers. Public for tests. */
    fun tick() {
        val now = clock.nowMs()
        val local = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
        val minute = local.hour * 60 + local.minute
        val today = local.toLocalDate()
        val cfg = config.config.value
        val devices = home.devices.value

        for (a in cfg.automations.filter { it.enabled }) {
            when (val t = a.trigger) {
                is Trigger.Time -> if (minute == t.minuteOfDay && local.dayOfWeek.value in t.days && firedToday[a.id] != today) {
                    firedToday[a.id] = today; fire(a)
                }
                is Trigger.Sun -> {
                    val sun = SunCalc.times(today, cfg.connections.latitude, cfg.connections.longitude, zone) ?: continue
                    val at = (if (t.event == SunEvent.SUNRISE) sun.first else sun.second).plusMinutes(t.offsetMin.toLong())
                    if (at.hour * 60 + at.minute == minute && firedToday[a.id] != today) { firedToday[a.id] = today; fire(a) }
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
    }

    private fun fireWhere(match: (Trigger) -> Boolean) {
        config.config.value.automations.filter { it.enabled && match(it.trigger) }.forEach { fire(it) }
    }

    private fun fire(a: Automation) {
        val now = clock.nowMs()
        val last = lastFired[a.id]
        if (last != null && now - last < a.cooldownMin * 60_000L) return
        val ctx = ConditionContext(
            pc = pc.state.value,
            net = network.state.value,
            deviceOn = { id -> home.devices.value[id]?.on },
            now = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone).toLocalTime(),
        )
        if (!Conditions.all(a.conditions, ctx)) return
        lastFired[a.id] = now
        alerts.log("Automation: ${a.name}", "workflow")
        when (val act = a.action) {
            is AutomationAction.RunScene -> config.config.value.scene(act.sceneId)?.let { scenes.run(it) }
                ?: alerts.raise("${a.name}: scene not found", AlertLevel.WARN)
            is AutomationAction.RunSteps -> scenes.runSteps(a.name, act.steps)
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
            return base.withZoneSameInstant(zone).toLocalDateTime()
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
