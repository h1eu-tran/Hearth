package dev.hearth.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private fun Language.pick(vi: String, en: String) = if (this == Language.EN) en else vi

/** One button that presses [combo] on the PC, such as "Ctrl+Shift+Z". Two presses in a row are split by a space: "U U". */
@Serializable
data class DeckKey(val vi: String, val en: String, val combo: String, val icon: String = "") {
    fun label(lang: Language) = lang.pick(vi, en)
}

@Serializable
data class DeckGroup(val vi: String, val en: String, val keys: List<DeckKey> = emptyList()) {
    fun label(lang: Language) = lang.pick(vi, en)
}

/** A strip to drag along: every notch presses [up] or [down] once. Dragged quickly it presses the fast ones, where the app has them. */
@Serializable
data class DeckKnob(
    val vi: String,
    val en: String,
    val icon: String,
    val up: String,
    val down: String,
    val fastUp: String? = null,
    val fastDown: String? = null,
    val press: String? = null,
    val pressVi: String? = null,
    val pressEn: String? = null,
) {
    fun label(lang: Language) = lang.pick(vi, en)
    fun pressLabel(lang: Language) = lang.pick(pressVi.orEmpty(), pressEn.orEmpty())
}

@Serializable
enum class PadKind { TIMELINE, CANVAS }

/** A place in the PC's window in front, from 0,0 at its top left to 1,1. */
@Serializable
data class PadSpot(val x: Float, val y: Float)

/**
 * A large area for what is tiring with a mouse. On a TIMELINE one finger moves the playhead by [right] and [left], and there
 * is a ruler to pull it to a place. On a CANVAS one finger pulls the picture along: the PC's mouse goes to [x],[y], holds
 * [hold] and [button], and moves. Two fingers press [zoomIn] and [zoomOut] on both.
 */
@Serializable
data class DeckPad(
    val kind: PadKind,
    val vi: String,
    val en: String,
    val icon: String,
    val zoomIn: String,
    val zoomOut: String,
    val fit: String? = null,
    val right: String = "Right",
    val left: String = "Left",
    val fastRight: String? = null,
    val fastLeft: String? = null,
    val hold: String? = null,
    val button: String = "left",
    val x: Float = 0.5f,
    val y: Float = 0.5f,
) {
    fun label(lang: Language) = lang.pick(vi, en)
}

/** The shortcuts of one app. [processes] are the file names it runs as on the PC; none means it is the set for every other app. */
@Serializable
data class KeyDeck(
    val id: String,
    val name: String,
    val icon: String = "app-window",
    val tint: Tint = Tint.MINT,
    val processes: List<String> = emptyList(),
    val pads: List<DeckPad> = emptyList(),
    val knobs: List<DeckKnob> = emptyList(),
    val groups: List<DeckGroup> = emptyList(),
) {
    fun runsAs(process: String?) = process != null && processes.any { it.equals(process, ignoreCase = true) }

    fun withKey(group: Int, index: Int?, key: DeckKey) = editGroup(group) { keys -> if (index == null) keys + key else keys.mapIndexed { i, k -> if (i == index) key else k } }
    fun withoutKey(group: Int, index: Int) = editGroup(group) { keys -> keys.filterIndexed { i, _ -> i != index } }
    fun withKnob(index: Int, knob: DeckKnob) = copy(knobs = knobs.mapIndexed { i, k -> if (i == index) knob else k })
    private fun editGroup(group: Int, edit: (List<DeckKey>) -> List<DeckKey>) = copy(groups = groups.mapIndexed { i, g -> if (i == group) g.copy(keys = edit(g.keys)) else g })
}

object KeyDecks {
    const val GENERIC = "generic"

    /** The sets that come with the app, from key-decks.json. The agent's tests check that it can send every key in there. */
    val builtIn: List<KeyDeck> by lazy {
        val text = KeyDecks::class.java.getResourceAsStream("/key-decks.json")!!.use { it.readBytes().decodeToString() }
        Json { ignoreUnknownKeys = true }.decodeFromString(ListSerializer(KeyDeck.serializer()), text)
    }

    /** Every set, where one changed on the tablet takes the place of the one it came from. */
    fun all(changed: List<KeyDeck>): List<KeyDeck> {
        val own = changed.filter { c -> builtIn.none { it.id == c.id } }
        val (generic, apps) = builtIn.map { b -> changed.firstOrNull { it.id == b.id } ?: b }.partition { it.id == GENERIC }
        return own + apps + generic
    }

    fun forProcess(decks: List<KeyDeck>, process: String?) = decks.firstOrNull { it.runsAs(process) } ?: decks.last()

    fun isBuiltIn(id: String) = builtIn.any { it.id == id }

    /** A set for an app that has none. It starts with the everyday keys, and an empty group for the app's own. */
    fun newFor(process: String, name: String, generic: KeyDeck) = KeyDeck(
        "own_" + process.lowercase(), name, processes = listOf(process), knobs = generic.knobs,
        groups = listOf(DeckGroup("Của $name", "$name's own")) + generic.groups,
    )

    private val names = setOf(
        "ctrl", "control", "shift", "alt", "win", "esc", "escape", "enter", "tab", "space", "backspace", "delete", "del", "insert",
        "up", "down", "left", "right", "home", "end", "pageup", "pagedown", "printscreen", "volumeup", "volumedown", "mute", "medianext", "mediaprev", "mediaplay",
        "plus", ";", "=", ",", "-", ".", "/", "`", "[", "\\", "]", "'",
        "num0", "num1", "num2", "num3", "num4", "num5", "num6", "num7", "num8", "num9", "nummultiply", "numadd", "numsubtract", "numdecimal", "numdivide",
    )
    private val wheels = setOf("wheelup", "wheeldown", "wheelleft", "wheelright")

    /** Whether the agent can send this. The same rules as its KeyCombo. */
    fun canSend(combo: String): Boolean {
        val presses = combo.trim().replace(Regex("""\s*\+\s*(?=\S)"""), "+").split(' ').filter { it.isNotEmpty() }
        return presses.size in 1..8 && presses.all { p ->
            val parts = (if (p == "+") "plus" else if (p.endsWith("++")) p.dropLast(1) + "plus" else p).lowercase().split('+')
            parts.withIndex().all { (i, k) ->
                k in names || (k in wheels && i == parts.lastIndex) || Regex("[a-z0-9]|f([1-9]|1[0-9]|2[0-4])").matches(k)
            }
        }
    }
}
