package dev.hearth.integrations.ha

import dev.hearth.model.Automation
import dev.hearth.model.AutomationAction
import dev.hearth.model.Condition
import dev.hearth.model.deviceRef
import dev.hearth.model.Device
import dev.hearth.model.DeviceChannel
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.Step
import dev.hearth.model.deep
import dev.hearth.model.mapDeep
import dev.hearth.model.Trigger

/**
 * One thing on the wall is one tile. Home Assistant hands over a fan's lamp and each lamp of a wall switch separately;
 * tiles added that way are put together once the registry says what belongs to what. Scenes that used a part keep working.
 * Only tiles in the same room are joined. Pure, and running it again changes nothing.
 */
object HaTidy {
    private val owners = setOf(DeviceType.FAN, DeviceType.PURIFIER, DeviceType.CLIMATE)

    private val Device.entity get() = (source as? DeviceSource.Ha)?.entityId

    fun tidy(cfg: HearthConfig, reg: HaRegistry, states: Map<String, HaState>): HearthConfig =
        if (reg.entities.isEmpty()) cfg else names(channels(remotes(parts(cfg, reg, states), states), reg, states), reg, states)

    /** A fan's lamp or a purifier's ion switch goes into the fan's or purifier's own tile. */
    private fun parts(cfg: HearthConfig, reg: HaRegistry, states: Map<String, HaState>): HearthConfig {
        val into = mutableMapOf<String, Pair<String, DeviceChannel>>()
        val gone = mutableSetOf<String>()
        val starred = mutableSetOf<String>()
        for (o in cfg.devices.filter { it.type in owners }) {
            val near = reg.siblings(o.entity ?: continue).filter { !it.hidden }.map { it.entityId }.toSet()
            for (d in cfg.devices) {
                val e = d.entity ?: continue
                val s = states[e] ?: continue
                if (d.id in gone || d.type in owners || d.roomId != o.roomId || e !in near || !shownBy(s, reg)) continue
                val power = e.substringBefore('.') in setOf("switch", "light")
                if (if (power) cfg.needs(d.id) else cfg.uses(d.id)) continue
                gone += d.id
                if (d.favourite) starred += o.id
                if (power) into[d.id] = o.id to DeviceChannel(HaDetails.shortName(s, reg), e)
            }
        }
        if (gone.isEmpty()) return cfg
        return cfg.point(into).let { c -> c.copy(devices = c.devices.filter { it.id !in gone }.map { if (it.id in starred) it.copy(favourite = true) else it }) }
    }

    /** Whether the owner's tile can do all this one does. A lamp that dims keeps its own tile, because there it would only switch. */
    private fun shownBy(s: HaState, reg: HaRegistry): Boolean = when (s.entity_id.substringBefore('.')) {
        "light" -> s.list("supported_color_modes").let { m -> m.isNotEmpty() && m.all { it == "onoff" } } && HaDetails.controls(listOf(s), reg).isNotEmpty()
        "switch" -> HaDetails.controls(listOf(s), reg).isNotEmpty()
        "sensor" -> HaDetails.readings(listOf(s), reg).isNotEmpty()
        else -> false
    }

    /** An AC that has its own entity takes over the infrared remote in the same room, for the timers only the remote has. */
    private fun remotes(cfg: HearthConfig, states: Map<String, HaState>): HearthConfig {
        var out = cfg
        for ((_, list) in cfg.devices.groupBy { it.roomId }) {
            // With two ACs in a room nobody can say which one the remote is for.
            val ac = list.singleOrNull { it.type == DeviceType.CLIMATE } ?: continue
            val remote = list.singleOrNull { HaImport.isAcRemote(it, states) } ?: continue
            if (ac.buttons.isNotEmpty() || cfg.watches(remote.id) || states[ac.entity] == null) continue
            // A heater or a thermostat isn't what an AC remote is for.
            if ("cool" !in states[ac.entity]!!.list("hvac_modes")) continue
            val features = states[ac.entity]?.int("supported_features") ?: 0
            fun List<Step>.moved() = mapDeep { s ->
                if (s !is Step.DeviceSet || s.deviceId != remote.id) return@mapDeep s
                val label = (s.command as? DeviceCommand.Press)?.buttonLabel
                // The AC's own on and off, so the tile shows it. One that can't do that keeps the remote's button.
                s.copy(deviceId = ac.id, command = when {
                    label == Device.ON && features and TURN_ON != 0 -> DeviceCommand.Power(true)
                    label == Device.OFF && features and TURN_OFF != 0 -> DeviceCommand.Power(false)
                    else -> s.command
                })
            }
            out = out.eachSteps { it.moved() }.let { c ->
                c.copy(devices = c.devices.filter { it.id != remote.id }.map { if (it.id == ac.id) it.copy(buttons = remote.buttons, favourite = it.favourite || remote.favourite) else it })
            }
        }
        return out
    }

    private const val TURN_OFF = 128
    private const val TURN_ON = 256

