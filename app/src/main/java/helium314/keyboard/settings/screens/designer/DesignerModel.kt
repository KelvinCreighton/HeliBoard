// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import android.content.Context
import android.view.inputmethod.InputMethodSubtype
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
import helium314.keyboard.latin.designer.DesignKey
import helium314.keyboard.latin.designer.DesignPage
import helium314.keyboard.latin.designer.DesignStore
import helium314.keyboard.latin.designer.DesignVersion
import helium314.keyboard.latin.designer.KeyAction
import helium314.keyboard.latin.designer.LanguageCopy
import helium314.keyboard.latin.designer.LayoutDesign
import helium314.keyboard.latin.designer.LayoutDesign.Position
import helium314.keyboard.latin.designer.QuickAdd
import helium314.keyboard.latin.designer.Rows
import helium314.keyboard.latin.designer.Section
import helium314.keyboard.latin.designer.Sections
import helium314.keyboard.latin.designer.ToolbarButton
import helium314.keyboard.latin.designer.ToolbarDesign
import helium314.keyboard.latin.designer.Toolbars
import helium314.keyboard.latin.profiles.Profiles
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs

/** One page while it is edited */
data class PageEdit(
    val saved: Rows,
    val rows: Rows = saved,
    /** when the designer was opened */
    val atStart: Rows = saved,
    val selected: Position? = null,
    val undo: List<Rows> = emptyList(),
    val redo: List<Rows> = emptyList(),
    /** changes with the same name are undone together, like those while a slider moves */
    val lastChange: String? = null,
    val isDesigned: Boolean = false,
    val canReset: Boolean = false,
) {
    val isChanged get() = rows != saved
}

/** Both toolbars while they are edited, they are the same for all pages. [selected] is in the one that is shown. */
data class ToolbarEdit(
    val saved: Toolbars,
    val toolbars: Toolbars = saved,
    val isClipboard: Boolean = false,
    val selected: Int? = null,
    val undo: List<Toolbars> = emptyList(),
    val redo: List<Toolbars> = emptyList(),
) {
    val buttons get() = toolbars.get(isClipboard)
    val isChanged get() = toolbars != saved

    /** for undo and redo: shows the toolbar that is changed by it */
    fun goTo(new: Toolbars, undo: List<Toolbars>, redo: List<Toolbars>) = copy(
        toolbars = new, undo = undo, redo = redo, selected = null,
        isClipboard = if (new.get(isClipboard) == buttons) !isClipboard else isClipboard
    )
}

/** What the keyboard designer shows, survives rotating the phone. The screen calls [save] shortly after each change. */
class DesignerModel : ViewModel() {
    var languages: List<InputMethodSubtype> by mutableStateOf(emptyList())
        private set
    var language by mutableStateOf(0)
    var page by mutableStateOf(DesignPage.LETTERS)
    var sections: List<Section> by mutableStateOf(Sections.standard)
        private set
    private val edits = mutableStateMapOf<Pair<String, DesignPage>, PageEdit>()

    var toolbar by mutableStateOf(ToolbarEdit(Toolbars(emptyList(), emptyList())))
        private set
    /** whether the toolbars are shown instead of the keys. Undo and redo are for what is shown. */
    var isToolbarShown by mutableStateOf(false)
        private set
    private var profile = ""

    fun start(context: Context) {
        profile = Profiles.currentId
        // can be changed by other settings while this is not shown
        if (!toolbar.isChanged) toolbar = ToolbarEdit(ToolbarDesign.load(context.prefs()), isClipboard = toolbar.isClipboard)
        if (languages.isNotEmpty()) return
        sections = Sections.read(context.prefs())
        languages = SubtypeSettings.getEnabledSubtypes(true).distinctBy { it.toSettingsSubtype() }
        val selected = SubtypeSettings.getSelectedSubtype(context.prefs()).toSettingsSubtype()
        language = languages.indexOfFirst { it.toSettingsSubtype() == selected }.coerceAtLeast(0)
    }

    val subtype get() = languages[language]

    /** languages without their own symbols share them */
    fun isShared(page: DesignPage = this.page) = page.isOwn || page != DesignPage.LETTERS && subtype.toSettingsSubtype().layoutName(page.type) == null

    private fun key(page: DesignPage) = (if (isShared(page)) "" else language.toString()) to page

