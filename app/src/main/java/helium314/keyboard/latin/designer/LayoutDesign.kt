// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.designer

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardMode
import helium314.keyboard.keyboard.internal.KeySpecParser
import helium314.keyboard.keyboard.internal.KeyboardCodesSet
import helium314.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.AbstractKeyData
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.CaseSelector
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyData
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel.convertFlorisLabel
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyboardStateSelector
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.MultiTextKeyData
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.PopupSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.ShiftStateSelector
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.SimplePopups
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.VariationSelector
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.toolbarKeyStrings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * A layout made with the keyboard designer has every key of the keyboard: letters, bottom row, shift, delete, number row.
 * Nothing is added to it. It is a normal custom layout file (see layouts.md) with [WHOLE_KEYBOARD_MARK] as first line.
 */
const val WHOLE_KEYBOARD_MARK = "// whole keyboard"

fun isWholeKeyboard(layoutContent: String) = layoutContent.trimStart().startsWith(WHOLE_KEYBOARD_MARK)

/** What a key does. [label] is as in layout files: a name like "shift", or the text to write, which may be "shown|written". */
data class KeyAction(val label: String, val code: Int = KeyCode.UNSPECIFIED) {
    /** in one string, as needed for long press keys */
    val spec get() = when {
        code == KeyCode.UNSPECIFIED -> label
        code >= 32 -> "$label|${StringUtils.newSingleCodePointString(code)}"
        else -> "$label|${KeyboardCodesSet.PREFIX_CODE}$code"
    }

    /** the text this key writes, null if it's a function */
    val text: String? get() {
        if (code >= 32) return StringUtils.newSingleCodePointString(code)
        if (code != KeyCode.UNSPECIFIED || isFunctionName(label) || label.contains(KeyboardCodesSet.PREFIX_CODE)) return null
        val keyCode = runCatching { KeySpecParser.getCode(label) }.getOrDefault(KeyCode.UNSPECIFIED)
        if (keyCode > 0) return StringUtils.newSingleCodePointString(keyCode)
        return runCatching { KeySpecParser.getOutputText(label, KeyCode.MULTIPLE_CODE_POINTS) ?: KeySpecParser.getLabel(label) }.getOrNull()
    }

    companion object {
        /** a key that writes [text], and shows [shown] if that's not null */
        fun ofText(text: String, shown: String? = null): KeyAction {
            val show = shown?.takeIf { it.isNotEmpty() && it != text }
            if (show == null && text.codePointCount(0, text.length) == 1) return KeyAction(text)
            // without giving both, the text could be understood as the name of a function
            if (show == null && !isFunctionName(text)) return KeyAction(escape(text))
            return KeyAction(escape(show ?: text) + "|" + escape(text))
        }

        fun escape(text: String) = text.replace("\\", "\\\\").replace("|", "\\|")
            .let { if (it.length > 1 && it.startsWith("!")) "\\$it" else it } // !code/ and !icon/ have a meaning

        private val functionNames = setOf(KeyLabel.COM, KeyLabel.LANGUAGE_SWITCH, KeyLabel.ACTION, KeyLabel.DELETE, KeyLabel.SHIFT,
            KeyLabel.NUMPAD, KeyLabel.DPAD, KeyLabel.SYMBOL, KeyLabel.ALPHA, KeyLabel.SYMBOL_ALPHA, KeyLabel.PERIOD, KeyLabel.COMMA,
            KeyLabel.SPACE, KeyLabel.ZWNJ, KeyLabel.CTRL, KeyLabel.ALT, KeyLabel.FN, KeyLabel.META, KeyLabel.TAB, KeyLabel.ESCAPE,
            KeyLabel.TIMESTAMP, KeyLabel.EMOJI_SEARCH)

        fun isFunctionName(label: String) = label in functionNames || label in toolbarKeyStrings.values || label.startsWith("$$$")
                || Sections.idOf(label) != null
                || label.startsWith("!") && label.length > 1 || label.convertFlorisLabel() != label
    }
}

