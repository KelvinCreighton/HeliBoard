// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.designer

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.GestureDataGatheringSettings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.clearCustomToolbarKeyCodes
import helium314.keyboard.latin.utils.defaultClipboardToolbarPref
import helium314.keyboard.latin.utils.defaultCode
import helium314.keyboard.latin.utils.defaultLongClickCode
import helium314.keyboard.latin.utils.defaultToolbarPref
import helium314.keyboard.latin.utils.getEnabledClipboardToolbarKeys
import helium314.keyboard.latin.utils.getEnabledToolbarKeys
import helium314.keyboard.latin.utils.getPinnedToolbarKeys
import helium314.keyboard.latin.utils.getStringResourceOrName
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.readCustomKeyCodes
import helium314.keyboard.latin.utils.writeCustomKeyCodes

/** [isPinned]: visible next to the suggestions too. [held] is the code for a long press, null for the usual one of this button. */
data class ToolbarButton(val key: ToolbarKey, val isPinned: Boolean = false, val held: Int? = null) {
    val heldCode get() = held ?: key.defaultLongClickCode
}

/** The toolbar above the keyboard, and the one of the clipboard view */
data class Toolbars(val main: List<ToolbarButton>, val clipboard: List<ToolbarButton>) {
    fun get(isClipboard: Boolean) = if (isClipboard) clipboard else main

    /**
     * Replaces one toolbar. What holding a button does is stored once for both, so the other one follows,
     * and a button that is new here does what it does in the other.
     */
    fun with(isClipboard: Boolean, buttons: List<ToolbarButton>): Toolbars {
        val old = get(isClipboard).mapTo(HashSet()) { it.key }
        val other = get(!isClipboard)
        val new = buttons.map { button ->
            if (button.key in old || button.held != null) button
            else button.copy(held = other.firstOrNull { it.key == button.key }?.held)
        }
        val newOther = other.map { button -> new.firstOrNull { it.key == button.key }?.let { button.copy(held = it.held) } ?: button }
        return if (isClipboard) Toolbars(newOther, new) else Toolbars(new, newOther)
    }

    /** One toolbar as it is for new users. Holding its buttons does the usual again, in the other toolbar too. */
    fun reset(prefs: SharedPreferences, isClipboard: Boolean): Toolbars {
        val new = ToolbarDesign.default(prefs, isClipboard)
        val keys = new.mapTo(HashSet()) { it.key }
        val other = get(!isClipboard).map { if (it.key in keys) it.copy(held = null) else it }
        return if (isClipboard) Toolbars(other, new) else Toolbars(new, other)
    }
}

/** The buttons of each toolbar as one list, while they are stored in several settings */
object ToolbarDesign {
    fun load(prefs: SharedPreferences): Toolbars {
        val pinned = getPinnedToolbarKeys(prefs)
        val codes = readCustomKeyCodes(prefs)
        fun List<ToolbarKey>.buttons(isClipboard: Boolean) = distinct().filter { it in available(prefs, isClipboard) }
            .map { ToolbarButton(it, !isClipboard && it in pinned, codes[it]?.second) }
        // a button can be pinned without being in the toolbar
        return Toolbars((getEnabledToolbarKeys(prefs) + pinned).buttons(false), getEnabledClipboardToolbarKeys(prefs).buttons(true))
    }

    fun default(prefs: SharedPreferences, isClipboard: Boolean): List<ToolbarButton> =
        (if (isClipboard) defaultClipboardToolbarPref else defaultToolbarPref).split(Separators.ENTRY)
            .filter { it.endsWith(Separators.KV + true) }.map { ToolbarButton(ToolbarKey.valueOf(it.substringBefore(Separators.KV))) }
            .filter { it.key in available(prefs, isClipboard) }

    fun save(prefs: SharedPreferences, toolbars: Toolbars) {
        // what a tap does can't be changed here, and buttons that were removed keep their codes
        val codes = readCustomKeyCodes(prefs)
        (toolbars.main + toolbars.clipboard).forEach { button ->
            val tap = codes[button.key]?.first
            if (tap == null && button.held == null) codes.remove(button.key) else codes[button.key] = tap to button.held
        }
        writeCustomKeyCodes(prefs, codes)
        clearCustomToolbarKeyCodes()
        prefs.edit {
            putString(Settings.PREF_TOOLBAR_KEYS, toPref(toolbars.main.map { it.key }, false))
            putString(Settings.PREF_PINNED_TOOLBAR_KEYS, toPref(toolbars.main.filter { it.isPinned }.map { it.key }, false))
            putString(Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, toPref(toolbars.clipboard.map { it.key }, true))
        }
    }

