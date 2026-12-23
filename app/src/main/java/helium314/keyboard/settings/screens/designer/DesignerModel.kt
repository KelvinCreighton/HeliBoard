// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import android.content.Context
import android.view.inputmethod.InputMethodSubtype
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import helium314.keyboard.latin.designer.DesignPage
import helium314.keyboard.latin.designer.DesignStore
import helium314.keyboard.latin.designer.LayoutDesign
import helium314.keyboard.latin.designer.LayoutDesign.Position
import helium314.keyboard.latin.designer.Rows
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs

/** One page while it is edited */
data class PageEdit(
    val saved: Rows,
    val rows: Rows = saved,
    val selected: Position? = null,
    val undo: List<Rows> = emptyList(),
    val redo: List<Rows> = emptyList(),
    /** changes with the same name are undone together, like those while a slider moves */
    val lastChange: String? = null,
    val isDesigned: Boolean = false,
) {
    val isChanged get() = rows != saved
}

/** The unsaved state of the keyboard designer, survives rotating the phone */
class DesignerModel : ViewModel() {
    var languages: List<InputMethodSubtype> by mutableStateOf(emptyList())
        private set
    var language by mutableStateOf(0)
    var page by mutableStateOf(DesignPage.LETTERS)
    private val edits = mutableStateMapOf<Pair<String, DesignPage>, PageEdit>()

    fun start(context: Context) {
        if (languages.isNotEmpty()) return
        languages = SubtypeSettings.getEnabledSubtypes(true).distinctBy { it.toSettingsSubtype() }
        val selected = SubtypeSettings.getSelectedSubtype(context.prefs()).toSettingsSubtype()
        language = languages.indexOfFirst { it.toSettingsSubtype() == selected }.coerceAtLeast(0)
    }

    val subtype get() = languages[language]

    /** languages without their own symbols share them */
    fun isShared(page: DesignPage = this.page) = page != DesignPage.LETTERS && subtype.toSettingsSubtype().layoutName(page.type) == null

    private fun key(page: DesignPage) = (if (isShared(page)) "" else language.toString()) to page

    fun edit(context: Context): PageEdit = edits[key(page)] ?: load(context, page)

    private fun load(context: Context, page: DesignPage) =
        PageEdit(DesignStore.load(context, subtype, page), isDesigned = DesignStore.isDesigned(context, subtype, page))
            .also { edits[key(page)] = it }

    private fun update(change: (PageEdit) -> PageEdit) {
        edits[key(page)]?.let { edits[key(page)] = change(it) }
    }

    fun select(position: Position?) = update { it.copy(selected = position, lastChange = null) }

    fun change(rows: Rows, selected: Position? = edits[key(page)]?.selected, name: String? = null) = update {
        if (rows == it.rows) return@update it.copy(selected = selected)
        val undo = if (name != null && name == it.lastChange) it.undo else (it.undo + listOf(it.rows)).takeLast(100)
        it.copy(rows = rows, undo = undo, redo = emptyList(), lastChange = name,
            selected = selected?.takeIf { s -> LayoutDesign.key(rows, s) != null })
    }

    fun showNumberRow(context: Context, show: Boolean) {
        val rows = edits[key(page)]?.rows ?: return
        val row = LayoutDesign.numberRow(rows)
        val change = if (show) LayoutDesign.NumberRowChange.Add else LayoutDesign.NumberRowChange.Remove(row)
        if (show != (row >= 0))
            change(LayoutDesign.withNumberRow(rows, change, { DesignStore.usualNumberRow(context, subtype, page) }, page == DesignPage.LETTERS), null)
    }

    fun undo() = update {
        val rows = it.undo.lastOrNull() ?: return@update it
        it.copy(rows = rows, undo = it.undo.dropLast(1), redo = it.redo + listOf(it.rows), selected = null, lastChange = null)
    }

    fun redo() = update {
        val rows = it.redo.lastOrNull() ?: return@update it
        it.copy(rows = rows, redo = it.redo.dropLast(1), undo = it.undo + listOf(it.rows), selected = null, lastChange = null)
    }

    val hasChanges get() = edits.values.any { it.isChanged }

    /** saves all changed pages */
    fun save(context: Context) {
        val shownLanguage = language
        try {
            // the letters last: they can change the setting for the number row, which the other pages follow
            edits.filterValues { it.isChanged }.toList().sortedByDescending { it.first.second }.forEach { (key, edit) ->
                if (key.first.isNotEmpty()) language = key.first.toInt()
                setSubtype(DesignStore.save(context, subtype, key.second, edit.rows))
                edits[key] = edit.copy(saved = edit.rows, isDesigned = true, lastChange = null)
            }
        } finally {
            language = shownLanguage
        }
        forgetUnchanged()
    }

    fun reset(context: Context) {
        setSubtype(DesignStore.reset(context, subtype, page))
        edits.remove(key(page))
        forgetUnchanged()
    }

    private fun setSubtype(new: InputMethodSubtype) {
        languages = languages.mapIndexed { i, old -> if (i == language) new else old }
    }

    // languages can use the same layout
    private fun forgetUnchanged() {
        val current = key(page)
        edits.keys.toList().forEach { if (it != current && edits[it]?.isChanged == false) edits.remove(it) }
    }
}