/** kinds of number fields for which a key can be different, [id] is as in layout files */
enum class FieldVariant(val id: String, val mode: KeyboardMode) {
    DATE("date", KeyboardMode.DATE), TIME("time", KeyboardMode.TIME), DATETIME("datetime", KeyboardMode.DATETIME)
}

enum class ShiftedWhen {
    /** also at the start of a sentence */
    ALWAYS,
    /** when the user pressed shift */
    PRESSED,
    /** when the user pressed shift once, not with caps lock */
    ONCE,
}

data class DesignKey(
    /** null is a gap */
    val action: KeyAction?,
    /** part of the width of the keyboard, or [FILL] */
    val width: Float = DEFAULT_WIDTH,
    /** null: the same, but upper case */
    val shifted: KeyAction? = null,
    /** null is what is usual: letters always, others like < instead of , only when shift was pressed */
    val shiftedWhen: ShiftedWhen? = null,
    /** null if the held keys are the same with shift */
    val shiftedPopups: List<String>? = null,
    /** shown when the key is held, in the format of [KeyAction.spec]. Accents of the language are added to these. */
    val popups: List<String> = emptyList(),
    /** only for the look, null is what is usual for the key */
    val type: KeyType? = null,
    val groupId: Int = KeyData.GROUP_DEFAULT,
    val labelFlags: Int = 0,
    /** How the held keys are shown, like !noPanelAutoPopupKey!. Only written if they fit to [popups] */
    val popupOptions: List<String> = emptyList(),
    /** What the key is in fields for a date or time, if that's different. They always have the size of this key. */
    val variants: Map<FieldVariant, DesignKey> = emptyMap(),
) {
    val isGap get() = action == null

    fun withShifted(action: KeyAction?, shiftedWhen: ShiftedWhen, popups: List<String>): DesignKey {
        if (action == null) return copy(shifted = null, shiftedWhen = null, shiftedPopups = null)
        val new = copy(shifted = action, shiftedWhen = shiftedWhen.takeIf { it != LayoutDesign.usualShiftedWhen(this.action) }, shiftedPopups = null)
        return if (LayoutDesign.usualShiftedPopups(new) == popups) new else new.copy(shiftedPopups = popups)
    }

    /** the same place and size, but another function */
    fun withAction(new: KeyAction): DesignKey {
        val newText = new.text
        val isOneCharacter = newText != null && newText.codePointCount(0, newText.length) == 1
        return DesignKey(
            action = new,
            width = width,
            popups = if (action?.text != null && isOneCharacter) popups.filter { it != new.label } else emptyList(),
            type = when {
                newText == null -> if (new.label in keysWithOwnLook) null else KeyType.FUNCTION
                // big, like the other keys of a number pad
                type == KeyType.NUMERIC -> type
                else -> null
            },
            // a text like an e-mail address is written as it is, also after shift
            labelFlags = if (newText != null && !isOneCharacter) Key.LABEL_FLAGS_PRESERVE_CASE else 0,
        )
    }

    companion object {
        /** takes the space the other keys leave, like the space bar */
        const val FILL = -1f
        const val DEFAULT_WIDTH = 0.1f
        const val MIN_WIDTH = 0.03f
        private val keysWithOwnLook = setOf(KeyLabel.SPACE, KeyLabel.ACTION, KeyLabel.SHIFT, KeyLabel.DELETE, KeyLabel.SYMBOL_ALPHA,
            KeyLabel.COMMA, KeyLabel.PERIOD, KeyLabel.ZWNJ)
    }
}

typealias Rows = List<List<DesignKey>>

/** Changes of a layout, all return a new one. */
object LayoutDesign {
    // more would not be loaded, see LayoutUtilsCustom.checkKeys
    const val MAX_ROWS = 8
    const val MAX_KEYS = 20
    const val MAX_POPUPS = 20

    data class Position(val row: Int, val index: Int)

    /** left edge and width, as parts of the keyboard width */
    data class Place(val x: Float, val width: Float)

