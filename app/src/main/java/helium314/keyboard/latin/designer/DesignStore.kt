// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.designer

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import androidx.core.content.edit
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardId
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.KeyboardMode
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.keyboard_parser.KeyboardParser
import helium314.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.latin.RichInputMethodSubtype
import helium314.keyboard.latin.common.Constants.Subtype.ExtraValue
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Defaults.default
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.POPUP_KEYS_LAYOUT
import helium314.keyboard.latin.utils.POPUP_KEYS_NUMBER
import helium314.keyboard.latin.utils.POPUP_KEYS_SYMBOLS
import helium314.keyboard.latin.utils.ScriptUtils
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.SubtypeUtilsAdditional
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.latin.utils.prefs
import kotlin.math.abs

/** The pages of the keyboard that can be designed: one for each [Section], and [others] that are not opened like a section */
data class DesignPage private constructor(val section: Int, private val other: LayoutType?) {
    constructor(section: Int) : this(section, null)

    val type get() = other ?: when (section) {
        Sections.MAIN -> LayoutType.MAIN
        Sections.SYMBOLS -> LayoutType.SYMBOLS
        Sections.MORE_SYMBOLS -> LayoutType.MORE_SYMBOLS
        else -> LayoutType.SECTION
    }
    val element get() = when (other) {
        LayoutType.NUMBER -> KeyboardElement.NUMBER
        LayoutType.NUMPAD, LayoutType.NUMPAD_LANDSCAPE -> KeyboardElement.NUMPAD
        LayoutType.PHONE -> KeyboardElement.PHONE
        LayoutType.PHONE_SYMBOLS -> KeyboardElement.PHONE_SYMBOLS
        LayoutType.DPAD -> KeyboardElement.DPAD
        LayoutType.EMOJI_BOTTOM -> KeyboardElement.EMOJI_BOTTOM_ROW
        LayoutType.CLIPBOARD_BOTTOM -> KeyboardElement.CLIPBOARD_BOTTOM_ROW
        else -> sectionElement
    }
    private val sectionElement get() = when (section) {
        Sections.MAIN -> KeyboardElement.ALPHABET
        Sections.SYMBOLS -> KeyboardElement.SYMBOLS
        Sections.MORE_SYMBOLS -> KeyboardElement.SYMBOLS_SHIFTED
        else -> KeyboardElement.SECTION
    }
    /** made by the user, so there is no standard layout and all languages share it */
    val isOwn get() = section > Sections.MORE_SYMBOLS
    /** not a section, one of [others] */
    val isOther get() = other != null
    /** null if it's not a section */
    val sectionId get() = section.takeIf { other == null }
    val isNumbers get() = isOther && element.isNumberLayout
    /** the view above a bottom row has a fixed place, so there is only one row */
    val maxRows get() = if (element.isBottomRow) 1 else LayoutDesign.MAX_ROWS

    companion object {
        val LETTERS = DesignPage(Sections.MAIN)
        val SYMBOLS = DesignPage(Sections.SYMBOLS)
        val MORE_SYMBOLS = DesignPage(Sections.MORE_SYMBOLS)
        val standard = listOf(LETTERS, SYMBOLS, MORE_SYMBOLS)
        val others = listOf(LayoutType.NUMPAD, LayoutType.NUMPAD_LANDSCAPE, LayoutType.NUMBER, LayoutType.PHONE, LayoutType.PHONE_SYMBOLS,
            LayoutType.DPAD, LayoutType.EMOJI_BOTTOM, LayoutType.CLIPBOARD_BOTTOM).map { DesignPage(-1, it) }
        fun of(type: LayoutType) = others.first { it.type == type }
    }
}

/** Reads what the keyboard looks like now, and makes a changed one the layout that is used */
object DesignStore {
    fun layoutName(context: Context, subtype: InputMethodSubtype, page: DesignPage): String {
        if (page.isOwn) return Sections.layoutName(page.section)
        val rich = RichInputMethodSubtype.get(subtype)
        return if (page == DesignPage.LETTERS) rich.mainLayoutName
        else rich.layouts[page.type] ?: Settings.readDefaultLayoutName(page.type, context.prefs())
    }

    fun isDesigned(context: Context, subtype: InputMethodSubtype, page: DesignPage) =
        readDesign(context, layoutName(context, subtype, page), page) != null

    /** for the other pages also a layout that was chosen in another way */
    fun canReset(context: Context, subtype: InputMethodSubtype, page: DesignPage) = !page.isOwn && (isDesigned(context, subtype, page)
            || page.isOther && layoutName(context, subtype, page) != page.type.default)

