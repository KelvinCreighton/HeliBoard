// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.designer

import androidx.annotation.StringRes
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.toolbarKeyStrings

private fun label(key: ToolbarKey) = toolbarKeyStrings[key]!!
private fun function(label: String, width: Float) = DesignKey(KeyAction("a"), width).withAction(KeyAction(label))
private fun row(vararg labels: String) = labels.map { function(it, 1f / labels.size) }
private val arrows = arrayOf(label(ToolbarKey.LEFT), label(ToolbarKey.UP), label(ToolbarKey.DOWN), label(ToolbarKey.RIGHT))
private fun Rows.labels() = flatten().mapNotNullTo(HashSet()) { it.action?.label }

/** What is often wanted, added with one tap where it usually is. To add one: a line here, and what it does in [isIn] and [addTo]. */
enum class QuickAdd(@StringRes val title: Int) {
    /** the row depends on the language, so it's added by the designer */
    NUMBER_ROW(R.string.designer_quick_number_row),
    ARROWS(R.string.designer_quick_arrows),
    EDITING(R.string.designer_quick_editing),
    EMOJI(R.string.designer_quick_emoji),
    LANGUAGE(R.string.designer_quick_language);

    fun isIn(rows: Rows): Boolean = when (this) {
        NUMBER_ROW -> LayoutDesign.numberRow(rows) >= 0
        ARROWS -> rows.labels().containsAll(arrows.toList())
        EDITING -> rows.labels().containsAll(listOf(label(ToolbarKey.COPY), label(ToolbarKey.PASTE)))
        EMOJI -> label(ToolbarKey.EMOJI) in rows.labels()
        LANGUAGE -> KeyLabel.LANGUAGE_SWITCH in rows.labels()
    }

    /** null if there is no space. [numberRow] is that of the language */
    fun addTo(rows: Rows, numberRow: () -> List<DesignKey>): Rows? = when (this) {
        NUMBER_ROW -> addRow(rows, 0, numberRow())
        ARROWS -> addRow(rows, rows.size, row(*arrows))
        EDITING -> addRow(rows, 0, row(*listOf(ToolbarKey.SELECT_ALL, ToolbarKey.CUT, ToolbarKey.COPY, ToolbarKey.PASTE, ToolbarKey.UNDO, ToolbarKey.REDO)
            .map(::label).toTypedArray()))
        EMOJI -> addKey(rows, label(ToolbarKey.EMOJI))
        LANGUAGE -> addKey(rows, KeyLabel.LANGUAGE_SWITCH)
    }

    private fun addRow(rows: Rows, at: Int, row: List<DesignKey>) = if (rows.size < LayoutDesign.MAX_ROWS) LayoutDesign.insertRow(rows, at, row) else null

    /** left of the space bar, which gives the space for it */
    private fun addKey(rows: Rows, label: String): Rows? {
        val r = rows.indexOfFirst(::hasSpace).takeIf { it >= 0 } ?: rows.lastIndex
        if (!LayoutDesign.canAddKey(rows, r)) return null
        val at = rows[r].indexOfFirst(::isSpace).coerceAtLeast(0)
        val key = function(label, DesignKey.DEFAULT_WIDTH)
        val new = LayoutDesign.insert(rows, LayoutDesign.Position(r, at), key)
        return LayoutDesign.change(new, LayoutDesign.Position(r, at + 1)) {
            if (isSpace(it) && it.width - key.width >= 2 * DesignKey.DEFAULT_WIDTH) it.copy(width = it.width - key.width) else it
        }
    }
}

private fun isSpace(key: DesignKey) = key.action?.label == KeyLabel.SPACE || key.action?.text == " "
private fun hasSpace(row: List<DesignKey>) = row.any(::isSpace)

/** Whole keyboards to start from, made from the standard keyboard of the language */
enum class ReadyMade(@StringRes val title: Int, @StringRes val about: Int) {
    STANDARD(R.string.designer_ready_standard, R.string.designer_ready_standard_about),
    ARROWS(R.string.designer_ready_arrows, R.string.designer_ready_arrows_about),
    PROGRAMMING(R.string.designer_ready_programming, R.string.designer_ready_programming_about),
    SIMPLE(R.string.designer_ready_simple, R.string.designer_ready_simple_about);