    /** Where the keys of a row end up. Has to be the same as KeyboardParser.setReasonableWidths */
    fun places(row: List<DesignKey>, defaultWidth: Float = DesignKey.DEFAULT_WIDTH): List<Place> {
        val fixed = row.sumOf { if (it.width == DesignKey.FILL) 0.0 else it.width.toDouble() }.toFloat()
        val fillers = row.count { it.width == DesignKey.FILL }
        val fillWidth = if (fillers == 0 || fixed + fillers * defaultWidth > 1) defaultWidth else (1 - fixed) / fillers
        val total = fixed + fillers * fillWidth
        val scale = if (total > 1.0001f) 1 / total else 1f
        var x = if (total < 0.9999f) (1 - total) / 2 else 0f
        return row.map { key ->
            val width = (if (key.width == DesignKey.FILL) fillWidth else key.width) * scale
            Place(x, width).also { x += width }
        }
    }

    fun key(rows: Rows, at: Position): DesignKey? = rows.getOrNull(at.row)?.getOrNull(at.index)

    fun change(rows: Rows, at: Position, to: (DesignKey) -> DesignKey): Rows =
        rows.mapIndexed { r, row -> if (r != at.row) row else row.mapIndexed { i, key -> if (i == at.index) to(key) else key } }

    fun canAddKey(rows: Rows, row: Int) = (rows.getOrNull(row)?.size ?: 0) < MAX_KEYS

    fun insert(rows: Rows, at: Position, key: DesignKey): Rows = rows.mapIndexed { r, row ->
        if (r != at.row) row else row.toMutableList().apply { add(at.index.coerceIn(0, size), key) }
    }

    fun insertRow(rows: Rows, at: Int, row: List<DesignKey>): Rows = rows.toMutableList().apply { add(at.coerceIn(0, size), row) }

    /** ten characters that are not on the keyboard yet */
    fun newRow(rows: Rows): List<DesignKey> {
        val present = rows.flatten().mapNotNullTo(HashSet()) { it.action?.text }
        val characters = "@#$%&-+()/*\"':;!?_=~[]{}<>^|€£•°©±×÷§¶✓…".map { it.toString() }
        return (characters.filter { it !in present } + characters).take(10).map { DesignKey(KeyAction.ofText(it)) }
    }

    /** a row without keys disappears */
    fun remove(rows: Rows, at: Position): Rows =
        rows.mapIndexed { r, row -> if (r != at.row) row else row.filterIndexed { i, _ -> i != at.index } }.filter { it.isNotEmpty() }

    /** widths as they are after saving, to compare with a saved design */
    fun rounded(rows: Rows): Rows = rows.map { row -> row.map { if (it.width == DesignKey.FILL) it else it.copy(width = rounded(it.width).toFloat()) } }

    private fun rounded(width: Float) = (width * 100000).roundToInt() / 100000.0

    /** moves a row to the gap above the row that is at [gap] now. @return the new layout and where the row is */
    fun moveRow(rows: Rows, from: Int, gap: Int): Pair<Rows, Int> {
        val to = (if (gap > from) gap - 1 else gap).coerceIn(rows.indices)
        return rows.toMutableList().apply { add(to, removeAt(from)) } to to
    }

    fun removeRow(rows: Rows, row: Int): Rows = rows.filterIndexed { r, _ -> r != row }

    fun swap(rows: Rows, a: Position, b: Position): Rows {
        val keyA = key(rows, a) ?: return rows
        val keyB = key(rows, b) ?: return rows
        // the places keep their size, otherwise putting a letter where shift is would move all others
        return change(change(rows, a) { keyB.copy(width = keyA.width) }, b) { keyA.copy(width = keyB.width) }
    }

    /** Where a dragged key goes */
    sealed interface Drop {
        /** before the key at this position, or at the end of the row */
        data class Before(val at: Position) : Drop
        data class Swap(val with: Position) : Drop
        data class NewRow(val row: Int) : Drop
    }