    // ------------------------------------ earlier versions, see DesignHistory ------------------------------------

    private fun historyKey(isClipboard: Boolean) = if (isClipboard) "clipboard toolbar" else "toolbar"
    // not in Settings, as it's no setting
    private fun lastChangeKey(isClipboard: Boolean) = if (isClipboard) "clipboard_toolbar_last_change" else "toolbar_last_change"

    fun versions(context: Context, isClipboard: Boolean) = DesignHistory.read(context, historyKey(isClipboard))

    fun keepVersion(context: Context, isClipboard: Boolean, buttons: List<ToolbarButton>) =
        DesignHistory.add(context, historyKey(isClipboard), toText(buttons))

    /** to be called when [new] is saved: keeps [old] if the last change is a while ago */
    fun onChanged(context: Context, old: Toolbars, new: Toolbars) = listOf(false, true).forEach { isClipboard ->
        if (old.get(isClipboard) == new.get(isClipboard)) return@forEach
        val prefs = context.prefs()
        if (DesignHistory.isAfterBreak(prefs.getLong(lastChangeKey(isClipboard), 0))) keepVersion(context, isClipboard, old.get(isClipboard))
        prefs.edit { putLong(lastChangeKey(isClipboard), System.currentTimeMillis()) }
    }

    fun toText(buttons: List<ToolbarButton>) = buttons.joinToString(";") { "${it.key.name},${it.isPinned},${it.held ?: ""}" }

    /** without buttons that don't exist any more */
    fun readVersion(prefs: SharedPreferences, version: DesignVersion, isClipboard: Boolean): List<ToolbarButton> {
        val available = available(prefs, isClipboard)
        return version.text.split(";").mapNotNull { text ->
            val parts = text.split(",")
            val key = available.firstOrNull { it.name == parts[0] } ?: return@mapNotNull null
            ToolbarButton(key, parts.getOrNull(1) == "true", parts.getOrNull(2)?.toIntOrNull())
        }.distinctBy { it.key }
    }

    private fun toPref(shown: List<ToolbarKey>, isClipboard: Boolean) =
        (shown.map { it to true } + (ToolbarKey.entries - shown.toSet()).filter { isClipboard || it != ToolbarKey.CLOSE_HISTORY }.map { it to false })
            .joinToString(Separators.ENTRY) { (key, isShown) -> key.name + Separators.KV + isShown }

    /** all buttons that can be in the toolbar */
    fun available(prefs: SharedPreferences, isClipboard: Boolean): List<ToolbarKey> = ToolbarKey.entries.filter {
        (isClipboard || it != ToolbarKey.CLOSE_HISTORY)
            && (it != ToolbarKey.BACKGROUND_GATHERING || GestureDataGatheringSettings.hasBackgroundGatheringPref(prefs))
    }

    /** moves a button to the gap before the button that is at [gap] now */
    fun move(buttons: List<ToolbarButton>, from: Int, gap: Int): Pair<List<ToolbarButton>, Int> {
        val to = (if (gap > from) gap - 1 else gap).coerceIn(buttons.indices)
        return buttons.toMutableList().apply { add(to, removeAt(from)) } to to
    }

    fun name(context: Context, key: ToolbarKey): String =
        KeyCatalog.find(KeyAction(key.name.lowercase()))?.name?.let { context.getString(it) }
            ?: key.name.lowercase().getStringResourceOrName("", context)

    fun heldName(context: Context, button: ToolbarButton): String = when (val code = button.heldCode) {
        KeyCode.UNSPECIFIED -> context.getString(R.string.designer_toolbar_held_nothing)
        KeyCode.SYSTEM_INPUT_METHOD_PICKER -> context.getString(R.string.designer_key_keyboard_picker)
        KeyCode.KEY_REPEAT -> context.getString(R.string.designer_toolbar_held_repeat)
        else -> ToolbarKey.entries.firstOrNull { it != ToolbarKey.CLOSE_HISTORY && it.defaultCode == code }?.let { name(context, it) }
            ?: context.getString(R.string.designer_toolbar_held_other)
    }
}