    fun edit(context: Context): PageEdit = edits[key(page)] ?: load(context, page)

    private fun load(context: Context, page: DesignPage) =
        PageEdit(DesignStore.load(context, subtype, page), isDesigned = DesignStore.isDesigned(context, subtype, page),
            canReset = DesignStore.canReset(context, subtype, page))
            .also { edits[key(page)] = it }

    private fun update(change: (PageEdit) -> PageEdit) {
        edits[key(page)]?.let { edits[key(page)] = change(it) }
    }

    /** switches between the keys and the toolbars, with nothing selected */
    fun showToolbars(show: Boolean) = if (show) selectButton(null) else select(null)

    fun select(position: Position?) {
        isToolbarShown = false
        toolbar = toolbar.copy(selected = null)
        update { it.copy(selected = position, lastChange = null) }
    }

    fun selectButton(index: Int?) {
        update { it.copy(selected = null, lastChange = null) }
        isToolbarShown = true
        toolbar = toolbar.copy(selected = index)
    }

    fun changeToolbar(buttons: List<ToolbarButton>, selected: Int?) {
        selectButton(selected)
        if (buttons != toolbar.buttons) changeToolbars(toolbar.toolbars.with(toolbar.isClipboard, buttons))
    }

    private fun changeToolbars(new: Toolbars) {
        toolbar = toolbar.run { copy(toolbars = new, undo = (undo + toolbars).takeLast(100), redo = emptyList()) }
    }

    /** the toolbar that is shown, as it is for new users */
    fun resetToolbar(context: Context) {
        selectButton(null)
        val new = toolbar.toolbars.reset(context.prefs(), toolbar.isClipboard)
        if (new == toolbar.toolbars) return
        ToolbarDesign.keepVersion(context, toolbar.isClipboard, toolbar.buttons)
        changeToolbars(new)
    }

    fun canResetToolbar(context: Context) = toolbar.toolbars.reset(context.prefs(), toolbar.isClipboard) != toolbar.toolbars

    fun showToolbar(isClipboard: Boolean) {
        isToolbarShown = true
        toolbar = toolbar.copy(isClipboard = isClipboard, selected = null)
    }

    fun change(rows: Rows, selected: Position? = edits[key(page)]?.selected, name: String? = null) {
        isToolbarShown = false
        toolbar = toolbar.copy(selected = null)
        changeRows(rows, selected, name)
    }

    private fun changeRows(rows: Rows, selected: Position?, name: String?) = update {
        if (rows == it.rows) return@update it.copy(selected = selected)
        val undo = if (name != null && name == it.lastChange) it.undo else (it.undo + listOf(it.rows)).takeLast(100)
        it.copy(rows = rows, undo = undo, redo = emptyList(), lastChange = name,
            selected = selected?.takeIf { s -> LayoutDesign.key(rows, s) != null })
    }

    /** The new row has keys the section doesn't have yet, to be changed by the user. On top of the letters it's the number row if that's missing. */
    fun addRow(context: Context, onTop: Boolean) {
        val rows = edits[key(page)]?.rows ?: return
        if (rows.size >= page.maxRows) return
        val row = if (onTop && page == DesignPage.LETTERS && LayoutDesign.numberRow(rows) < 0) DesignStore.usualNumberRow(context, subtype, page)
            else LayoutDesign.newRow(rows).map { if (page.isNumbers) it.copy(type = KeyType.NUMERIC) else it }
        change(LayoutDesign.insertRow(rows, if (onTop) 0 else rows.size, row), null)
    }

    fun removeRow(row: Int) {
        val rows = edits[key(page)]?.rows ?: return
        if (rows.size > 1) change(LayoutDesign.removeRow(rows, row), null)
    }

    /** [gap] is the row it's put above */
    fun moveRow(row: Int, gap: Int, select: Boolean) {
        val edit = edits[key(page)] ?: return
        val (new, at) = LayoutDesign.moveRow(edit.rows, row, gap)
        change(new, if (select) edit.selected?.copy(row = at) else null)
    }

    /** puts the same row below, and selects the key there */
    fun copyRow(row: Int) {
        val edit = edits[key(page)] ?: return
        if (edit.rows.size < page.maxRows) change(LayoutDesign.insertRow(edit.rows, row + 1, edit.rows[row]), edit.selected?.copy(row = row + 1))
    }