    /** [x] is a part of the width, [y] is in rows. Null if dropping there changes nothing. */
    fun dropAt(rows: Rows, from: Position, x: Float, y: Float, maxRows: Int = MAX_ROWS): Drop? {
        if (y < -0.15f || y > rows.size + 0.15f) {
            val isAlone = rows[from.row].size == 1
            val row = if (y < 0) 0 else rows.size
            if (rows.size >= maxRows && !isAlone || isAlone && from.row == (if (y < 0) 0 else rows.lastIndex)) return null
            return Drop.NewRow(row)
        }
        val r = y.toInt().coerceIn(0, rows.lastIndex)
        val places = places(rows[r])
        val canInsert = r == from.row || canAddKey(rows, r)
        places.forEachIndexed { i, place ->
            if (x >= place.x + place.width) return@forEachIndexed
            val inKey = (x - place.x) / place.width
            val at = Position(r, i)
            val drop = when {
                inKey < 0.25f && canInsert -> Drop.Before(at)
                inKey > 0.75f && canInsert -> Drop.Before(Position(r, i + 1))
                else -> Drop.Swap(at)
            }
            return drop.takeUnless { isSamePlace(it, from) }
        }
        return Drop.Before(Position(r, places.size)).takeUnless { !canInsert || isSamePlace(it, from) }
    }

    private fun isSamePlace(drop: Drop, from: Position) = when (drop) {
        is Drop.Swap -> drop.with == from
        is Drop.Before -> drop.at.row == from.row && (drop.at.index == from.index || drop.at.index == from.index + 1)
        is Drop.NewRow -> false
    }

    /** @return the new layout and where the key is now */
    fun move(rows: Rows, from: Position, to: Drop): Pair<Rows, Position> {
        val key = key(rows, from) ?: return rows to from
        return when (to) {
            is Drop.Swap -> swap(rows, from, to.with) to to.with
            is Drop.Before -> {
                val without = rows.mapIndexed { r, row -> if (r != from.row) row else row.filterIndexed { i, _ -> i != from.index } }
                val index = if (to.at.row == from.row && to.at.index > from.index) to.at.index - 1 else to.at.index
                val new = insert(without, Position(to.at.row, index), key)
                val rowGone = new[from.row].isEmpty()
                new.filter { it.isNotEmpty() } to Position(if (rowGone && from.row < to.at.row) to.at.row - 1 else to.at.row, index)
            }
            is Drop.NewRow -> {
                val new = insertRow(rows.mapIndexed { r, row -> if (r != from.row) row else row.filterIndexed { i, _ -> i != from.index } },
                    to.row, listOf(key))
                val rowGone = rows[from.row].size == 1
                new.filter { it.isNotEmpty() } to Position(if (rowGone && from.row < to.row) to.row - 1 else to.row, 0)
            }
        }
    }

    enum class Direction { LEFT, RIGHT, UP, DOWN }

    /** move by one place, null if that's not possible */
    fun step(rows: Rows, from: Position, direction: Direction, maxRows: Int = MAX_ROWS): Pair<Rows, Position>? {
        val row = rows.getOrNull(from.row) ?: return null
        val place = places(row).getOrNull(from.index) ?: return null
        val to = when (direction) {
            Direction.LEFT -> if (from.index > 0) Drop.Before(Position(from.row, from.index - 1)) else return null
            Direction.RIGHT -> if (from.index < row.lastIndex) Drop.Before(Position(from.row, from.index + 2)) else return null
            Direction.UP, Direction.DOWN -> {
                val newRow = if (direction == Direction.UP) from.row - 1 else from.row + 1
                if (newRow !in rows.indices) {
                    if (row.size == 1 || rows.size >= maxRows) return null
                    Drop.NewRow(newRow.coerceAtLeast(0))
                } else {
                    if (!canAddKey(rows, newRow)) return null
                    val center = place.x + place.width / 2
                    val index = places(rows[newRow]).indexOfFirst { it.x + it.width / 2 >= center }
                    Drop.Before(Position(newRow, if (index < 0) rows[newRow].size else index))
                }
            }
        }
        return move(rows, from, to)
    }

    /** all keys of the row get the same width and use the whole row */
    fun sameWidth(rows: Rows, row: Int): Rows = rows.mapIndexed { r, keys ->
        val gaps = keys.sumOf { if (it.isGap) it.width.coerceAtLeast(0f).toDouble() else 0.0 }.toFloat()
        val width = ((1 - gaps) / keys.count { !it.isGap }.coerceAtLeast(1)).coerceAtLeast(DesignKey.MIN_WIDTH)
        if (r != row) keys else keys.map { if (it.isGap) it else it.copy(width = width) }
    }