    fun make(standard: Rows): Rows = when (this) {
        STANDARD -> standard
        ARROWS -> standard + listOf(row(*arrows))
        PROGRAMMING -> listOf("{}[]()<>=/".map { DesignKey(KeyAction.ofText(it.toString())) }) + standard +
            listOf(row(KeyLabel.ESCAPE, KeyLabel.TAB, KeyLabel.CTRL, KeyLabel.ALT, *arrows))
        SIMPLE -> standard.filterIndexed { i, _ -> i != LayoutDesign.numberRow(standard) }.map { row ->
            row.map { if (LanguageCopy.isLetter(it)) it.copy(popups = emptyList(), shiftedPopups = null) else it }
        }
    }.take(LayoutDesign.MAX_ROWS)
}

/**
 * Brings what the user added in one language to another one, which keeps its own letters: rows without letters are the same afterwards,
 * and special keys that were added next to letters are added there too. What is still the standard stays that of the language,
 * like local digits.
 */
object LanguageCopy {
    fun isLetter(key: DesignKey): Boolean {
        val text = key.action?.text ?: return false
        if (text.isEmpty() || text.codePointCount(0, text.length) != 1) return false
        val char = text.codePointAt(0)
        // vowel signs are not letters, but letter rows of some languages are full of them
        return Character.isLetter(char) || Character.getType(char).toByte() in listOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK)
    }

    private fun isLetterRow(row: List<DesignKey>) = row.count(::isLetter) * 2 > row.size

    /** null if there are too many rows, or one has no letters */
    fun copy(from: Rows, fromStandard: Rows, to: Rows, toStandard: Rows): Rows? {
        val untouched = LayoutDesign.rounded(fromStandard)
        val letters = to.filter(::isLetterRow)
        if (letters.isEmpty() || from.none(::isLetterRow)) return null
        // the rows before, between and after those with letters
        val others = mutableListOf(mutableListOf<List<DesignKey>>())
        // for each row with letters, what was added before and after them
        val added = mutableListOf<Pair<List<DesignKey>, List<DesignKey>>>()
        val usual = fromStandard.flatten().mapNotNullTo(HashSet()) { it.action }
        from.forEach { row ->
            if (!isLetterRow(row)) { others.last().add(ownRow(row, untouched, toStandard)); return@forEach }
            others.add(mutableListOf())
            val first = row.indexOfFirst(::isLetter)
            val (before, after) = row.withIndex().filter { (_, key) -> key.action != null && !isLetter(key) && key.action !in usual }.partition { it.index < first }
            added.add(before.map { it.value } to after.map { it.value })
        }
        val present = (letters + others.flatten()).flatten().mapNotNullTo(HashSet()) { it.action }
        val newLetters = letters.mapIndexed { i, row ->
            // a language with fewer rows gets those of the others in its last
            val new = if (i < letters.lastIndex) listOfNotNull(added.getOrNull(i)) else added.drop(i)
            new.fold(row) { old, (before, after) ->
                (before.filter { present.add(it.action!!) } + old + after.filter { present.add(it.action!!) }).takeIf { it.size <= LayoutDesign.MAX_KEYS } ?: old
            }
        }
        // what is below the last letters stays below them, no matter how many rows of letters there are
        val between = others.subList(1, others.lastIndex)
        val rows = buildList {
            addAll(others.first())
            newLetters.forEachIndexed { i, row ->
                if (i > 0 && i == newLetters.lastIndex) between.drop(i - 1).forEach { addAll(it) }
                else if (i > 0) addAll(between.getOrNull(i - 1).orEmpty())
                add(row)
            }
            if (newLetters.size == 1) between.forEach { addAll(it) }
            addAll(others.last())
        }
        return rows.takeIf { it.size <= LayoutDesign.MAX_ROWS }
    }

    private fun ownRow(row: List<DesignKey>, untouched: Rows, toStandard: Rows): List<DesignKey> = when {
        LayoutDesign.rounded(listOf(row)).first() !in untouched -> row
        hasSpace(row) -> toStandard.firstOrNull(::hasSpace)
        LayoutDesign.digits(row).size >= 5 -> toStandard.getOrNull(LayoutDesign.numberRow(toStandard))
        else -> null
    } ?: row
}
