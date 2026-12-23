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
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.keyboard_parser.KeyboardParser
import helium314.keyboard.keyboard.internal.keyboard_parser.LayoutParser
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

/** The pages of the keyboard that can be designed */
enum class DesignPage(val type: LayoutType, val element: KeyboardElement) {
    LETTERS(LayoutType.MAIN, KeyboardElement.ALPHABET),
    SYMBOLS(LayoutType.SYMBOLS, KeyboardElement.SYMBOLS),
    MORE_SYMBOLS(LayoutType.MORE_SYMBOLS, KeyboardElement.SYMBOLS_SHIFTED),
}

/** Reads what the keyboard looks like now, and makes a changed one the layout that is used */
object DesignStore {
    fun layoutName(context: Context, subtype: InputMethodSubtype, page: DesignPage): String {
        val rich = RichInputMethodSubtype.get(subtype)
        return if (page == DesignPage.LETTERS) rich.mainLayoutName
        else rich.layouts[page.type] ?: Settings.readDefaultLayoutName(page.type, context.prefs())
    }

    fun isDesigned(context: Context, subtype: InputMethodSubtype, page: DesignPage) =
        readDesign(context, layoutName(context, subtype, page), page) != null

    private fun readDesign(context: Context, name: String, page: DesignPage): String? {
        if (!LayoutUtilsCustom.isCustomLayout(name)) return null
        val file = LayoutUtilsCustom.getLayoutFile(name, page.type, context)
        return if (file.isFile) file.readText().takeIf { isWholeKeyboard(it) } else null
    }