    /** false if there is no space */
    fun quickAdd(context: Context, what: QuickAdd): Boolean {
        val rows = what.addTo(edit(context).rows) { DesignStore.usualNumberRow(context, subtype, page) } ?: return false
        change(rows, null)
        return true
    }

    /** What is there now becomes an earlier version, and this can be undone */
    fun useReadyMade(context: Context, new: Rows) {
        DesignStore.keepVersion(context, subtype, page, edit(context).rows)
        change(new, null)
    }

    /** see [LanguageCopy]. @return the languages for which it's not possible */
    fun copyToLanguages(context: Context, targets: List<Int>): List<Int> {
        save(context)
        val from = language
        page = DesignPage.LETTERS
        val rows = edit(context).rows
        val standard = DesignStore.loadStandard(context, subtype)
        val failed = mutableListOf<Int>()
        try {
            targets.filter { it != from }.forEach { target ->
                language = target
                val old = edit(context).rows
                val new = LanguageCopy.copy(rows, standard, old, DesignStore.loadStandard(context, subtype))
                if (new == null) { failed.add(target); return@forEach }
                if (LayoutDesign.rounded(new) == LayoutDesign.rounded(old)) return@forEach
                DesignStore.keepVersion(context, subtype, page, old)
                change(new, null)
            }
        } finally {
            language = from
        }
        save(context)
        return failed
    }

    // ---------------------------- sections, these changes are used immediately ----------------------------

    fun addSection(context: Context, name: String) {
        page = DesignStore.addSection(context, subtype, name)
        onSectionsChanged(context)
    }

    fun restoreSection(context: Context, id: Int) {
        page = DesignPage(id)
        DesignStore.restoreSection(context, page)
        onSectionsChanged(context)
    }

    fun renameSection(context: Context, name: String) {
        DesignStore.renameSection(context, page, name)
        onSectionsChanged(context)
    }

    fun removeSection(context: Context) {
        val removed = page
        page = DesignPage(sections.last { it.id < removed.section }.id)
        DesignStore.removeSection(context, removed)
        edits.keys.filter { it.second == removed }.forEach { edits.remove(it) }
        onSectionsChanged(context)
    }

    /** keys that open other sections appear or disappear */
    private fun onSectionsChanged(context: Context) {
        sections = Sections.read(context.prefs())
        edits.toMap().forEach { (key, edit) ->
            if (!edit.isChanged) { edits.remove(key); return@forEach }
            fun Rows.alive() = Sections.withoutDeadKeys(this, key.second.sectionId, sections)
            edits[key] = edit.copy(saved = edit.saved.alive(), rows = edit.rows.alive(), selected = null,
                undo = edit.undo.map { it.alive() }, redo = edit.redo.map { it.alive() }, lastChange = null)
        }
    }

    /** whether there is a key on another section that opens this one */
    fun canBeOpened(context: Context): Boolean = page == DesignPage.LETTERS || page.isOther || sections.any { other ->
        val from = DesignPage(other.id)
        from != page && (edits[key(from)] ?: load(context, from)).rows.any { row -> row.any { key ->
            (listOfNotNull(key.action?.label, key.shifted?.label) + key.popups + key.shiftedPopups.orEmpty())
                .any { Sections.opens(it, other.id, page.section, sections) }
        } }
    }

    /** puts a key that opens this section next to the ?123 key, and shows it. False if there is no space */
    fun addKeyToMain(context: Context): Boolean {
        val label = when (page) {
            DesignPage.SYMBOLS -> KeyLabel.SYMBOL
            else -> Sections.label(page.section)
        }
        val rows = (edits[key(DesignPage.LETTERS)] ?: load(context, DesignPage.LETTERS)).rows
        val switchRow = rows.indexOfFirst { row -> row.any { it.action?.label == KeyLabel.SYMBOL_ALPHA } }
        val at = if (switchRow >= 0 && LayoutDesign.canAddKey(rows, switchRow))
                Position(switchRow, rows[switchRow].indexOfFirst { it.action?.label == KeyLabel.SYMBOL_ALPHA } + 1)
            else Position(rows.indices.lastOrNull { LayoutDesign.canAddKey(rows, it) } ?: return false, 0)
        page = DesignPage.LETTERS
        change(LayoutDesign.insert(rows, at, DesignKey(KeyAction("a")).withAction(KeyAction(label))), at)
        return true
    }