    /** By language and not by layout: that one is not the same before and after a page is designed, and can be deleted. */
    private fun historyKey(subtype: InputMethodSubtype, page: DesignPage): String = when {
        page.isOwn -> Sections.layoutName(page.section)
        page != DesignPage.LETTERS && subtype.toSettingsSubtype().layoutName(page.type) == null -> page.type.name
        else -> page.type.name + " " + subtype.locale().toLanguageTag()
    }

    fun versions(context: Context, subtype: InputMethodSubtype, page: DesignPage) = DesignHistory.read(context, historyKey(subtype, page))

    /** null if it can't be read */
    fun readVersion(version: DesignVersion, page: DesignPage): Rows? = runCatching { LayoutDesign.read(version.text) }.getOrNull()
        ?.let { Sections.withoutDeadKeys(it, page.sectionId) }?.takeIf { it.isNotEmpty() }

    /** keeps [rows] as an earlier version of the page */
    fun keepVersion(context: Context, subtype: InputMethodSubtype, page: DesignPage, rows: Rows) =
        DesignHistory.add(context, historyKey(subtype, page), LayoutDesign.write(rows, page.type.default, LayoutDesign.NumberRowMode.OWN, page.type))

    private fun lastChange(context: Context, subtype: InputMethodSubtype, page: DesignPage): Long {
        val name = layoutName(context, subtype, page)
        return if (readDesign(context, name, page) == null) 0 else LayoutUtilsCustom.getLayoutFile(name, page.type, context).lastModified()
    }

    private fun readDesign(context: Context, name: String, page: DesignPage): String? {
        if (!LayoutUtilsCustom.isCustomLayout(name)) return null
        val file = LayoutUtilsCustom.getLayoutFile(name, page.type, context)
        return if (file.isFile) file.readText().takeIf { isWholeKeyboard(it) } else null
    }

    /** the design if there is one, otherwise all keys of the keyboard as it is now */
    fun load(context: Context, subtype: InputMethodSubtype, page: DesignPage): Rows =
        Sections.withoutDeadKeys(loadAll(context, subtype, page), page.sectionId)

