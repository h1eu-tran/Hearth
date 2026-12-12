package dev.hearth.domain

import dev.hearth.model.HearthConfig
import dev.hearth.model.Room
import java.text.Normalizer

/** Create, rename, reorder and delete rooms, and move devices between them. Pure, so it is tested without Android. */
object RoomOps {
    /** Icons offered when a room is created or edited. All exist in the Lucide set the app ships. */
    val icons = listOf("sofa", "bed", "monitor", "utensils", "briefcase", "gamepad-2", "house", "trees", "car-front", "door-open", "lightbulb", "leaf")

    fun slug(name: String): String {
        val plain = Normalizer.normalize(name.lowercase().replace('đ', 'd'), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return plain.replace(Regex("[^a-z0-9]+"), "_").trim('_')
    }

    /** Adds a room at the end and returns the new config and the room's id. A blank name changes nothing. */
    fun add(cfg: HearthConfig, name: String, icon: String = "sofa"): Pair<HearthConfig, String?> {
        val n = name.trim()
        if (n.isEmpty()) return cfg to null
        val base = slug(n).ifEmpty { "room" }
        var id = base
        var i = 2
        while (cfg.rooms.any { it.id == id }) id = "${base}_${i++}"
        return cfg.copy(rooms = cfg.rooms + Room(id, n, icon)) to id
    }

    /** Renames a room and sets its icon. The id stays, so devices and scenes keep pointing at it. */
    fun edit(cfg: HearthConfig, id: String, name: String, icon: String): HearthConfig {
        val n = name.trim()
        if (n.isEmpty()) return cfg
        return cfg.copy(rooms = cfg.rooms.map { if (it.id == id) it.copy(name = n, icon = icon) else it })
    }

    /** Moves a room [delta] places in the list (negative is earlier). Stops at either end. */
    fun move(cfg: HearthConfig, id: String, delta: Int): HearthConfig {
        val from = cfg.rooms.indexOfFirst { it.id == id }
        if (from < 0) return cfg
        val to = (from + delta).coerceIn(0, cfg.rooms.lastIndex)
        if (to == from) return cfg
        val list = cfg.rooms.toMutableList()
        list.add(to, list.removeAt(from))
        return cfg.copy(rooms = list)
    }

    /** Where a deleted room's devices go: the room before it, else the one after, else nowhere. */
    fun heirOf(cfg: HearthConfig, id: String): Room? {
        val i = cfg.rooms.indexOfFirst { it.id == id }
        if (i < 0) return null
        return cfg.rooms.getOrNull(i - 1) ?: cfg.rooms.getOrNull(i + 1)
    }

    /** Deletes a room. Its devices move to [heirOf], or are removed from the tablet when it was the last room. */
    fun delete(cfg: HearthConfig, id: String): HearthConfig {
        if (cfg.room(id) == null) return cfg
        val heir = heirOf(cfg, id)
        val devices = if (heir != null) cfg.devices.map { if (it.roomId == id) it.copy(roomId = heir.id) else it }
        else cfg.devices.filter { it.roomId != id }
        return cfg.copy(rooms = cfg.rooms.filter { it.id != id }, devices = devices)
    }

    fun moveDevice(cfg: HearthConfig, deviceId: String, roomId: String): HearthConfig {
        if (cfg.room(roomId) == null) return cfg
        return cfg.copy(devices = cfg.devices.map { if (it.id == deviceId) it.copy(roomId = roomId) else it })
    }
}
