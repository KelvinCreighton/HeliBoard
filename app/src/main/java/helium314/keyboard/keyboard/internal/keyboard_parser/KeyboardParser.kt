// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal.keyboard_parser

import android.content.Context
import android.content.res.Configuration
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Key.KeyParams
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyData
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.SimplePopups
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.TextKeyData
import helium314.keyboard.latin.common.isEmoji
import helium314.keyboard.latin.define.DebugFlags
import helium314.keyboard.latin.designer.DesignKey
import helium314.keyboard.latin.designer.KeyAction
import helium314.keyboard.latin.designer.LayoutDesign
import helium314.keyboard.latin.settings.Defaults.default
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.POPUP_KEYS_LAYOUT
import helium314.keyboard.latin.utils.POPUP_KEYS_NUMBER
import helium314.keyboard.latin.utils.ResourceUtils
import helium314.keyboard.latin.utils.POPUP_KEYS_SYMBOLS
import helium314.keyboard.latin.utils.replaceFirst
import helium314.keyboard.latin.utils.splitAt
import helium314.keyboard.latin.utils.sumOf
import java.util.IdentityHashMap
import kotlin.math.roundToInt

/**
 * Abstract parser class that handles creation of keyboard from [KeyData] arranged in rows,
 * provided by the extending class.
 *
 * Functional keys are pre-defined and can't be changed, with exception of comma, period and similar
 * keys in symbol layouts.
 * By default, all normal keys have the same width and flags, which may cause issues with the
 * requirements of certain non-latin languages.
 */