    // ---------------------------- earlier versions of the page or toolbar that is shown ----------------------------

    fun versions(context: Context): List<DesignVersion> =
        if (isToolbarShown) ToolbarDesign.versions(context, toolbar.isClipboard) else DesignStore.versions(context, subtype, page)

    /** What is there now becomes an earlier version too, and this can be undone. False if it can't be used. */
    fun useVersion(context: Context, version: DesignVersion): Boolean {
        if (isToolbarShown) {
            val buttons = ToolbarDesign.readVersion(context.prefs(), version, toolbar.isClipboard)
            ToolbarDesign.keepVersion(context, toolbar.isClipboard, toolbar.buttons)
            changeToolbar(buttons, null)
            return true
        }
        val rows = DesignStore.readVersion(version, page) ?: return false
        DesignStore.keepVersion(context, subtype, page, edit(context).rows)
        change(rows, null)
        return true
    }

    private val pageEdit get() = edits[key(page)]
    val canUndo get() = if (isToolbarShown) toolbar.undo.isNotEmpty() else pageEdit?.undo?.isNotEmpty() == true
    val canRedo get() = if (isToolbarShown) toolbar.redo.isNotEmpty() else pageEdit?.redo?.isNotEmpty() == true

    fun undo() {
        if (!canUndo) return
        if (!isToolbarShown) return undoPage()
        toolbar = toolbar.run { goTo(undo.last(), undo.dropLast(1), redo + toolbars) }
    }

    fun redo() {
        if (!canRedo) return
        if (!isToolbarShown) return redoPage()
        toolbar = toolbar.run { goTo(redo.last(), undo + toolbars, redo.dropLast(1)) }
    }

    private fun undoPage() = update {
        val rows = it.undo.lastOrNull() ?: return@update it
        it.copy(rows = rows, undo = it.undo.dropLast(1), redo = it.redo + listOf(it.rows), selected = null, lastChange = null)
    }

    private fun redoPage() = update {
        val rows = it.redo.lastOrNull() ?: return@update it
        it.copy(rows = rows, redo = it.redo.dropLast(1), undo = it.undo + listOf(it.rows), selected = null, lastChange = null)
    }

    val hasChanges get() = toolbar.isChanged || edits.values.any { it.isChanged }

    /** saves all changed pages and the toolbars. What is selected and what can be undone stays. */
    fun save(context: Context) {
        if (profile != Profiles.currentId) return // was just switched, the changes are not for the new one
        if (toolbar.isChanged) {
            ToolbarDesign.onChanged(context, toolbar.saved, toolbar.toolbars)
            ToolbarDesign.save(context.prefs(), toolbar.toolbars)
            toolbar = toolbar.copy(saved = toolbar.toolbars)
            KeyboardSwitcher.getInstance().setThemeNeedsReload()
        }
        val shownLanguage = language
        try {
            // the letters last: they can change the setting for the number row, which the other pages follow
            edits.filterValues { it.isChanged }.toList().sortedByDescending { it.first.second.section }.forEach { (key, edit) ->
                if (key.first.isNotEmpty()) language = key.first.toInt()
                setSubtype(DesignStore.save(context, subtype, key.second, edit.rows, edit.saved))
                edits[key] = edit.copy(saved = edit.rows, isDesigned = true, canReset = !key.second.isOwn)
                forgetOtherLanguages(key)
            }
        } finally {
            language = shownLanguage
        }
    }

    fun reset(context: Context) {
        DesignStore.keepVersion(context, subtype, page, edit(context).rows)
        val old = key(page)
        setSubtype(DesignStore.reset(context, subtype, page))
        edits.remove(old)
        forgetOtherLanguages(old)
    }

    private fun setSubtype(new: InputMethodSubtype) {
        languages = languages.mapIndexed { i, old -> if (i == language) new else old }
    }

    // languages can use the same layout
    private fun forgetOtherLanguages(changed: Pair<String, DesignPage>) {
        edits.keys.toList().forEach { if (it != changed && it.second == changed.second && edits[it]?.isChanged == false) edits.remove(it) }
    }
}