    private fun loadAll(context: Context, subtype: InputMethodSubtype, page: DesignPage): Rows {
        readDesign(context, layoutName(context, subtype, page), page)?.let { content ->
            val rows = runCatching { LayoutDesign.read(content) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@let
            val change = LayoutDesign.numberRowInfo(content, rows).change(isNumberRowOn(context, page))
            return LayoutDesign.withNumberRow(rows, change, { usualNumberRow(context, subtype, page) }, page == DesignPage.LETTERS)
        }
        return if (page.isOwn) newSection(context, subtype) else capture(context, subtype, page)
    }

    /** a new section starts with the symbols, so it has all keys that are needed. Shift would do nothing there. */
    private fun newSection(context: Context, subtype: InputMethodSubtype): Rows = capture(context, subtype, DesignPage.SYMBOLS).map { row ->
        row.map { if (it.action?.label == KeyLabel.SHIFT) it.withAction(KeyAction("…")) else it }
    }

    /** @return the page of the new section */
    fun addSection(context: Context, subtype: InputMethodSubtype, name: String): DesignPage {
        val rows = newSection(context, subtype)
        val page = DesignPage(Sections.add(context.prefs(), name))
        writeSection(context, page, rows)
        return page
    }

    /** the design of a section that was not made by the user is kept for [restoreSection] */
    fun removeSection(context: Context, page: DesignPage) {
        Sections.remove(context.prefs(), page.section)
        if (page.isOwn) {
            LayoutUtilsCustom.getLayoutFile(Sections.layoutName(page.section), page.type, context).delete()
            DesignHistory.remove(context, Sections.layoutName(page.section))
        }
        onSectionsChanged()
    }

    fun restoreSection(context: Context, page: DesignPage) {
        Sections.restore(context.prefs(), page.section)
        onSectionsChanged()
    }

    fun renameSection(context: Context, page: DesignPage, name: String) {
        Sections.rename(context.prefs(), page.section, name)
        onSectionsChanged()
    }

    private fun writeSection(context: Context, page: DesignPage, rows: Rows) {
        LayoutUtilsCustom.getLayoutFile(Sections.layoutName(page.section), page.type, context)
            .writeText(LayoutDesign.write(rows, page.type.default, LayoutDesign.NumberRowMode.OWN))
        onSectionsChanged()
    }

    private fun onSectionsChanged() {
        LayoutUtilsCustom.onLayoutFileChanged()
        LayoutParser.clearCache()
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
    }

    /** for keyboards without a design and old designs, others have the rows that were saved */
    private fun isNumberRowOn(context: Context, page: DesignPage): Boolean {
        val prefs = context.prefs()
        return prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW) || page == DesignPage.SYMBOLS
                && prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS, Defaults.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS)
    }

    /** whether the letters have a number row, no matter whether it was changed */
    fun hasNumberRow(context: Context, subtype: InputMethodSubtype): Boolean {
        val page = DesignPage.LETTERS
        val isOn = isNumberRowOn(context, page)
        val content = readDesign(context, layoutName(context, subtype, page), page) ?: return isOn
        val info = runCatching { LayoutDesign.numberRowInfo(content) }.getOrNull() ?: return isOn
        return when (info.change(isOn)) {
            is LayoutDesign.NumberRowChange.Add -> true
            is LayoutDesign.NumberRowChange.Remove -> false
            else -> info.row >= 0
        }
    }

    /** the number row the keyboard has without a design */
    fun usualNumberRow(context: Context, subtype: InputMethodSubtype, page: DesignPage): List<DesignKey> =
        capture(context, subtype, page) { listOf(it.parseNumberRowKeys()) }.first()

    private fun parse(context: Context, subtype: InputMethodSubtype, page: DesignPage, element: KeyboardElement = page.element,
                      mode: KeyboardMode = KeyboardMode.TEXT, getRows: (KeyboardParser) -> List<List<Key.KeyParams>>): Pair<KeyboardParams, List<List<Captured>>> {
        if (Settings.getValues() == null)
            Settings.getInstance().loadSettings(context)
        val setParams = KeyboardLayoutSet.Params()
        setParams.editorInfo = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        setParams.subtype = RichInputMethodSubtype.get(subtype)
        setParams.settingsValues = Settings.getValues()
        setParams.keyboardWidth = 1000
        setParams.keyboardHeight = 1000
        setParams.mode = mode
        setParams.emojiSearchAvailable = page.isOther // the key is always in the design, see LayoutDesign.write
        val params = KeyboardParams()
        params.mId = KeyboardId(element, setParams)
        KeyboardBuilder(context, params).setupParams()
        val parser = KeyboardParser(params, context, page.type.takeIf { page.isOther })
        parser.shiftNumberRow = false // not a part of the design, so the setting can be changed later
        val rows = getRows(parser).map { row ->
            row.map { key ->
                val data = parser.sources[key] ?: return@map Captured(DesignKey(null, key.mWidth))
                // same as in createPopupKeysArray
                val order = if (element.isAlphabet) params.mPopupKeyOrder else listOf(POPUP_KEYS_NUMBER, POPUP_KEYS_LAYOUT, POPUP_KEYS_SYMBOLS)
                val popups = order.flatMap {
                    when (it) {
                        POPUP_KEYS_NUMBER -> listOfNotNull(data.popup.numberLabel)
                        POPUP_KEYS_SYMBOLS -> listOfNotNull(data.popup.symbol)
                        POPUP_KEYS_LAYOUT -> LayoutDesign.rawPopups(data.popup)
                        else -> emptyList()
                    }
                }
                // the first one is shown on the key
                val hint = if (!element.isAlphabet) null else params.mPopupKeyHintOrder.firstNotNullOfOrNull {
                    when (it) {
                        POPUP_KEYS_NUMBER -> data.popup.numberLabel
                        POPUP_KEYS_SYMBOLS -> data.popup.symbol
                        POPUP_KEYS_LAYOUT -> LayoutDesign.rawPopups(data.popup).firstOrNull()
                        else -> null
                    }
                }
                val width = if (data.width == DesignKey.FILL) DesignKey.FILL else key.mWidth
                val designKey = LayoutDesign.toDesignKey(data, width, (listOfNotNull(hint) + popups).distinct().take(LayoutDesign.MAX_POPUPS))
                Captured(if (page.isOther) designKey.copy(popupOptions = LayoutDesign.popupOptions(data.popup)) else designKey)
            }
        }
        return params to rows
    }

    private class Captured(val key: DesignKey)

    fun capture(context: Context, subtype: InputMethodSubtype, page: DesignPage,
                getRows: (KeyboardParser) -> List<List<Key.KeyParams>> = { it.parseLayout() }): Rows {
        val (params, rows) = parse(context, subtype, page, getRows = getRows)
        // letters are upper case after shift, but some layouts have other keys
        fun parseShifted(element: KeyboardElement) = if (page == DesignPage.LETTERS) parse(context, subtype, page, element, getRows = getRows).second else null
        val shifted = parseShifted(KeyboardElement.ALPHABET_MANUAL_SHIFTED)
        val automatic = parseShifted(KeyboardElement.ALPHABET_AUTOMATIC_SHIFTED)
        val locked = parseShifted(KeyboardElement.ALPHABET_SHIFT_LOCKED)
        // some keys are different when a date or time is asked for
        val modes = if (page.type != LayoutType.NUMBER) emptyMap()
            else FieldVariant.entries.associateWith { parse(context, subtype, page, mode = it.mode, getRows = getRows).second }
        return rows.mapIndexed { r, row ->
            fun key(rows: List<List<Captured>>?, i: Int) = rows?.getOrNull(r)?.takeIf { it.size == row.size }?.get(i)?.key
            row.mapIndexed { i, captured ->
                val key = captured.key.let { key -> key.copy(variants = LayoutDesign.variants(key, modes.mapValues { key(it.value, i) })) }
                val action = key.action ?: return@mapIndexed key
                val shiftedAction = key(shifted, i)?.action
                val isUpperCase = shiftedAction == null || shiftedAction == action
                        || action.text != null && StringUtils.toTitleCaseOfKeyLabel(action.text, params.mId.locale) == shiftedAction.text
                if (isUpperCase) return@mapIndexed key
                val shiftedWhen = when {
                    key(automatic, i)?.action == shiftedAction -> ShiftedWhen.ALWAYS
                    key(locked, i)?.action == shiftedAction -> ShiftedWhen.PRESSED
                    else -> ShiftedWhen.ONCE
                }
                key.withShifted(shiftedAction, shiftedWhen, key(shifted, i)!!.popups)
            }.dropMargins()
        }.filter { it.isNotEmpty() }
    }

    /** rows that don't use the whole width are centered anyway */
    private fun List<DesignKey>.dropMargins(): List<DesignKey> =
        if (size > 2 && first().isGap && last().isGap && abs(first().width - last().width) < 0.001f) subList(1, lastIndex)
        else this

    /**
     *  Makes [rows] the layout for the language, and @return the language with the new layout.
     *  [old] is what it was until now, to be kept as an earlier version if the last change is a while ago.
     */
    fun save(context: Context, subtype: InputMethodSubtype, page: DesignPage, rows: Rows, old: Rows? = null): InputMethodSubtype {
        if (old != null && DesignHistory.isAfterBreak(lastChange(context, subtype, page))) keepVersion(context, subtype, page, old)
        if (page.isOwn) {
            writeSection(context, page, rows)
            return subtype
        }
        val current = layoutName(context, subtype, page)
        val currentDesign = readDesign(context, current, page)
        val name = if (currentDesign != null) current
            else LayoutUtilsCustom.getLayoutName(freeDisplayName(context, subtype, page), page.type, subtype.locale())
        val base = currentDesign?.let { LayoutDesign.readBase(it) } ?: if (currentDesign == null) current else page.type.default
        val numberRow = LayoutDesign.numberRow(rows)
        val mode = if (!page.isOther && numberRow >= 0 && rows[numberRow] == usualNumberRow(context, subtype, page)) LayoutDesign.NumberRowMode.USUAL
            else LayoutDesign.NumberRowMode.OWN
        LayoutUtilsCustom.getLayoutFile(name, page.type, context).writeText(LayoutDesign.write(rows, base, mode, page.type))
        LayoutUtilsCustom.onLayoutFileChanged()
        LayoutParser.clearCache()
        val noShift = page == DesignPage.LETTERS && !ScriptUtils.scriptSupportsUppercase(subtype.locale()) && !LayoutDesign.hasShift(rows)
        return use(context, subtype, page, name, noShift)
    }

    /** the layout that was used before the design [content] */
    private fun baseLayout(context: Context, subtype: InputMethodSubtype, page: DesignPage, name: String, content: String): String =
        LayoutDesign.readBase(content)?.takeIf {
            !page.isOther && it != name && (!LayoutUtilsCustom.isCustomLayout(it) || LayoutUtilsCustom.getLayoutFile(it, page.type, context).isFile)
        } ?: if (page == DesignPage.LETTERS) SubtypeSettings.getMatchingMainLayoutNameForLocale(subtype.locale()) else page.type.default

    private fun hasNoShift(subtype: InputMethodSubtype, layout: String) = SubtypeSettings.getResourceSubtypesForLocale(subtype.locale())
        .firstOrNull { RichInputMethodSubtype.get(it).mainLayoutName == layout }?.containsExtraValueKey(ExtraValue.NO_SHIFT_KEY) == true

    /** the letters as they are without a design */
    fun loadStandard(context: Context, subtype: InputMethodSubtype): Rows {
        val page = DesignPage.LETTERS
        val name = layoutName(context, subtype, page)
        val content = readDesign(context, name, page) ?: return load(context, subtype, page)
        val base = baseLayout(context, subtype, page, name, content)
        val standard = subtype.toSettingsSubtype().withLayout(page.type, base).without(ExtraValue.NO_SHIFT_KEY)
            .let { if (hasNoShift(subtype, base)) it.with(ExtraValue.NO_SHIFT_KEY) else it }
        return Sections.withoutDeadKeys(capture(context, standard.toAdditionalSubtype(), page), page.sectionId)
    }

    /** back to the layout that was used before, the design is deleted if no other language uses it */
    fun reset(context: Context, subtype: InputMethodSubtype, page: DesignPage): InputMethodSubtype {
        if (page.isOwn) return subtype // there is nothing to go back to
        val name = layoutName(context, subtype, page)
        val content = readDesign(context, name, page)
            ?: return if (canReset(context, subtype, page)) use(context, subtype, page, page.type.default, false) else subtype
        val base = baseLayout(context, subtype, page, name, content)
        val new = use(context, subtype, page, base, page == DesignPage.LETTERS && hasNoShift(subtype, base))
        val prefs = context.prefs()
        val isUsed = Settings.readDefaultLayoutName(page.type, prefs) == name || SubtypeSettings.createSettingsSubtypes(
            prefs.getString(Settings.PREF_ADDITIONAL_SUBTYPES, Defaults.PREF_ADDITIONAL_SUBTYPES)!!
        ).any { it.layoutName(page.type) == name }
        if (!isUsed) {
            LayoutUtilsCustom.getLayoutFile(name, page.type, context).delete()
            LayoutUtilsCustom.onLayoutFileChanged()
        }
        LayoutParser.clearCache()
        return new
    }

    private const val DESIGN_NAME = "My keyboard"

    /** whether the layout was made by [save], so that its name says nothing to the user */
    fun isDesignName(layoutName: String) = LayoutUtilsCustom.isCustomLayout(layoutName) && LayoutUtilsCustom.getDisplayName(layoutName).startsWith(DESIGN_NAME)

    private fun freeDisplayName(context: Context, subtype: InputMethodSubtype, page: DesignPage): String {
        // all languages with latin letters share their custom layouts, so the name has to tell them apart
        val name = if (page == DesignPage.LETTERS) "$DESIGN_NAME ${subtype.locale().toLanguageTag()}" else DESIGN_NAME
        return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first {
            !LayoutUtilsCustom.getLayoutFile(LayoutUtilsCustom.getLayoutName(it, page.type, subtype.locale()), page.type, context).exists()
        }
    }

    private fun use(context: Context, subtype: InputMethodSubtype, page: DesignPage, name: String, noShift: Boolean): InputMethodSubtype {
        val prefs = context.prefs()
        val from = subtype.toSettingsSubtype()
        var new = subtype
        if (page != DesignPage.LETTERS && from.layoutName(page.type) == null) {
            Settings.writeDefaultLayoutName(name, page.type, prefs)
        } else {
            val with = from.withLayout(page.type, name).without(ExtraValue.NO_SHIFT_KEY)
                .let { if (noShift || page != DesignPage.LETTERS && from.hasExtraValueOf(ExtraValue.NO_SHIFT_KEY)) it.with(ExtraValue.NO_SHIFT_KEY) else it }
            if (with != from) {
                // without a choice of the user, the languages of the phone are used, and they have to stay
                if (SubtypeSettings.getEnabledSubtypes(false).isEmpty())
                    SubtypeSettings.getEnabledSubtypes(true).toList().forEach { SubtypeSettings.addEnabledSubtype(prefs, it) }
                val wasSelected = SubtypeSettings.getSelectedSubtype(prefs).toSettingsSubtype() == from
                SubtypeUtilsAdditional.changeAdditionalSubtype(from, with, context)
                new = SubtypeSettings.getEnabledSubtypes(true).firstOrNull { it.toSettingsSubtype() == with } ?: with.toAdditionalSubtype()
                if (wasSelected) SubtypeSettings.setSelectedSubtype(prefs, new)
            }
        }
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        return new
    }
}