class KeyboardParser(
    private val params: KeyboardParams,
    private val context: Context,
    /** only for the keyboard designer, which shows the number pad for the other orientation too */
    private val forcedLayoutType: LayoutType? = null
) {
    private val defaultLabelFlags = when {
        params.mId.element.isAlphabet -> params.mLocaleKeyboardInfos.labelFlags
        // reproduce the no-hints in symbol layouts
        // todo: add setting? or put it in TextKeyData to happen only if no label flags specified explicitly?
        params.mId.element.isAlphaOrSymbol -> Key.LABEL_FLAGS_DISABLE_HINT_LABEL
        else -> 0
    }

    /** what the keys were made from, for the keyboard designer */
    val sources = IdentityHashMap<KeyParams, KeyData>()

    private fun KeyData.toParams(flags: Int = 0) = toKeyParams(params, flags).also { sources[it] = this }

    fun parseLayout(): ArrayList<ArrayList<KeyParams>> {
        params.readAttributes(context, null)

        // todo: maybe determine layoutType earlier, and to less stuff based on elementId
        val layoutType = forcedLayoutType ?: when (params.mId.element) {
            KeyboardElement.SYMBOLS -> LayoutType.SYMBOLS
            KeyboardElement.SYMBOLS_SHIFTED -> LayoutType.MORE_SYMBOLS
            KeyboardElement.SECTION -> LayoutType.SECTION
            KeyboardElement.PHONE -> LayoutType.PHONE
            KeyboardElement.PHONE_SYMBOLS -> LayoutType.PHONE_SYMBOLS
            KeyboardElement.NUMBER -> LayoutType.NUMBER
            KeyboardElement.NUMPAD -> if (Settings.getValues().mDisplayOrientation == Configuration.ORIENTATION_LANDSCAPE)
                LayoutType.NUMPAD_LANDSCAPE else LayoutType.NUMPAD
            KeyboardElement.DPAD -> LayoutType.DPAD
            KeyboardElement.EMOJI_BOTTOM_ROW -> LayoutType.EMOJI_BOTTOM
            KeyboardElement.CLIPBOARD_BOTTOM_ROW -> LayoutType.CLIPBOARD_BOTTOM
            else -> LayoutType.MAIN
        }
        val baseKeys = LayoutParser.parseLayout(layoutType, params, context)
        addLandscapePadding()
        val design = LayoutParser.getDesign(layoutType, LayoutParser.getLayoutName(layoutType, params, context), context)
        val keysInRows = if (design != null) createWholeKeyboardRows(baseKeys, design) else createRows(baseKeys)
        val heightRescale: Float
        if (params.mId.element.isBottomRow) {
            heightRescale = 4f
            // to have same height as alpha keyboard we act as if we had the default number of rows
            val virtualRows = if (ResourceUtils.sWholeKeyboardRows > 0) ResourceUtils.sWholeKeyboardRows
                else if (Settings.getValues().mShowsNumberRow) 5 else 4 // determine from Settings, because it's not actually in params for bottom rows
            // params rescale is not perfect, especially mTopPadding may cause 1 pixel offsets because it's already been converted to int once
            params.mOccupiedHeight /= virtualRows
            params.mBaseHeight /= virtualRows
            params.mTopPadding = (params.mTopPadding.toDouble() / virtualRows).roundToInt()
        } else {
            // rescale height if we have anything but the usual 4 rows
            heightRescale = if (keysInRows.size != 4) 4f / keysInRows.size else 1f
        }
        if (heightRescale != 1f) {
            keysInRows.forEach { row -> row.forEach { it.mHeight *= heightRescale } }
        }
        // rescale without changing keyboard height
        if (params.mId.element.takesFunctionalKeys) {
            val bottomRowScale = Settings.getValues().mBottomRowScale
            val otherRowScale = (keysInRows.size - bottomRowScale) / (keysInRows.size - 1)
            keysInRows.forEachIndexed { i, row ->
                row.forEach { it.mHeight *= if (i == keysInRows.lastIndex) bottomRowScale else otherRowScale }
            }
        }

        return keysInRows
    }

    /** the usual number row, for the keyboard designer */
    fun parseNumberRowKeys(): List<KeyParams> {
        params.readAttributes(context, null)
        return getNumberRowKeys(getNumberRow()).map { it.toParams(defaultLabelFlags) }
    }

    private fun getNumberRowKeys(numberRow: List<KeyData>): MutableList<KeyData> {
        return numberRow.mapTo(mutableListOf()) { it.copy(newLabelFlags = defaultLabelFlags) }
    }

    /** same as [LayoutDesign.withNumberRow], but for the keys of the current shift state */
    private fun changeNumberRow(baseKeys: MutableList<MutableList<KeyData>>, design: LayoutDesign.NumberRowInfo) {
        val id = params.mId
        val change = design.change(id.numberRowEnabled || id.numberRowInSymbols && id.element == KeyboardElement.SYMBOLS)
        when (change) {
            is LayoutDesign.NumberRowChange.None -> Unit
            is LayoutDesign.NumberRowChange.Add -> baseKeys.add(0, getNumberRowKeys(getNumberRow()))
            is LayoutDesign.NumberRowChange.Replace -> baseKeys[change.row] = getNumberRowKeys(getNumberRow())
            is LayoutDesign.NumberRowChange.Remove -> {
                baseKeys.removeAt(change.row)
                if (!id.element.isAlphabet || baseKeys.any { row -> row.any { key -> LayoutDesign.rawPopups(key.popup).any { it in design.digits } } })
                    return
                val row = baseKeys.first()
                row.indices.filterNot { row[it].isKeyPlaceholder() }.zip(design.digits).forEach { (i, digit) ->
                    row[i] = row[i].copy(newPopup = SimplePopups(listOf(digit)).merge(row[i].popup))
                }
            }
        }
    }

    /** The settings for the number row are for all its digits, also if the row was changed. A key that has something else for shift isn't a digit here. */
    private fun applyNumberRowSettings(baseKeys: MutableList<MutableList<KeyData>>) {
        if (!params.mId.element.isAlphaOrSymbol) return
        fun digit(key: KeyData) = key.label.takeIf { it.isNotEmpty() && it.codePointCount(0, it.length) == 1 }
            ?.let { Character.digit(it.codePointAt(0), 10) } ?: -1
        val row = baseKeys.firstOrNull { row -> row.map { digit(it) }.filter { it >= 0 }.distinct().size >= 5 } ?: return
        val shifted = if (!shiftNumberRow || !params.mId.element.isAlphabetShiftedManually) emptyMap()
            else parseNumberRow(false).map { digit(it) }.zip(parseNumberRow(true)).toMap()
        row.indices.forEach { i ->
            val digit = digit(row[i])
            if (digit < 0) return@forEach
            val key = shifted[digit]?.let { row[i].copy(newLabel = it.label, newCode = it.code, newPopup = it.popup) } ?: row[i]
            row[i] = getNumberRowKeys(listOf(key)).single()
        }
    }

    /** the layout has all keys at their place, so nothing is added or moved, except the number row */
    private fun createWholeKeyboardRows(baseKeys: MutableList<MutableList<KeyData>>, design: LayoutDesign.NumberRowInfo): ArrayList<ArrayList<KeyParams>> {
        // The long press keys of the layout are those the user chose, so they are always used. They stand for the numbers
        // and symbols other layouts get, and take their place in the order.
        listOf(params.mPopupKeyOrder, params.mPopupKeyHintOrder).forEach { order ->
            val index = order.indexOfFirst { it == POPUP_KEYS_NUMBER || it == POPUP_KEYS_SYMBOLS || it == POPUP_KEYS_LAYOUT }
            order.removeAll { it == POPUP_KEYS_NUMBER || it == POPUP_KEYS_SYMBOLS || it == POPUP_KEYS_LAYOUT }
            if (index >= 0) order.add(index, POPUP_KEYS_LAYOUT)
            else if (order === params.mPopupKeyOrder) order.add(POPUP_KEYS_LAYOUT)
        }
        baseKeys.removeAll { it.isEmpty() }
        if (baseKeys.size == design.rowCount) {
            changeNumberRow(baseKeys, design)
            applyNumberRowSettings(baseKeys)
        }
        if (!params.mAllowRedundantPopupKeys)
            params.baseKeys = baseKeys.flatMap { row -> row.map { it.toKeyParams(params) } }
        val keys = baseKeys.map { row -> row.map { 
            // same look as in other layouts, where the function keys don't get the default flags
            it.toParams(getScaleFlag(it) or if (KeyAction.isFunctionName(it.label) && !it.label.startsWith(KeyLabel.CURRENCY)) 0 else defaultLabelFlags)
         } }
        // keys of number layouts are wider, but the designer shows all pages with the same default
        val defaultWidth = if (params.mId.element.isNumberLayout) DesignKey.DEFAULT_WIDTH else params.mDefaultKeyWidth
        return setReasonableWidths(keys, keys.map { emptyList<KeyParams>() to emptyList() }, defaultWidth)
    }

    private fun getScaleFlag(key: KeyData) =
        if (key.label.length > 2 && key.label.codePointCount(0, key.label.length) > 2 && !isEmoji(key.label)) Key.LABEL_FLAGS_AUTO_X_SCALE
        else 0

    /** for number layouts in landscape mode (maybe do it some other way later) */
    private fun addLandscapePadding() {
        val element = params.mId.element
        if (element.isNumberLayout && element != KeyboardElement.NUMPAD
                && context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            params.mLeftPadding = (params.mOccupiedWidth * 0.1f).toInt()
            params.mRightPadding = (params.mOccupiedWidth * 0.1f).toInt()
            params.mBaseWidth = params.mOccupiedWidth - params.mLeftPadding - params.mRightPadding
        }
    }

    private fun createRows(baseKeys: MutableList<MutableList<KeyData>>): ArrayList<ArrayList<KeyParams>> {
        val element = params.mId.element
        val numberRow = getNumberRow()
        addNumberRowOrPopupKeys(baseKeys, numberRow)
        if (element.isAlphabet)
            addSymbolPopupKeys(baseKeys)
        if (element.isAlphaOrSymbol && params.mId.numberRowEnabled) {
            baseKeys.add(0, getNumberRowKeys(numberRow))
        }
        if (!params.mAllowRedundantPopupKeys)
            params.baseKeys = baseKeys.flatMap { row -> row.map { it.toKeyParams(params) } }

        val allFunctionalKeys = LayoutParser.parseLayout(LayoutType.FUNCTIONAL, params, context)
        adjustBottomFunctionalRowAndBaseKeys(allFunctionalKeys, baseKeys)

        if (allFunctionalKeys.none { it.singleOrNull()?.isKeyPlaceholder() == true })
            // add a placeholder so splitAt does what we really want
            allFunctionalKeys.add(0, mutableListOf(TextKeyData(type = KeyType.PLACEHOLDER)))

        val (functionalKeysTop, functionalKeysBottom) = allFunctionalKeys.splitAt { it.singleOrNull()?.isKeyPlaceholder() == true }

        // offset for bottom, relevant for getting correct functional key rows
        val bottomIndexOffset = baseKeys.size - functionalKeysBottom.size

        val functionalKeys = mutableListOf<Pair<List<KeyParams>, List<KeyParams>>>()
        val baseKeyParams = baseKeys.mapIndexed { i, it ->
            val row: List<KeyData> = if (element.isAlphaOrSymbol && i == baseKeys.lastIndex - 1 && params.setTabletExtraKeys) {
                // add bottom row extra keys
                val tabletExtraKeys = params.mLocaleKeyboardInfos.getTabletExtraKeys(element)
                tabletExtraKeys.first + it + tabletExtraKeys.second
            } else {
                it
            }

            // build list of functional keys of same size as baseKeys
            val functionalKeysFromTop = functionalKeysTop.getOrNull(i) ?: emptyList()
            val functionalKeysFromBottom = functionalKeysBottom.getOrNull(i - bottomIndexOffset) ?: emptyList()
            functionalKeys.add(getFunctionalKeysBySide(functionalKeysFromTop, functionalKeysFromBottom))

            row.map { key ->
                if (DebugFlags.DEBUG_ENABLED)
                    Log.v(TAG, "adding key ${key.label}, ${key.code}")
                key.toParams(defaultLabelFlags or getScaleFlag(key))
            }
        }
        return setReasonableWidths(baseKeyParams, functionalKeys)
    }

    /** interprets key width -1, adjusts row size to nicely fit on screen, adds spacers if necessary */
    private fun setReasonableWidths(bassKeyParams: List<List<KeyParams>>, functionalKeys: List<Pair<List<KeyParams>, List<KeyParams>>>,
                                    defaultWidth: Float = params.mDefaultKeyWidth): ArrayList<ArrayList<KeyParams>> {
        val keysInRows = ArrayList<ArrayList<KeyParams>>()
        // expand width = -1 keys and make sure rows fit on screen, insert spacers if necessary
        bassKeyParams.forEachIndexed { i, keys ->
            val (functionalKeysLeft, functionalKeysRight) = functionalKeys[i]
            // sum up width, excluding -1 elements (put those in a separate list)
            val varWidthKeys = mutableListOf<KeyParams>()
            var totalWidth = 0f
            val allKeys = (functionalKeysLeft + keys + functionalKeysRight)
            allKeys.forEach {
                if (it.mWidth == -1f) varWidthKeys.add(it)
                else totalWidth += it.mWidth
            }

            // set width for varWidthKeys
            if (varWidthKeys.isNotEmpty()) {
                val width = if (totalWidth + varWidthKeys.size * defaultWidth > 1)
                    defaultWidth // never go below default width
                else (1f - totalWidth) / varWidthKeys.size // split remaining space evenly
                varWidthKeys.forEach { it.mWidth = width }

                // re-calculate total width
                totalWidth = allKeys.sumOf { it.mWidth }
            }

            // re-scale total width, or add spacers (or do nothing if totalWidth is near 1)
            if (totalWidth < 0.9999f) { // add spacers
                val spacerWidth = (1f - totalWidth) / 2
                val paramsRow = ArrayList<KeyParams>(functionalKeysLeft + KeyParams.newSpacer(params, spacerWidth) + keys +
                        KeyParams.newSpacer(params, spacerWidth) + functionalKeysRight)
                keysInRows.add(paramsRow)
            } else {
                if (totalWidth > 1.0001f) { // re-scale total width
                    val normalKeysWith = keys.sumOf { it.mWidth }
                    val functionalKeysWidth = totalWidth - normalKeysWith
                    val scaleFactor = (1f - functionalKeysWidth) / normalKeysWith
                    // re-scale normal  keys if factor is > 0.82, otherwise re-scale all keys
                    if (scaleFactor > 0.82f) keys.forEach { it.mWidth *= scaleFactor }
                    else allKeys.forEach { it.mWidth /= totalWidth }
                }
                keysInRows.add(ArrayList(allKeys))
            }
        }

        // adjust last normal row key widths to be aligned with row above, assuming a reasonably close-to-default alpha / symbol layout
        // like in original layouts, e.g. for nordic and swiss layouts
        val element = params.mId.element
        if (!element.takesFunctionalKeys || bassKeyParams.size < 3 || bassKeyParams.last().isNotEmpty())
            return keysInRows
        val lastNormalRow = bassKeyParams[bassKeyParams.lastIndex - 1]
        val rowAboveLast = bassKeyParams[bassKeyParams.lastIndex - 2]
        val lastNormalRowKeyWidth = lastNormalRow.first().mWidth
        val rowAboveLastNormalRowKeyWidth = rowAboveLast.first().mWidth
        if (lastNormalRowKeyWidth <= rowAboveLastNormalRowKeyWidth + 0.0001f // no need
            || lastNormalRowKeyWidth / rowAboveLastNormalRowKeyWidth > 1.1f // don't resize on large size difference
            || lastNormalRow.any { it.isSpacer } || rowAboveLast.any { it.isSpacer } // annoying to deal with, and probably no resize wanted anyway
            || lastNormalRow.any { it.mWidth != lastNormalRowKeyWidth } || rowAboveLast.any { it.mWidth != rowAboveLastNormalRowKeyWidth })
            return keysInRows
        val numberOfKeysInLast = lastNormalRow.count { it.mBackgroundType == Key.BACKGROUND_TYPE_NORMAL }
        val widthBefore = numberOfKeysInLast * lastNormalRowKeyWidth
        val widthAfter = numberOfKeysInLast * rowAboveLastNormalRowKeyWidth
        val spacerWidth = (widthBefore - widthAfter) / 2
        // resize keys
        lastNormalRow.forEach { if (it.mBackgroundType == Key.BACKGROUND_TYPE_NORMAL) it.mWidth = rowAboveLastNormalRowKeyWidth }
        // add spacers
        val lastNormalFullRow = keysInRows[keysInRows.lastIndex - 1]
        lastNormalFullRow.add(lastNormalFullRow.indexOfFirst { it == lastNormalRow.first() }, KeyParams.newSpacer(params, spacerWidth))
        lastNormalFullRow.add(lastNormalFullRow.indexOfLast { it == lastNormalRow.last() } + 1, KeyParams.newSpacer(params, spacerWidth))

        return keysInRows
    }

    /**
     *  adds / removes keys to the bottom row
     *  assumes a close-to-default bottom row consisting only of functional keys
     *  does nothing if not isAlphaOrSymbolKeyboard or assumptions not met
     *  adds an empty row to baseKeys, to have a baseKey row for the bottom functional row
     */
    private fun adjustBottomFunctionalRowAndBaseKeys(allFunctionalKeys: MutableList<MutableList<KeyData>>, baseKeys: MutableList<MutableList<KeyData>>) {
        val functionalKeysBottom = allFunctionalKeys.lastOrNull() ?: return
        if (!params.mId.element.takesFunctionalKeys || functionalKeysBottom.isEmpty() || functionalKeysBottom.any { it.isKeyPlaceholder() })
            return
        // replace comma / period if 2 keys in normal bottom row
        if (baseKeys.last().size == 2) {
            val newComma = baseKeys.last()[0]
            functionalKeysBottom.replaceFirst(
                { it.label == KeyLabel.COMMA || it.groupId == KeyData.GROUP_COMMA},
                { newComma.copy(newGroupId = 1, newType = newComma.type, newLabelFlags = it.labelFlags or newComma.labelFlags) }
            )
            val newPeriod = baseKeys.last()[1]
            functionalKeysBottom.replaceFirst(
                { it.label == KeyLabel.PERIOD || it.groupId == KeyData.GROUP_PERIOD},
                { newPeriod.copy(newGroupId = 2, newType = newPeriod.type, newLabelFlags = it.labelFlags or newPeriod.labelFlags) }
            )
            baseKeys.removeAt(baseKeys.lastIndex)
        }
        // add zwnj key next to space if necessary
        val spaceIndex = functionalKeysBottom.indexOfFirst { it.label == KeyLabel.SPACE && it.width <= 0 } // width could be 0 or -1
        if (spaceIndex >= 0) {
            if (params.mLocaleKeyboardInfos.hasZwnjKey && params.mId.element.isAlphabet) {
                functionalKeysBottom.add(spaceIndex + 1, TextKeyData(label = KeyLabel.ZWNJ))
            }
        }
        baseKeys.add(mutableListOf())
    }

    // ideally we would get all functional keys in a nice list of pairs from the start, but at least it works...
    private fun getFunctionalKeysBySide(functionalKeysFromTop: List<KeyData>, functionalKeysFromBottom: List<KeyData>): Pair<List<KeyParams>, List<KeyParams>> {
        val (functionalKeysFromTopLeft, functionalKeysFromTopRight) = functionalKeysFromTop.splitAt { it.isKeyPlaceholder() }
        val (functionalKeysFromBottomLeft, functionalKeysFromBottomRight) = functionalKeysFromBottom.splitAt { it.isKeyPlaceholder() }
        // functional keys from top rows are the outermost, if there are some in the same row
        functionalKeysFromTopLeft.addAll(functionalKeysFromBottomLeft)
        functionalKeysFromBottomRight.addAll(functionalKeysFromTopRight)
        val functionalKeysLeft = functionalKeysFromTopLeft.map { it.toParams() }
        val functionalKeysRight = functionalKeysFromBottomRight.map { it.toParams() }
        return functionalKeysLeft to functionalKeysRight
    }

    private fun addNumberRowOrPopupKeys(baseKeys: MutableList<MutableList<KeyData>>, numberRow: MutableList<KeyData>) {
        if (!params.mId.numberRowEnabled && params.mId.numberRowInSymbols && params.mId.element == KeyboardElement.SYMBOLS) {
            // replace first symbols row with number row, but use the labels as popupKeys
            val numberRowCopy = numberRow.toMutableList()
            numberRowCopy.forEachIndexed { index, keyData -> keyData.popup.symbol = baseKeys[0].getOrNull(index)?.label }
            baseKeys[0] = numberRowCopy
        } else if (!params.mId.numberRowEnabled && params.mId.element.isAlphabet && !hasBuiltInNumbers()) {
            if (baseKeys[0].any { it.popup.main != null || !it.popup.relevant.isNullOrEmpty() } // first row of baseKeys has any layout popup key
                && params.mPopupKeyHintOrder.let {
                    val layout = it.indexOf(POPUP_KEYS_LAYOUT)
                    val number = it.indexOf(POPUP_KEYS_NUMBER)
                    layout != -1 && layout < number // layout before number label
                }
            ) {
                // remove number from labels, to avoid awkward mix of numbers and others caused by layout popup keys
                params.mPopupKeyHintOrder.remove(POPUP_KEYS_NUMBER)
            }
            // add number to the first row
            baseKeys.first().forEachIndexed { index, keyData -> keyData.popup.numberLabel = numberRow.getOrNull(index)?.label }
        }
    }

    private fun addSymbolPopupKeys(baseKeys: MutableList<MutableList<KeyData>>) {
        val name = LayoutParser.getLayoutName(LayoutType.SYMBOLS, params, context)
        // in a whole keyboard the symbols are not at the place of the letter they belong to
        val layout = if (LayoutParser.getDesign(LayoutType.SYMBOLS, name, context) == null)
                LayoutParser.parseLayout(LayoutType.SYMBOLS, params, context)
            else LayoutParser.parseLayout(LayoutType.SYMBOLS, LayoutType.SYMBOLS.default, params, context)
        layout.forEachIndexed { i, row ->
            val baseRow = baseKeys.getOrNull(i) ?: return@forEachIndexed
            row.forEachIndexed { j, key ->
                baseRow.getOrNull(j)?.popup?.symbol = key.label
            }
        }
    }

    /** whether numbers change to symbols with shift */
    var shiftNumberRow = Settings.getValues().mNumberRowShiftSymbols

    /** without a number row its keys are only used as long press keys, they stay numbers */
    private fun parseNumberRow(withShift: Boolean = shiftNumberRow && params.mId.numberRowEnabled): MutableList<KeyData> {
        val id = params.mId
        if (!id.element.isAlphabetShiftedManually || withShift)
            return LayoutParser.parseLayout(LayoutType.NUMBER_ROW, params, context).first()
        // shift should not affect the number row, so parse it as if the keyboard was not shifted
        params.mId = id.copy(element = KeyboardElement.ALPHABET).apply { editorInfo = id.editorInfo }
        try {
            return LayoutParser.parseLayout(LayoutType.NUMBER_ROW, params, context).first()
        } finally {
            params.mId = id
        }
    }

    private fun getNumberRow(): MutableList<KeyData> {
        val row = parseNumberRow()
        val localizedNumbers = params.mLocaleKeyboardInfos.localizedNumberKeys
        if (localizedNumbers?.size != 10) return row
        if (Settings.getValues().mLocalizedNumberRow) {
            // replace 0-9 with localized numbers, and move latin number into popup
            for (i in row.indices) {
                val key = row[i]
                val number = key.label.toIntOrNull() ?: continue
                when (number) {
                    0 -> row[i] = key.copy(newLabel = localizedNumbers[9], newCode = KeyCode.UNSPECIFIED, newPopup = SimplePopups(listOf(key.label)).merge(key.popup))
                    in 1..9 -> row[i] = key.copy(newLabel = localizedNumbers[number - 1], newCode = KeyCode.UNSPECIFIED, newPopup = SimplePopups(listOf(key.label)).merge(key.popup))
                }
            }
        } else {
            // add localized numbers to popups on 0-9
            for (i in row.indices) {
                val key = row[i]
                val number = key.label.toIntOrNull() ?: continue
                when (number) {
                    0 -> row[i] = key.copy(newPopup = SimplePopups(listOf(localizedNumbers[9])).merge(key.popup))
                    in 1..9 -> row[i] = key.copy(newPopup = SimplePopups(listOf(localizedNumbers[number - 1])).merge(key.popup))
                }
            }
        }
        return row
    }

    // some layouts have numbers hardcoded in the main layout (pcqwerty as keys, and others as popups)
    private fun hasBuiltInNumbers() = when (params.mId.subtype.mainLayoutName) {
        "pcqwerty" -> true
        "lao", "thai", "korean_sebeolsik_390", "korean_sebeolsik_final" -> params.mPopupKeyOrder.contains(POPUP_KEYS_LAYOUT)
        else -> false
    }

    companion object {
        private const val TAG = "KeyboardParser"
    }

}