    /** Keys without which the keyboard is hard to use. [isLetters] is false for the symbol pages */
    fun missingKeys(rows: Rows, isLetters: Boolean, sections: List<Section> = Sections.current()): List<String> {
        val present = rows.flatten().flatMapTo(HashSet()) { key ->
            listOfNotNull(key.action?.label, key.action?.text) + key.popups
        }
        val codes = rows.flatten().mapNotNullTo(HashSet()) { it.action?.code }
        return buildList {
            if (KeyLabel.SPACE !in present && " " !in present) add(KeyLabel.SPACE)
            if (KeyLabel.DELETE !in present && KeyCode.DELETE !in codes) add(KeyLabel.DELETE)
            if (KeyLabel.ACTION !in present) add(KeyLabel.ACTION)
            if (isLetters && KeyLabel.SHIFT !in present) add(KeyLabel.SHIFT)
            // nothing to open if there is only one section
            if (sections.size > 1 && KeyLabel.SYMBOL_ALPHA !in present && (if (isLetters) KeyLabel.SYMBOL else KeyLabel.ALPHA) !in present) add(KeyLabel.SYMBOL_ALPHA)
        }
    }

    /** same as [missingKeys] for the pages that are not sections */
    fun missingKeys(rows: Rows, page: DesignPage): List<String> {
        val present = rows.flatten().flatMapTo(HashSet()) { key -> listOfNotNull(key.action?.label) + key.popups }
        // both go back to the letters
        if (KeyLabel.SYMBOL_ALPHA in present) present.add(KeyLabel.ALPHA)
        return when (page.type) {
            LayoutType.NUMPAD, LayoutType.NUMPAD_LANDSCAPE -> listOf(KeyLabel.ALPHA, KeyLabel.DELETE, KeyLabel.ACTION)
            LayoutType.DPAD -> listOf(KeyLabel.ALPHA)
            LayoutType.EMOJI_BOTTOM, LayoutType.CLIPBOARD_BOTTOM -> listOf(KeyLabel.ALPHA, KeyLabel.DELETE)
            else -> listOf(KeyLabel.DELETE, KeyLabel.ACTION)
        }.filter { it !in present }
    }

    // ---------------------------------------- number row ----------------------------------------

    /** any row with at least 5 different digits, -1 if there is none */
    fun numberRow(rows: Rows): Int = rows.indexOfFirst { digits(it).size >= 5 }

    /** in their order, as they are written on the keys */
    fun digits(row: List<DesignKey>): List<String> = row.mapNotNull { key ->
        key.action?.text?.takeIf { it.isNotEmpty() && it.codePointCount(0, it.length) == 1 && Character.isDigit(it.codePointAt(0)) }
    }.distinctBy { Character.digit(it.codePointAt(0), 10) }