    /** The lamps of one wall switch become one tile, with a switch for each. */
    private fun channels(cfg: HearthConfig, reg: HaRegistry, states: Map<String, HaState>): HearthConfig {
        fun switchOf(e: String): HaRegDevice? = reg.device(e)?.let { d -> d.parentId?.let { reg.devices[it] } ?: d }
        fun joins(d: Device): Boolean {
            val e = d.entity ?: return false
            if (!e.startsWith("switch.") || reg.entities[e]?.category != null || d.type in owners) return false
            if (switchOf(e) == null) return false
            // A heater on the same wall switch must never come on with the lamps.
            return d.channels.isNotEmpty() || (!cfg.needs(d.id) && (d.type == DeviceType.LIGHT || HaImport.isLamp(d.name)))
        }
        var out = cfg
        for ((key, near) in cfg.devices.filter(::joins).groupBy { it.roomId to switchOf(it.entity!!)!! }) {
            val old = near.firstOrNull { it.channels.isNotEmpty() }
            // Two tiles that each hold several lamps stay two: scenes may switch either one as a whole.
            val list = near.filter { it.channels.isEmpty() || it == old }
            if (list.size < 2) continue
            val keep = old ?: list.first()
            val fresh = list.filter { it.channels.isEmpty() }.map { d -> d to DeviceChannel(ownName(d, reg, states), d.entity!!) }
            val all = (list.flatMap { it.channels } + fresh.map { it.second }).distinctBy { it.entityId }.sortedBy { it.entityId }
            val one = keep.copy(
                name = old?.name ?: HaImport.tidyName(key.second.name), type = old?.type ?: DeviceType.LIGHT,
                source = DeviceSource.Ha(all.first().entityId), channels = all, favourite = list.any { it.favourite },
            )
            val drop = list.map { it.id }.toSet() - keep.id
            out = out.point(fresh.associate { (d, c) -> d.id to (keep.id to c) })
            out = out.copy(devices = out.devices.filter { it.id !in drop }.map { if (it.id == keep.id) one else it })
        }
        return out
    }

    /** Names nobody chose, such as "Purifier 4 Pro  Air Purifier", become the name of the device. */
    private fun names(cfg: HearthConfig, reg: HaRegistry, states: Map<String, HaState>): HearthConfig {
        val devices = cfg.devices.map { d -> if (d.type in owners) d.copy(name = ownName(d, reg, states)) else d }
        return if (devices == cfg.devices) cfg else cfg.copy(devices = devices)
    }

    /** The name its owner typed, or the device's own when the tile still has the one Home Assistant made up. */
    private fun ownName(d: Device, reg: HaRegistry, states: Map<String, HaState>): String {
        val e = d.entity ?: return d.name
        val now = HaImport.tidyName(d.name)
        if (now != states[e]?.string("friendly_name")?.let(HaImport::tidyName)) return now
        val device = reg.device(e)?.name?.let(HaImport::tidyName)
        if (reg.entities[e]?.renamed == true && device != null && !now.startsWith(device)) return now
        // Where one device holds all the lamps, its name would be the same for each of them.
        val shared = d.type !in owners && reg.siblings(e).any { it.entityId.startsWith("switch.") && it.category == null }
        return if (shared) now else device ?: now
    }

    // ---------- Scenes and automations that point at a part ----------

    private val Automation.steps get() = (action as? AutomationAction.RunSteps)?.steps.orEmpty()
    private val HearthConfig.allSteps get() = (scenes.flatMap { it.steps } + automations.flatMap { it.steps }).deep()

    private fun HearthConfig.watches(id: String) =
        (scenes.flatMap { it.conditions } + automations.flatMap { it.conditions } + allSteps.filterIsInstance<Step.If>().flatMap { it.conditions }).any { it.deviceRef == id } ||
            automations.map { it.trigger }.any { (it is Trigger.DeviceOffline && it.deviceId == id) || (it is Trigger.DeviceSwitched && it.deviceId == id) || (it is Trigger.PersonDetected && it.cameraDeviceId == id) } ||
            home.shown.any { it.arg == id }

    private fun HearthConfig.sets(id: String) = allSteps.filterIsInstance<Step.DeviceSet>().filter { it.deviceId == id }

    private fun HearthConfig.uses(id: String) = watches(id) || sets(id).isNotEmpty()

    /** True when something uses the tile in a way only a tile of its own can answer. Plain on and off can move. */
    private fun HearthConfig.needs(id: String) = watches(id) || sets(id).any { it.command !is DeviceCommand.Power }

    /** Turns "switch this tile" into "switch this part of that tile". */
    private fun HearthConfig.point(to: Map<String, Pair<String, DeviceChannel>>): HearthConfig {
        fun List<Step>.moved() = mapDeep { s ->
            val set = s as? Step.DeviceSet
            val on = (set?.command as? DeviceCommand.Power)?.on
            val t = to[set?.deviceId]
            if (set == null || on == null || t == null) s else set.copy(deviceId = t.first, command = DeviceCommand.Control(t.second.entityId, if (on) "on" else "off", t.second.label))
        }
        return eachSteps { it.moved() }
    }

    private fun HearthConfig.eachSteps(change: (List<Step>) -> List<Step>) = copy(
        scenes = scenes.map { it.copy(steps = change(it.steps)) },
        automations = automations.map { a -> (a.action as? AutomationAction.RunSteps)?.let { a.copy(action = it.copy(steps = change(it.steps))) } ?: a },
    )
}
