// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.designer

import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** [name] is null for the sections that are not made by the user */
@Serializable
data class Section(val id: Int, val name: String? = null)

/**
 * The parts of the keyboard: the main one that is always there, symbols and more symbols which can be removed,
 * and any number of others made by the user. Those are shared by all languages, and opened with a key that has the
 * label [label]. A key that opens a section that is not there is not shown, see [isDead].
 */
object Sections {
    const val MAIN = 0
    const val SYMBOLS = 1
    const val MORE_SYMBOLS = 2
    const val MAX_NAME_LENGTH = 20
    private const val LABEL_PREFIX = "section_"

    val standard = listOf(Section(MAIN), Section(SYMBOLS), Section(MORE_SYMBOLS))

    /** [next] is the id for a new section. They are not used again, or old keys would open the wrong section. */
    @Serializable
    private data class Stored(val sections: List<Section>, val next: Int)

    @JvmStatic
    fun read(prefs: SharedPreferences): List<Section> = readStored(prefs).sections

    private fun readStored(prefs: SharedPreferences): Stored {
        val text = prefs.getString(Settings.PREF_SECTIONS, Defaults.PREF_SECTIONS)!!
        val stored = if (text.isEmpty()) null else runCatching { Json.decodeFromString<Stored>(text) }
            .onFailure { Log.w("Sections", "can't read the sections", it) }.getOrNull()
        if (stored == null) return Stored(standard, MORE_SYMBOLS + 1)
        val valid = stored.sections.filter { if (it.id > MORE_SYMBOLS) it.name != null else it.id > MAIN }
        val sections = (valid + Section(MAIN)).distinctBy { it.id }.sortedBy { it.id }
        return Stored(sections, maxOf(stored.next, sections.last().id + 1, MORE_SYMBOLS + 1))
    }

    private fun write(prefs: SharedPreferences, sections: List<Section>, next: Int) =
        prefs.edit { putString(Settings.PREF_SECTIONS, Json.encodeToString(Stored(sections, next))) }

    /** @return the id */
    fun add(prefs: SharedPreferences, name: String): Int {
        val old = readStored(prefs)
        write(prefs, old.sections + Section(old.next, name), old.next + 1)
        return old.next
    }

    /** brings back [SYMBOLS] or [MORE_SYMBOLS] */
    fun restore(prefs: SharedPreferences, id: Int) = readStored(prefs).let { write(prefs, it.sections + Section(id), it.next) }

    fun remove(prefs: SharedPreferences, id: Int) {
        require(id != MAIN) { "the main section can't be removed" }
        readStored(prefs).let { old -> write(prefs, old.sections.filter { it.id != id }, old.next) }
    }

    fun rename(prefs: SharedPreferences, id: Int, name: String) = readStored(prefs).let { old ->
        write(prefs, old.sections.map { if (it.id == id) it.copy(name = name) else it }, old.next)
    }

    /** those the keyboard uses now, main is the first */
    fun current(): List<Section> = Settings.getValues()?.mSections ?: standard

    /** the one that is opened by the ?123 key */
    fun first(sections: List<Section> = current()): Section? = sections.getOrNull(1)

    fun layoutName(id: Int) = LayoutUtilsCustom.getLayoutName("Section $id", LayoutType.SECTION)

    // ------------------------------------------- keys -------------------------------------------

    /** the label in layout files. Symbols and main have their own keys, [KeyLabel.SYMBOL] and [KeyLabel.ALPHA] */
    fun label(id: Int) = LABEL_PREFIX + id

    fun idOf(label: String): Int? =
        if (!label.startsWith(LABEL_PREFIX)) null
        else label.substring(LABEL_PREFIX.length).toIntOrNull()?.takeIf { it >= MORE_SYMBOLS && label(it) == label && codeOf(it) in KeyCode.SECTIONS }

    fun codeOf(id: Int) = KeyCode.SECTIONS.last + 1 - id

    @JvmStatic
    fun idOfCode(code: Int) = KeyCode.SECTIONS.last + 1 - code

    /** what is written on a key that opens the section, null if it's not made by the user */
    fun shownText(id: Int, sections: List<Section> = current()): String? {
        val name = sections.firstOrNull { it.id == id }?.name ?: return null
        return if (name.codePointCount(0, name.length) <= 10) name
            else name.substring(0, name.offsetByCodePoints(0, 9)).trimEnd() + "…"
    }

    /** [shownText] for [KeySpecParser][helium314.keyboard.keyboard.internal.KeySpecParser], which can't read a backslash right before the code */
    fun keyLabel(id: Int): String? = shownText(id)?.let { KeyAction.escape(if (it.endsWith('\\')) it + "\u200B" else it) }

    /** whether a key with this label in the section [on] would open nothing. [on] is null for other keyboards, like the numpad */
    fun isDead(label: String, on: Int?, sections: List<Section> = current()): Boolean {
        fun has(id: Int) = sections.any { it.id == id }
        idOf(label)?.let { return !has(it) }
        if (on == null) return false
        return when (label) {
            KeyLabel.SYMBOL -> !has(SYMBOLS)
            KeyLabel.SYMBOL_ALPHA -> on == MAIN && first(sections) == null
            // switches between the two
            KeyLabel.SHIFT -> on == SYMBOLS && !has(MORE_SYMBOLS) || on == MORE_SYMBOLS && !has(SYMBOLS) || on > MORE_SYMBOLS
            else -> false
        }
    }

    /** whether a key with this label in the section [on] opens the section [id] */
    fun opens(label: String, on: Int, id: Int, sections: List<Section> = current()): Boolean = when (label) {
        KeyLabel.SYMBOL -> id == SYMBOLS
        KeyLabel.SYMBOL_ALPHA -> on == MAIN && first(sections)?.id == id
        KeyLabel.SHIFT -> on == SYMBOLS && id == MORE_SYMBOLS || on == MORE_SYMBOLS && id == SYMBOLS
        else -> idOf(label) == id
    }

    fun withoutDeadKeys(rows: Rows, on: Int?, sections: List<Section> = current()): Rows = rows.map { row ->
        row.filterNot { key -> key.action != null && isDead(key.action.label, on, sections) }.map { key ->
            fun List<String>.alive() = if (none { isDead(it, on, sections) }) this else filterNot { isDead(it, on, sections) }
            val new = if (key.shifted != null && isDead(key.shifted.label, on, sections)) key.copy(shifted = null, shiftedWhen = null, shiftedPopups = null) else key
            new.copy(popups = new.popups.alive(), shiftedPopups = new.shiftedPopups?.alive())
        }
    }.filter { it.isNotEmpty() }
}