    /** the design if there is one, otherwise all keys of the keyboard as it is now */
    fun load(context: Context, subtype: InputMethodSubtype, page: DesignPage): Rows {
        readDesign(context, layoutName(context, subtype, page), page)?.let { content ->
            val rows = runCatching { LayoutDesign.read(content) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@let
            val change = LayoutDesign.numberRowInfo(content, rows).change(isNumberRowOn(context, page))
            return LayoutDesign.withNumberRow(rows, change, { usualNumberRow(context, subtype, page) }, page == DesignPage.LETTERS)
        }
        return capture(context, subtype, page)
    }

    private fun isNumberRowOn(context: Context, page: DesignPage): Boolean {
        val prefs = context.prefs()
        return prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW) || page == DesignPage.SYMBOLS
                && prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS, Defaults.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS)
    }

    /** the number row the keyboard has without a design */
    fun usualNumberRow(context: Context, subtype: InputMethodSubtype, page: DesignPage): List<DesignKey> =
        capture(context, subtype, page) { listOf(it.parseNumberRowKeys()) }.first()

    private fun parse(context: Context, subtype: InputMethodSubtype, element: KeyboardElement,
                      getRows: (KeyboardParser) -> List<List<Key.KeyParams>>): Pair<KeyboardParams, List<List<Captured>>> {
        if (Settings.getValues() == null)
            Settings.getInstance().loadSettings(context)
        val setParams = KeyboardLayoutSet.Params()
        setParams.editorInfo = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        setParams.subtype = RichInputMethodSubtype.get(subtype)
        setParams.settingsValues = Settings.getValues()
        setParams.keyboardWidth = 1000
        setParams.keyboardHeight = 1000
        val params = KeyboardParams()
        params.mId = KeyboardId(element, setParams)
        KeyboardBuilder(context, params).setupParams()
        val parser = KeyboardParser(params, context)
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
                Captured(LayoutDesign.toDesignKey(data, width, (listOfNotNull(hint) + popups).distinct().take(LayoutDesign.MAX_POPUPS)))
            }
        }
        return params to rows
    }

    private class Captured(val key: DesignKey)

    fun capture(context: Context, subtype: InputMethodSubtype, page: DesignPage,
                getRows: (KeyboardParser) -> List<List<Key.KeyParams>> = { it.parseLayout() }): Rows {
        val (params, rows) = parse(context, subtype, page.element, getRows)
        // letters are upper case after shift, but some layouts have other keys
        fun parseShifted(element: KeyboardElement) = if (page == DesignPage.LETTERS) parse(context, subtype, element, getRows).second else null
        val shifted = parseShifted(KeyboardElement.ALPHABET_MANUAL_SHIFTED)
        val automatic = parseShifted(KeyboardElement.ALPHABET_AUTOMATIC_SHIFTED)
        val locked = parseShifted(KeyboardElement.ALPHABET_SHIFT_LOCKED)
        return rows.mapIndexed { r, row ->
            fun key(rows: List<List<Captured>>?, i: Int) = rows?.getOrNull(r)?.takeIf { it.size == row.size }?.get(i)?.key
            row.mapIndexed { i, captured ->
                val key = captured.key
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
     *  If the number row of the letters was added or removed, the setting for it is changed too.
     */
    fun save(context: Context, subtype: InputMethodSubtype, page: DesignPage, rows: Rows): InputMethodSubtype {
        val current = layoutName(context, subtype, page)
        val currentDesign = readDesign(context, current, page)
        val name = if (currentDesign != null) current
            else LayoutUtilsCustom.getLayoutName(freeDisplayName(context, subtype, page), page.type, subtype.locale())
        val base = currentDesign?.let { LayoutDesign.readBase(it) } ?: if (currentDesign == null) current else page.type.default
        val isOn = isNumberRowOn(context, page)
        val hasNumberRow = LayoutDesign.numberRow(rows) >= 0
        val wasSwitched = hasNumberRow != (LayoutDesign.numberRow(load(context, subtype, page)) >= 0)
        val wasOwn = currentDesign?.let { LayoutDesign.numberRowInfo(it).mode } == LayoutDesign.NumberRowMode.OWN
        val switchSetting = wasSwitched && page == DesignPage.LETTERS && hasNumberRow != isOn
        val mode = when {
            page == DesignPage.LETTERS && !wasSwitched && (wasOwn || hasNumberRow != isOn) -> LayoutDesign.NumberRowMode.OWN
            page != DesignPage.LETTERS && (wasSwitched || wasOwn || hasNumberRow != isOn) -> LayoutDesign.NumberRowMode.OWN
            hasNumberRow && rows[LayoutDesign.numberRow(rows)] == usualNumberRow(context, subtype, page) -> LayoutDesign.NumberRowMode.STANDARD
            else -> LayoutDesign.NumberRowMode.CUSTOM
        }
        LayoutUtilsCustom.getLayoutFile(name, page.type, context).writeText(LayoutDesign.write(rows, base, mode))
        if (switchSetting) {
            context.prefs().edit { putBoolean(Settings.PREF_SHOW_NUMBER_ROW, hasNumberRow) }
            Settings.getInstance().loadSettings(context)
        }
        LayoutUtilsCustom.onLayoutFileChanged()
        LayoutParser.clearCache()
        val noShift = page == DesignPage.LETTERS && !ScriptUtils.scriptSupportsUppercase(subtype.locale()) && !LayoutDesign.hasShift(rows)
        return use(context, subtype, page, name, noShift)
    }

    /** back to the layout that was used before, the design is deleted if no other language uses it */
    fun reset(context: Context, subtype: InputMethodSubtype, page: DesignPage): InputMethodSubtype {
        val name = layoutName(context, subtype, page)
        val content = readDesign(context, name, page) ?: return subtype
        val standard = if (page == DesignPage.LETTERS) SubtypeSettings.getMatchingMainLayoutNameForLocale(subtype.locale()) else page.type.default
        val base = LayoutDesign.readBase(content)?.takeIf {
            it != name && (!LayoutUtilsCustom.isCustomLayout(it) || LayoutUtilsCustom.getLayoutFile(it, page.type, context).isFile)
        } ?: standard
        val noShift = page == DesignPage.LETTERS && SubtypeSettings.getResourceSubtypesForLocale(subtype.locale())
            .firstOrNull { RichInputMethodSubtype.get(it).mainLayoutName == base }?.containsExtraValueKey(ExtraValue.NO_SHIFT_KEY) == true
        val new = use(context, subtype, page, base, noShift)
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

    private fun freeDisplayName(context: Context, subtype: InputMethodSubtype, page: DesignPage): String {
        // all languages with latin letters share their custom layouts, so the name has to tell them apart
        val name = if (page == DesignPage.LETTERS) "My keyboard ${subtype.locale().toLanguageTag()}" else "My keyboard"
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