    fun hasUsualNumberRow(rows: Rows): Boolean = numberRow(rows).let { i ->
        i >= 0 && rows[i].size == 10 && digits(rows[i]).map { Character.digit(it.codePointAt(0), 10) } == listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 0)
    }

    enum class NumberRowMode {
        /** a row like any other, or there is none */
        OWN,
        /** same, but it's still the one of the keyboard without a design, so it follows the setting for local digits */
        USUAL,
        /** only in old designs: like [USUAL], but switched on and off by the setting show_number_row */
        STANDARD,
        /** only in old designs: like [OWN], but switched on and off by the setting show_number_row */
        CUSTOM,
    }

    sealed interface NumberRowChange {
        data object None : NumberRowChange
        data object Add : NumberRowChange
        data class Replace(val row: Int) : NumberRowChange
        data class Remove(val row: Int) : NumberRowChange
    }

    /** what has to be done with the rows of a design file */
    class NumberRowInfo(val rowCount: Int, val row: Int, val digits: List<String>, val mode: NumberRowMode) {
        fun change(show: Boolean): NumberRowChange = when {
            mode == NumberRowMode.OWN -> NumberRowChange.None
            mode == NumberRowMode.USUAL -> if (row >= 0) NumberRowChange.Replace(row) else NumberRowChange.None
            show && row < 0 -> if (rowCount < MAX_ROWS) NumberRowChange.Add else NumberRowChange.None
            show && mode == NumberRowMode.STANDARD -> NumberRowChange.Replace(row)
            !show && row >= 0 && rowCount > 1 -> NumberRowChange.Remove(row)
            else -> NumberRowChange.None
        }

        fun rowCount(show: Boolean) = when (change(show)) {
            is NumberRowChange.Add -> rowCount + 1
            is NumberRowChange.Remove -> rowCount - 1
            else -> rowCount
        }
    }

    fun numberRowInfo(content: String, rows: Rows = read(content)): NumberRowInfo {
        val row = numberRow(rows)
        val mark = content.lineSequence().take(5).firstOrNull { it.startsWith(NUMBER_ROW_MARK) }?.substringAfter(NUMBER_ROW_MARK)?.trim()
        val mode = NumberRowMode.entries.firstOrNull { it.name.lowercase(Locale.ROOT) == mark } ?: when {
            // the digits are a part of this layout, also without number row
            readBase(content)?.startsWith("pcqwerty") == true -> NumberRowMode.OWN
            hasUsualNumberRow(rows) -> NumberRowMode.STANDARD
            else -> NumberRowMode.CUSTOM
        }
        return NumberRowInfo(rows.size, row, if (row < 0) emptyList() else digits(rows[row]), mode)
    }

    fun withNumberRow(rows: Rows, change: NumberRowChange, usual: () -> List<DesignKey>, isLetters: Boolean): Rows = when (change) {
        is NumberRowChange.None -> rows
        is NumberRowChange.Add -> listOf(usual()) + rows
        is NumberRowChange.Replace -> rows.mapIndexed { i, row -> if (i == change.row) usual() else row }
        is NumberRowChange.Remove -> {
            val without = removeRow(rows, change.row)
            val digits = digits(rows[change.row])
            if (!isLetters || without.any { row -> row.any { key -> key.popups.any { it in digits } } }) without
            else without.mapIndexed { r, row ->
                // the digits are still there with a long press, like in other layouts
                val keys = row.filterNot { it.isGap }
                if (r != 0) row else row.map { key ->
                    val digit = digits.getOrNull(keys.indexOfFirst { it === key })
                    if (digit == null || key.isGap) key else key.copy(popups = (listOf(digit) + key.popups).take(MAX_POPUPS))
                }
            }
        }
    }

    // ------------------------------------------ files -------------------------------------------

    private const val NUMBER_ROW_MARK = "// number row: "

    private const val BASE_MARK = "// instead of: "

    /** [base] is the name of the layout that was used before */
    fun write(rows: Rows, base: String, numberRow: NumberRowMode? = null, type: LayoutType = LayoutType.MAIN): String = rows.joinToString(",\n",
        "$WHOLE_KEYBOARD_MARK, made with the keyboard designer\n$BASE_MARK$base\n"
                + (if (numberRow == null) "" else "$NUMBER_ROW_MARK${numberRow.name.lowercase(Locale.ROOT)}\n") + "[\n", "\n]\n"
    ) { row ->
        row.joinToString(",\n", "  [\n", "\n  ]") { "    " + toJson(it, type) }
    }

    fun read(content: String): Rows = LayoutParser.parseJsonString(content, false)
        .map { row -> row.mapNotNull { toDesignKey(it) } }.filter { it.isNotEmpty() }

    fun readBase(content: String): String? =
        content.lineSequence().take(5).firstOrNull { it.startsWith(BASE_MARK) }?.substringAfter(BASE_MARK)?.trim()?.ifEmpty { null }

    fun hasShift(content: String) = runCatching { hasShift(read(content)) }.getOrDefault(true)

    fun hasShift(rows: Rows) = rows.any { row -> row.any { it.action?.label == KeyLabel.SHIFT } }

    private fun toJson(key: DesignKey, type: LayoutType): JsonObject {
        val action = key.action ?: return buildJsonObject {
            put("type", KeyType.PLACEHOLDER.toString())
            putWidth(key)
        }
        val json = toJson(key, action)
        if (key.shifted != null) return buildJsonObject {
            put("$", "shift_state_selector")
            // everything is upper case after shift, but this has to be what was chosen
            val shiftedText = key.shifted.text
            val flags = if (shiftedText != null && StringUtils.toTitleCaseOfKeyLabel(shiftedText, Locale.ROOT) != shiftedText)
                key.labelFlags or Key.LABEL_FLAGS_PRESERVE_CASE else key.labelFlags
            put(when (key.shiftedWhen ?: usualShiftedWhen(action)) {
                ShiftedWhen.ALWAYS -> "shifted"
                ShiftedWhen.PRESSED -> "manualOrLocked"
                ShiftedWhen.ONCE -> "shiftedManual"
            }, toJson(key.copy(labelFlags = flags, popups = key.shiftedPopups ?: usualShiftedPopups(key)), key.shifted))
            put("default", json)
        }
        if (key.variants.isNotEmpty()) return buildJsonObject {
            put("$", "variation_selector")
            put("default", json)
            key.variants.forEach { (field, variant) -> variant.action?.let { put(field.id, toJson(variant.copy(width = key.width), it)) } }
        }
        // like in emoji_bottom_row.json, the key does nothing without a dictionary for emojis
        if (type == LayoutType.EMOJI_BOTTOM && action.label == KeyLabel.EMOJI_SEARCH) return buildJsonObject {
            put("$", "keyboard_state_selector")
            put("emojiSearchAvailable", json)
        }
        val hasFieldComma = type in listOf(LayoutType.MAIN, LayoutType.SYMBOLS, LayoutType.MORE_SYMBOLS, LayoutType.SECTION, LayoutType.DPAD)
        if (action.label == KeyLabel.COMMA && hasFieldComma) return buildJsonObject {
            // like in functional_keys.json
            put("$", "variation_selector")
            put("default", json)
            put("email", toJson(key.copy(groupId = KeyData.GROUP_COMMA, type = KeyType.FUNCTION), KeyAction("@")))
            put("uri", toJson(key.copy(groupId = KeyData.GROUP_COMMA, type = KeyType.FUNCTION), KeyAction("/")))
        }
        return json
    }

    fun usualShiftedWhen(action: KeyAction?) =
        if (action?.text?.let { it.isNotEmpty() && Character.isLetter(it.codePointAt(0)) } == true) ShiftedWhen.ALWAYS
        else ShiftedWhen.PRESSED

    /** a key that is on the held list and with shift changes places */
    fun usualShiftedPopups(key: DesignKey) =
        if (key.action == null || key.shifted == null) key.popups
        else key.popups.map { if (it == key.shifted.spec) key.action.spec else it }

    private fun toJson(key: DesignKey, action: KeyAction) = buildJsonObject {
        put("label", action.label)
        if (action.code != KeyCode.UNSPECIFIED) put("code", action.code)
        if (key.type != null) put("type", key.type.toString())
        if (key.groupId != KeyData.GROUP_DEFAULT) put("groupId", key.groupId)
        putWidth(key)
        if (key.labelFlags != 0) put("labelFlags", key.labelFlags)
        if (key.popups.isNotEmpty()) putJsonObject("popup") {
            putJsonArray("relevant") { (fittingOptions(key) + key.popups).forEach { popup -> addJsonObject { put("label", popup) } } }
        }
    }

    /** they can be for a certain number of held keys, which the user may have changed */
    private fun fittingOptions(key: DesignKey) = key.popupOptions.filter {
        if (it == Key.POPUP_KEYS_NO_PANEL_AUTO_POPUP_KEY) key.popups.size == 1
        else it.substringAfterLast('!').toIntOrNull().let { count -> count == null || count == key.popups.size }
    }

    private fun JsonObjectBuilder.putWidth(key: DesignKey) {
        if (key.width == DesignKey.FILL) put("width", -1)
        else put("width", JsonPrimitive(rounded(key.width)))
    }

    private fun toDesignKey(data: AbstractKeyData?): DesignKey? = when (data) {
        is ShiftStateSelector -> toDesignKey(data.default ?: data.unshifted)?.let {
            val shiftedWhen = if (data.shifted != null) ShiftedWhen.ALWAYS else if (data.manualOrLocked != null) ShiftedWhen.PRESSED else ShiftedWhen.ONCE
            it.withShifted(toDesignKey(data.shifted ?: data.manualOrLocked ?: data.shiftedManual), shiftedWhen)
        }
        is CaseSelector -> toDesignKey(data.lower)?.withShifted(toDesignKey(data.upper), ShiftedWhen.ALWAYS)
        is VariationSelector -> toDesignKey(data.default ?: data.normal)?.let { key ->
            key.copy(variants = variants(key, mapOf(FieldVariant.DATE to toDesignKey(data.date), FieldVariant.TIME to toDesignKey(data.time),
                FieldVariant.DATETIME to toDesignKey(data.datetime))))
        }
        is KeyboardStateSelector -> toDesignKey(data.emojiSearchAvailable)
        is KeyData -> toDesignKey(data, data.width, rawPopups(data.popup)).copy(popupOptions = popupOptions(data.popup))
        else -> null
    }

    private fun DesignKey.withShifted(other: DesignKey?, shiftedWhen: ShiftedWhen) = withShifted(other?.action, shiftedWhen, other?.popups.orEmpty())

    fun toDesignKey(data: KeyData, width: Float, popups: List<String>): DesignKey {
        val newWidth = if (width == 0f) DesignKey.DEFAULT_WIDTH else width
        if (data.type == KeyType.PLACEHOLDER) return DesignKey(null, newWidth)
        val action = when {
            data is MultiTextKeyData -> KeyAction.ofText(String(data.codePoints, 0, data.codePoints.size), data.label)
            data.label in labelsWithCode || data.code == KeyCode.UNSPECIFIED -> KeyAction(data.label)
            data.code == 32 -> KeyAction(KeyLabel.SPACE)
            data.code > 32 && !data.label.startsWith("!") -> KeyAction.ofText(StringUtils.newSingleCodePointString(data.code), data.label)
            else -> KeyAction(data.label.ifEmpty { "?" }, data.code)
        }
        return DesignKey(action, newWidth, popups = popups, type = data.type, groupId = data.groupId, labelFlags = data.labelFlags)
    }

    /** those of [all] that are not the same as [key] */
    fun variants(key: DesignKey, all: Map<FieldVariant, DesignKey?>): Map<FieldVariant, DesignKey> = buildMap {
        all.forEach { (field, variant) ->
            if (variant?.action != null && variant.copy(width = key.width) != key.copy(variants = emptyMap()))
                put(field, variant.copy(width = DesignKey.DEFAULT_WIDTH))
        }
    }

    /** what the layout defines for a long press */
    fun rawPopups(popups: PopupSet<out AbstractKeyData>): List<String> =
        // things like !fixedColumnOrder!3 would not fit to other keys
        allPopups(popups).filterNot { it.isEmpty() || it.matches(popupOption) }.distinct()

    fun popupOptions(popups: PopupSet<out AbstractKeyData>): List<String> = allPopups(popups).filter { it.matches(popupOption) }

    private fun allPopups(popups: PopupSet<out AbstractKeyData>): List<String> =
        if (popups is SimplePopups) popups.popupKeys.orEmpty().toList()
            else (listOfNotNull(popups.main) + popups.relevant.orEmpty()).mapNotNull { toDesignKey(it)?.action?.spec }

    private val popupOption = "![a-zA-Z]+!\\d*".toRegex()
    private val labelsWithCode = setOf(KeyLabel.SHIFT, KeyLabel.DELETE, KeyLabel.SPACE, KeyLabel.ACTION, KeyLabel.SYMBOL_ALPHA)

    fun isSameWidth(a: Float, b: Float) = abs(a - b) < 0.0005f
}
