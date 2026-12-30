// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard

import androidx.core.content.edit
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardId
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.KeyboardState
import helium314.keyboard.keyboard.internal.ShiftMode
import helium314.keyboard.keyboard.internal.UniqueKeysCache
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.designer.*
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.*
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.settings.screens.designer.DesignerModel
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class SectionsTest : DesignerTestBase() {
    private val english = subtype("en-US", "qwerty")
    // settings and files can be left from other tests
    @kotlin.test.BeforeTest fun clean() {
        LayoutUtilsCustom.getLayoutFiles(LayoutType.SECTION, ime).forEach { it.delete() }
        LayoutUtilsCustom.onLayoutFileChanged()
        java.io.File(DeviceProtectedUtils.getFilesDir(ime), DesignHistory.FILE_NAME).delete()
        prefs.edit { remove(Settings.PREF_SECTIONS); remove(Settings.PREF_SHOW_NUMBER_ROW) }
        build(english, KeyboardElement.ALPHABET) // loads the settings
    }
    @kotlin.test.AfterTest fun cleanUp() = clean()

    private fun ids() = Sections.current().map { it.id }

    private fun buildSection(page: DesignPage) = KeyboardBuilder(ime, KeyboardParams(UniqueKeysCache.NO_CACHE)).run {
        val set = KeyboardLayoutSet.Params()
        set.editorInfo = android.view.inputmethod.EditorInfo().apply { inputType = android.text.InputType.TYPE_CLASS_TEXT }
        set.subtype = helium314.keyboard.latin.RichInputMethodSubtype.get(english)
        set.settingsValues = Settings.getValues()
        set.keyboardWidth = 1080
        set.keyboardHeight = 800
        load(KeyboardId(KeyboardElement.SECTION, set, page.section))
        build()
    }

    private fun codes(element: KeyboardElement) = build(english, element).real().map { it.code }

    @Test fun storing() {
        assertEquals(listOf(0, 1, 2), ids())
        val math = DesignStore.addSection(ime, english, "Math")
        val other = DesignStore.addSection(ime, english, "A|b, c\\")
        assertEquals(listOf(0, 1, 2, 3, 4), ids())
        DesignStore.renameSection(ime, math, "Logic")
        assertEquals("Logic", Sections.current()[3].name)
        DesignStore.removeSection(ime, other)
        assertTrue(LayoutUtilsCustom.getLayoutFiles(LayoutType.SECTION, ime).size == 1)
        // an old key must not open a new section
        assertEquals(5, DesignStore.addSection(ime, english, "New").section)
        listOf(DesignPage.SYMBOLS, DesignPage.MORE_SYMBOLS, math, DesignPage(5)).forEach { DesignStore.removeSection(ime, it) }
        assertEquals(listOf(0), ids())
        assertTrue(runCatching { DesignStore.removeSection(ime, DesignPage.LETTERS) }.isFailure)
        DesignStore.restoreSection(ime, DesignPage.MORE_SYMBOLS)
        DesignStore.restoreSection(ime, DesignPage.SYMBOLS)
        assertEquals(Sections.standard, Sections.current())
        prefs.edit { putString(Settings.PREF_SECTIONS, "nonsense") }
        assertEquals(Sections.standard, Sections.current())
    }

    @Test fun labels() {
        assertEquals(7, Sections.idOf("section_7"))
        listOf("section_", "section_x", "section_-3", "section_03", "section_1", "section_5000", "sections").forEach { assertNull(Sections.idOf(it), it) }
        assertEquals(7, Sections.idOfCode(Sections.codeOf(7)))
        assertTrue(KeyCode.isSection(Sections.codeOf(2)) && !KeyCode.isSection(KeyCode.KEY_REPEAT))
        // this text can still be written by a key
        assertEquals("section_3", KeyAction.ofText("section_3").text)
        assertNull(KeyAction("section_3").text)
    }

    @Test fun newSectionWorks() {
        val page = DesignStore.addSection(ime, english, "A|b, c\\")
        val rows = DesignStore.load(ime, english, page)
        assertEquals(emptyList(), LayoutDesign.missingKeys(rows, false))
        assertEquals(rows.flatten().count { !it.isGap }, buildSection(page).real().size)
        assertTrue(rows.flatten().none { it.action?.label == "shift" })
        val changed = LayoutDesign.change(rows, LayoutDesign.Position(0, 0)) { it.withAction(KeyAction("∀")) }
        assertEquals(english, DesignStore.save(ime, english, page, changed))
        assertEquals(changed, DesignStore.load(ime, english, page))
        assertEquals("∀", buildSection(page).real().first().label)
        // keys to open it, also when held
        val key = DesignKey(KeyAction("a")).withAction(KeyAction(Sections.label(page.section)))
        val s = DesignStore.save(ime, english, DesignPage.LETTERS, listOf(listOf(key, DesignKey(KeyAction("x"), popups = listOf(key.action!!.label, "section_2", "y")))))
        listOf(KeyboardElement.ALPHABET, KeyboardElement.ALPHABET_MANUAL_SHIFTED).forEach { element ->
            val built = build(s, element).real()
            assertEquals("A|b, c\\", built[0].label!!.trimEnd('\u200B'))
            assertEquals(Sections.codeOf(page.section), built[0].code)
            val popups = built[1].popupKeys!!.map { it.mCode }
            assertTrue(Sections.codeOf(page.section) in popups && Sections.codeOf(2) in popups, "$popups")
        }
        DesignStore.renameSection(ime, page, "Something longer")
        assertEquals("Something…", build(s, KeyboardElement.ALPHABET).real()[0].label)
        // gone together with the section, on the keyboard and in the designer
        DesignStore.removeSection(ime, page)
        val built = build(s, KeyboardElement.ALPHABET).real()
        assertEquals(1, built.size)
        assertTrue(built[0].popupKeys!!.none { it.mCode == Sections.codeOf(page.section) })
        val loaded = DesignStore.load(ime, s, DesignPage.LETTERS).flatten()
        assertEquals(listOf("section_2", "y"), loaded.single().popups)
    }

    @Test fun removedStandardSections() {
        assertTrue(KeyCode.SHIFT in codes(KeyboardElement.SYMBOLS))
        DesignStore.removeSection(ime, DesignPage.MORE_SYMBOLS)
        assertFalse(KeyCode.SHIFT in codes(KeyboardElement.SYMBOLS))
        assertTrue(KeyCode.SHIFT in codes(KeyboardElement.ALPHABET) && KeyCode.SYMBOL_ALPHA in codes(KeyboardElement.ALPHABET))
        val page = DesignStore.addSection(ime, english, "Math")
        DesignStore.removeSection(ime, DesignPage.SYMBOLS)
        assertEquals("Math", build(english, KeyboardElement.ALPHABET).real().first { it.code == KeyCode.SYMBOL_ALPHA }.label)
        assertEquals("Math", KeyCatalog.shownText(KeyAction("symbol_alpha"), true))
        DesignStore.removeSection(ime, page)
        // only main: nothing to switch to
        val main = build(english, KeyboardElement.ALPHABET).real()
        assertTrue(main.none { it.code == KeyCode.SYMBOL_ALPHA } && main.any { it.code == ' '.code } && main.any { it.label == "q" })
        assertEquals(emptyList(), LayoutDesign.missingKeys(DesignStore.load(ime, english, DesignPage.LETTERS), true))
        // phone numbers still have both pages
        assertTrue(KeyCode.SYMBOL_ALPHA in codes(KeyboardElement.PHONE) || KeyCode.SYMBOL in codes(KeyboardElement.PHONE))
    }

    @Test fun catalog() {
        KeyCatalog.hasGlyph = { true } // so there are math symbols to be found too
        val page = DesignStore.addSection(ime, english, "Math")
        val keys = KeyCatalog.sections(ime).keys
        assertEquals(listOf("section_2", "section_3"), keys.map { it.action.label })
        assertTrue("Math" in KeyCatalog.name(ime, KeyAction("section_3")))
        assertTrue("More symbols" in KeyCatalog.name(ime, KeyAction("section_2")))
        assertEquals("section_3", KeyCatalog.search(ime, "math").first().action.label)
        assertTrue(KeyCatalog.characterGroups(ime).flatMap { it.keys }.all { it.action.text != null })
        DesignStore.removeSection(ime, page)
        assertTrue(KeyCatalog.search(ime, "math").none { it.action.label == "section_3" })
    }

    @Test fun toolbar() {
        val keys = listOf(Settings.PREF_TOOLBAR_KEYS, Settings.PREF_PINNED_TOOLBAR_KEYS, Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES)
        fun clear() = prefs.edit(true) { keys.forEach { remove(it) } }
        clear()
        try {
            val default = ToolbarDesign.load(prefs)
            val clipboard = default.clipboard
            assertEquals(getEnabledClipboardToolbarKeys(prefs), clipboard.map { it.key })
            assertTrue(ToolbarKey.CLOSE_HISTORY in clipboard.map { it.key })
            fun save(main: List<ToolbarButton>) = ToolbarDesign.save(prefs, Toolbars(main, emptyList()))
            fun load() = ToolbarDesign.load(prefs).main
            assertEquals(getEnabledToolbarKeys(prefs), default.main.map { it.key })
            assertTrue(default.main.none { it.isPinned || it.held != null })
            // saving without a change changes nothing
            ToolbarDesign.save(prefs, default)
            assertEquals(default, ToolbarDesign.load(prefs))

            val new = listOf(ToolbarButton(ToolbarKey.PASTE, true), ToolbarButton(ToolbarKey.EMOJI, held = ToolbarKey.NUMPAD.defaultCode),
                ToolbarButton(ToolbarKey.COPY, held = KeyCode.UNSPECIFIED))
            save(new)
            assertEquals(new, load())
            assertEquals(listOf(ToolbarKey.PASTE, ToolbarKey.EMOJI, ToolbarKey.COPY), getEnabledToolbarKeys(prefs))
            assertEquals(listOf(ToolbarKey.PASTE), getPinnedToolbarKeys(prefs))
            assertEquals(ToolbarKey.NUMPAD.defaultCode, getCodeForToolbarKeyLongClick(ToolbarKey.EMOJI))
            assertEquals(ToolbarKey.EMOJI.defaultCode, getCodeForToolbarKey(ToolbarKey.EMOJI))
            assertEquals(KeyCode.UNSPECIFIED, getCodeForToolbarKeyLongClick(ToolbarKey.COPY))
            // back to the usual one
            save(new.map { it.copy(held = null) })
            assertEquals(ToolbarKey.COPY.defaultLongClickCode, getCodeForToolbarKeyLongClick(ToolbarKey.COPY))

            // what a tap does was changed in the options, that has to stay
            writeCustomKeyCodes(prefs, readCustomKeyCodes(prefs).apply { put(ToolbarKey.COPY, 42 to null) })
            save(new)
            assertEquals(42 to KeyCode.UNSPECIFIED, readCustomKeyCodes(prefs)[ToolbarKey.COPY])

            // an empty toolbar stays empty
            save(emptyList())
            assertEquals(emptyList(), load())

            // visible although it's not in the toolbar
            addPinnedKey(prefs, ToolbarKey.UNDO)
            assertEquals(listOf(ToolbarButton(ToolbarKey.UNDO, true)), load())
            ToolbarDesign.available(prefs, true).forEach { assertTrue(ToolbarDesign.name(ime, it).isNotBlank()) }
        } finally { clear(); clearCustomToolbarKeyCodes() }
    }

    @Test fun clipboardToolbar() {
        val copy = ToolbarButton(ToolbarKey.COPY)
        val held = copy.copy(held = ToolbarKey.CUT.defaultCode)
        val close = ToolbarButton(ToolbarKey.CLOSE_HISTORY)
        val both = Toolbars(listOf(copy), listOf(close, copy))
        // holding a button does the same in both
        assertEquals(Toolbars(listOf(held), listOf(close, held)), both.with(true, listOf(close, held)))
        assertEquals(both, both.with(true, listOf(close, held)).with(false, listOf(copy)))
        // also when it's added later, and removing it from one doesn't change the other
        assertEquals(Toolbars(listOf(held), listOf(close, held)), Toolbars(listOf(held), listOf(close)).with(true, listOf(close, copy)))
        assertEquals(Toolbars(listOf(held), emptyList()), Toolbars(listOf(held), listOf(held)).with(true, emptyList()))

        val keys = listOf(Settings.PREF_TOOLBAR_KEYS, Settings.PREF_PINNED_TOOLBAR_KEYS, Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES)
        try {
            val new = Toolbars(listOf(held.copy(isPinned = true)), listOf(held, close))
            ToolbarDesign.save(prefs, new)
            assertEquals(new, ToolbarDesign.load(prefs))
            assertEquals(listOf(ToolbarKey.COPY, ToolbarKey.CLOSE_HISTORY), getEnabledClipboardToolbarKeys(prefs))
            assertTrue(ToolbarKey.CLOSE_HISTORY !in ToolbarDesign.available(prefs, false))
            assertEquals("Close clipboard history", ToolbarDesign.name(ime, ToolbarKey.CLOSE_HISTORY))
        } finally {
            prefs.edit(true) { keys.forEach { remove(it) } }
            clearCustomToolbarKeyCodes()
        }

        // undo shows the toolbar it changes
        val model = DesignerModel().apply { start(ime); edit(ime) }
        val saved = model.toolbar.toolbars
        model.showToolbar(true)
        model.changeToolbar(model.toolbar.buttons.drop(1), 0)
        model.showToolbar(false)
        model.undo()
        assertTrue(model.toolbar.isClipboard && !model.hasChanges)
        assertEquals(saved, model.toolbar.toolbars)
        model.showToolbar(false)
        model.redo()
        assertTrue(model.toolbar.isClipboard && model.hasChanges)
    }

    @Test fun languageButton() {
        val key = ToolbarKey.LANGUAGE_SWITCH
        listOf(false, true).forEach { assertTrue(key in ToolbarDesign.available(prefs, it)) }
        prefs.edit(true) { remove(Settings.PREF_TOOLBAR_KEYS) }
        assertEquals(listOf(ToolbarKey.SETTINGS, ToolbarKey.PROFILE, ToolbarKey.EMOJI, key, ToolbarKey.VOICE, ToolbarKey.CLIPBOARD, ToolbarKey.UNDO,
            ToolbarKey.REDO, ToolbarKey.COPY, ToolbarKey.PASTE, ToolbarKey.SELECT_ALL, ToolbarKey.CHARACTER_SEARCH), getEnabledToolbarKeys(prefs))
        assertEquals("Next language", ToolbarDesign.name(ime, key))
        assertEquals("Switch to another keyboard", ToolbarDesign.heldName(ime, ToolbarButton(key)))
        assertEquals(KeyCode.LANGUAGE_SWITCH, getCodeForToolbarKey(key))
        helium314.keyboard.keyboard.internal.KeyboardIconsSet.instance.loadIcons(ime)
        assertTrue(helium314.keyboard.keyboard.internal.KeyboardIconsSet.instance.getNewDrawable(key.name, ime) != null)
    }

    @Test fun resetToolbar() {
        val model = DesignerModel().apply { start(ime); edit(ime) }
        val default = model.toolbar.toolbars
        assertFalse(model.canResetToolbar(ime))
        val changed = listOf(ToolbarButton(ToolbarKey.COPY, true, KeyCode.UNSPECIFIED), ToolbarButton(ToolbarKey.CUT))
        model.changeToolbar(changed, 0)
        model.showToolbar(true)
        // copy is in both, so holding it was changed here too
        assertTrue(model.canResetToolbar(ime))
        model.changeToolbar(model.toolbar.buttons.drop(2), null)
        val before = model.toolbar.toolbars
        model.showToolbar(false)
        model.resetToolbar(ime)
        assertEquals(default.main, model.toolbar.buttons)
        // the other one keeps its buttons
        assertEquals(before.clipboard.map { it.key }, model.toolbar.toolbars.clipboard.map { it.key })
        assertTrue(model.toolbar.toolbars.clipboard.all { it.held == null })
        assertFalse(model.canResetToolbar(ime))
        model.undo()
        assertEquals(before, model.toolbar.toolbars)
        model.redo()
        model.showToolbar(true)
        model.resetToolbar(ime)
        assertEquals(default, model.toolbar.toolbars)
        assertFalse(model.hasChanges)
    }

    @Test fun moveToolbarButton() {
        val buttons = listOf(ToolbarKey.COPY, ToolbarKey.CUT, ToolbarKey.PASTE).map { ToolbarButton(it) }
        fun moved(from: Int, gap: Int) = ToolbarDesign.move(buttons, from, gap).let { (new, at) ->
            assertEquals(buttons[from], new[at])
            new.map { buttons.indexOf(it) }
        }
        assertEquals(listOf(1, 0, 2), moved(0, 2))
        assertEquals(listOf(1, 2, 0), moved(0, 3))
        assertEquals(listOf(2, 0, 1), moved(2, 0))
        assertEquals(listOf(0, 1, 2), moved(1, 1))
        assertEquals(listOf(0, 1, 2), moved(1, 2))
    }

    @Test fun toolbarInDesigner() {
        val model = helium314.keyboard.settings.screens.designer.DesignerModel().apply { start(ime); edit(ime) }
        val rows = model.edit(ime).rows
        val buttons = model.toolbar.buttons
        model.select(LayoutDesign.Position(0, 0))
        model.changeToolbar(buttons.drop(1), 0)
        assertEquals(null, model.edit(ime).selected) // one selection for both
        model.addRow(ime, false)
        assertEquals(null, model.toolbar.selected)
        assertTrue(model.hasChanges && model.canUndo && !model.canRedo && !model.isToolbarShown)
        model.undo() // only what is shown
        assertEquals(rows, model.edit(ime).rows)
        assertEquals(buttons.drop(1), model.toolbar.buttons)
        assertFalse(model.canUndo)
        model.showToolbars(true)
        assertTrue(model.canUndo)
        model.undo()
        assertEquals(buttons, model.toolbar.buttons)
        assertTrue(!model.hasChanges && !model.canUndo && model.canRedo)
    }

    @Test fun languagesInTheirOwnLanguage() {
        fun name(tag: String, layout: String) = with(helium314.keyboard.latin.utils.SubtypeLocaleUtils) { subtype(tag, layout).ownDisplayName() }
        assertTrue(name("de", "qwertz").startsWith("Deutsch"), name("de", "qwertz"))
        assertTrue(name("fr", "azerty").startsWith("Français"), name("fr", "azerty"))
        assertTrue(name("ru", "ru").startsWith("Русский"), name("ru", "ru"))
        assertTrue(name("fr", "dvorak").let { it.startsWith("Français") && "Dvorak" in it }, name("fr", "dvorak"))
        assertEquals("English (US)", name("en-US", "qwerty"))
        helium314.keyboard.latin.utils.SubtypeSettings.getAllAvailableSubtypes().forEach {
            with(helium314.keyboard.latin.utils.SubtypeLocaleUtils) { assertTrue(it.ownDisplayName().isNotBlank()) }
        }
    }

    @Test fun designer() {
        val model = DesignerModel()
        model.start(ime)
        model.edit(ime)
        listOf(DesignPage.LETTERS, DesignPage.SYMBOLS, DesignPage.MORE_SYMBOLS).forEach { model.page = it; assertTrue(model.canBeOpened(ime), "$it") }
        model.addSection(ime, "Math")
        val math = model.page
        assertEquals(3, math.section)
        assertFalse(model.canBeOpened(ime))
        assertFalse(model.hasChanges)
        assertTrue(model.addKeyToMain(ime))
        assertEquals(DesignPage.LETTERS, model.page)
        val edit = model.edit(ime)
        assertEquals("section_3", LayoutDesign.key(edit.rows, edit.selected!!)?.action?.label)
        assertTrue(model.hasChanges)
        model.page = math
        assertTrue(model.canBeOpened(ime))
        model.save(ime)
        assertFalse(model.hasChanges)
        // an unsaved change stays, but without the key of the removed section
        model.page = DesignPage.LETTERS
        model.change(LayoutDesign.change(model.edit(ime).rows, LayoutDesign.Position(0, 0)) { it.withAction(KeyAction("é")) })
        model.page = math
        model.edit(ime)
        model.removeSection(ime)
        assertEquals(DesignPage.MORE_SYMBOLS, model.page)
        assertTrue(model.hasChanges)
        model.page = DesignPage.LETTERS
        assertEquals("é", model.edit(ime).rows[0][0].action?.label)
        assertTrue(model.edit(ime).rows.flatten().none { it.action?.label == "section_3" })
        model.save(ime)
        // without symbols the ?123 key opens more symbols
        model.page = DesignPage.SYMBOLS
        model.removeSection(ime)
        assertEquals(DesignPage.LETTERS, model.page)
        model.page = DesignPage.MORE_SYMBOLS
        assertTrue(model.canBeOpened(ime))
        assertTrue(model.edit(ime).rows.flatten().none { it.action?.label == "shift" })
        model.restoreSection(ime, Sections.SYMBOLS)
        assertEquals(Sections.standard, model.sections)
        model.page = DesignPage.MORE_SYMBOLS
        assertTrue(model.edit(ime).rows.flatten().any { it.action?.label == "shift" })
    }

    @Test fun savingKeepsWhatCanBeUndone() {
        val model = DesignerModel().apply { start(ime) }
        val before = model.edit(ime).rows
        val at = LayoutDesign.Position(1, 0)
        listOf("é", "ü").forEach { new ->
            model.change(LayoutDesign.change(model.edit(ime).rows, at) { it.withAction(KeyAction(new)) }, at)
            model.save(ime)
        }
        assertFalse(model.hasChanges)
        assertEquals(at, model.edit(ime).selected)
        assertEquals(before, model.edit(ime).atStart)
        assertEquals(2, model.edit(ime).undo.size)
        repeat(2) { model.undo() }
        assertEquals(before, model.edit(ime).rows)
        model.save(ime)
        assertEquals(before, DesignStore.load(ime, model.subtype, DesignPage.LETTERS))
        model.reset(ime)
    }

    @Test fun movingRows() {
        val rows: Rows = listOf("a", "b", "c").map { listOf(DesignKey(KeyAction(it))) }
        fun order(from: Int, gap: Int) = LayoutDesign.moveRow(rows, from, gap).let { (new, at) -> new.joinToString("") { it[0].action!!.label } + at }
        assertEquals(listOf("abc0", "abc0", "bac1", "bca2"), (0..3).map { order(0, it) })
        assertEquals(listOf("cab0", "acb1", "abc2", "abc2"), (0..3).map { order(2, it) })
        val model = DesignerModel().apply { start(ime) }
        val before = model.edit(ime).rows
        model.select(LayoutDesign.Position(1, 2))
        model.moveRow(1, 0, select = true)
        assertEquals(LayoutDesign.Position(0, 2), model.edit(ime).selected)
        assertEquals(before[1], model.edit(ime).rows[0])
        model.copyRow(0)
        assertEquals(before[1], model.edit(ime).rows[1])
        assertEquals(before.size + 1, model.edit(ime).rows.size)
        repeat(10) { model.copyRow(0) }
        assertEquals(LayoutDesign.MAX_ROWS, model.edit(ime).rows.size)
    }

    @Test fun quickAdd() {
        val rows = DesignStore.load(ime, english, DesignPage.LETTERS)
        val numberRow = { DesignStore.usualNumberRow(ime, english, DesignPage.LETTERS) }
        assertTrue(QuickAdd.NUMBER_ROW.isIn(rows))
        assertEquals(rows, QuickAdd.NUMBER_ROW.addTo(rows.drop(1), numberRow))
        QuickAdd.entries.filterNot { it.isIn(rows) }.also { assertTrue(QuickAdd.ARROWS in it && QuickAdd.EDITING in it) }.forEach { extra ->
            val new = extra.addTo(rows, numberRow)!!
            assertTrue(extra.isIn(new), "$extra")
            assertEquals(emptyList(), LayoutDesign.missingKeys(new, true))
            new.forEach { row -> assertTrue(LayoutDesign.places(row).map { it.width }.sum() < 1.001f, "$extra") }
            val s = DesignStore.save(ime, english, DesignPage.LETTERS, new)
            assertEquals(LayoutDesign.rounded(new), DesignStore.load(ime, s, DesignPage.LETTERS), "$extra")
            assertEquals(new.flatten().count { !it.isGap }, build(s, KeyboardElement.ALPHABET).real().size, "$extra")
            DesignStore.reset(ime, s, DesignPage.LETTERS)
        }
        val full = List(LayoutDesign.MAX_ROWS) { rows[1] }
        assertNull(QuickAdd.ARROWS.addTo(full, numberRow))
    }

    @Test fun readyMade() {
        listOf(english, subtype("de", "qwertz"), subtype("ar", "arabic"), subtype("hi", "hindi")).forEach { language ->
            val standard = DesignStore.loadStandard(ime, language)
            assertEquals(DesignStore.load(ime, language, DesignPage.LETTERS), standard)
            ReadyMade.entries.forEach { choice ->
                val rows = choice.make(standard)
                assertTrue(rows.size <= LayoutDesign.MAX_ROWS)
                assertEquals(LayoutDesign.missingKeys(standard, true), LayoutDesign.missingKeys(rows, true), "$choice")
                val s = DesignStore.save(ime, language, DesignPage.LETTERS, rows)
                assertEquals(LayoutDesign.rounded(rows), DesignStore.load(ime, s, DesignPage.LETTERS), "$choice")
                assertEquals(rows.flatten().count { !it.isGap }, build(s, KeyboardElement.ALPHABET).real().size, "$choice")
                // no matter what was made of it
                assertEquals(standard, DesignStore.loadStandard(ime, s), "$choice")
                DesignStore.reset(ime, s, DesignPage.LETTERS)
            }
        }
    }

    @Test fun copyToOtherLanguage() {
        val from = DesignStore.loadStandard(ime, english)
        val esc = DesignKey(KeyAction("a")).withAction(KeyAction("esc"))
        fun letters(rows: Rows) = rows.flatten().filter(LanguageCopy::isLetter).map { it.action }
        listOf(subtype("de", "qwertz"), subtype("ru", "russian"), subtype("ar", "arabic"), subtype("hi", "hindi")).forEach { language ->
            val name = language.locale().toString()
            val to = DesignStore.loadStandard(ime, language)
            assertEquals(to, LanguageCopy.copy(from, from, to, to), "$name without changes")
            // an arrow row at the bottom, a special key before the second row of letters, and no number row
            var mine = QuickAdd.ARROWS.addTo(from, { emptyList() })!!
            mine = LayoutDesign.insert(mine, LayoutDesign.Position(2, 0), esc).drop(1)
            val new = LanguageCopy.copy(mine, from, to, to)!!
            assertEquals(letters(to), letters(new), name)
            assertEquals(mine.last(), new.last(), name)
            assertEquals(-1, LayoutDesign.numberRow(new), name)
            assertEquals(1, new.flatten().count { it.action == esc.action }, name)
            assertEquals(new, LanguageCopy.copy(mine, from, new, to), "$name twice")
        }
        // saved but untouched rows are still the standard: the space bar row and digits of the other language stay
        val arabic = subtype("ar", "arabic")
        val arabicRows = DesignStore.loadStandard(ime, arabic)
        val saved = DesignStore.save(ime, arabic, DesignPage.LETTERS, arabicRows)
        assertEquals(from, LanguageCopy.copy(DesignStore.load(ime, saved, DesignPage.LETTERS), arabicRows, from, from))
        DesignStore.reset(ime, saved, DesignPage.LETTERS)
        // only symbols: no letters to keep
        assertNull(LanguageCopy.copy(from, from, listOf(listOf(esc)), from))
    }

    @Test fun earlierVersions() {
        val model = DesignerModel().apply { start(ime) }
        val first = model.edit(ime).rows
        fun change(new: String) {
            model.change(LayoutDesign.change(model.edit(ime).rows, LayoutDesign.Position(1, 0)) { it.withAction(KeyAction(new)) }, null)
            model.save(ime)
        }
        fun versions() = model.versions(ime).map { DesignStore.readVersion(it, model.page) }
        assertEquals(emptyList(), versions())
        change("é")
        change("ü") // right after the other, so it's no version
        assertEquals(listOf<Rows?>(first), versions())
        val second = model.edit(ime).rows
        val file = LayoutUtilsCustom.getLayoutFile(DesignStore.layoutName(ime, model.subtype, model.page), LayoutType.MAIN, ime)
        file.setLastModified(System.currentTimeMillis() - 60 * 60 * 1000)
        change("ö")
        assertEquals(listOf<Rows?>(second, first), versions())
        val third = model.edit(ime).rows
        // going back keeps what was there, and can be undone
        assertTrue(model.useVersion(ime, model.versions(ime).last()))
        model.save(ime)
        assertEquals(first, DesignStore.load(ime, model.subtype, DesignPage.LETTERS))
        assertEquals(setOf<Rows?>(first, second, third), versions().toSet())
        model.undo()
        assertEquals(third, model.edit(ime).rows)
        model.save(ime)
        // also after a reset, and other pages have their own
        model.reset(ime)
        assertEquals(setOf<Rows?>(first, second, third), versions().toSet())
        model.page = DesignPage.SYMBOLS
        assertEquals(emptyList(), versions())
        repeat(15) { DesignHistory.add(ime, "x", "$it", it + 1L) }
        assertEquals((14 downTo 5).map { "$it" }, DesignHistory.read(ime, "x").map { it.text })
        assertTrue(DesignHistory.isAfterBreak(0) && !DesignHistory.isAfterBreak(System.currentTimeMillis()))
    }

    @Test fun earlierToolbars() {
        val keys = listOf(Settings.PREF_TOOLBAR_KEYS, Settings.PREF_PINNED_TOOLBAR_KEYS, Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, "toolbar_last_change")
        prefs.edit(true) { keys.forEach { remove(it) } }
        val model = DesignerModel().apply { start(ime); edit(ime); showToolbars(true) }
        val first = model.toolbar.buttons
        val second = listOf(ToolbarButton(ToolbarKey.VOICE, true, KeyCode.UNSPECIFIED), ToolbarButton(ToolbarKey.CUT))
        model.changeToolbar(second, 0)
        model.save(ime)
        assertEquals(0, model.toolbar.selected)
        assertTrue(model.useVersion(ime, model.versions(ime).single()))
        assertEquals(first.map { it.key }, model.toolbar.buttons.map { it.key })
        assertEquals(second, ToolbarDesign.readVersion(prefs, model.versions(ime).first(), false))
        model.undo()
        assertEquals(second, model.toolbar.buttons)
        model.showToolbar(true)
        assertEquals(emptyList(), model.versions(ime))
        prefs.edit(true) { keys.forEach { remove(it) } }
        clearCustomToolbarKeyCodes()
    }

    @Test fun shortLanguageNames() {
        val designed = DesignStore.save(ime, english, DesignPage.LETTERS, DesignStore.load(ime, english, DesignPage.LETTERS))
        with(SubtypeLocaleUtils) {
            assertTrue("My keyboard" in designed.ownDisplayName())
            assertEquals(listOf("English (US)", "Deutsch"), listOf(designed, subtype("de", "qwertz")).ownDisplayNames())
            // both have to be told apart
            assertEquals(listOf(designed.ownDisplayName(), "English (US)"), listOf(designed, english).ownDisplayNames())
        }
        DesignStore.reset(ime, designed, DesignPage.LETTERS)
    }

    @Test fun rows() {
        val model = DesignerModel()
        model.start(ime)
        fun rows() = model.edit(ime).rows
        // on without having touched the setting
        assertEquals(0, LayoutDesign.numberRow(rows()))
        assertEquals("1", build(english, KeyboardElement.ALPHABET).real().first().label)
        val before = rows()
        model.removeRow(0)
        assertEquals(before.drop(1), rows())
        model.addRow(ime, true)
        assertEquals(before, rows()) // the number row comes back
        model.addRow(ime, true)
        model.addRow(ime, false)
        assertEquals(before, rows().drop(1).dropLast(1))
        listOf(rows().first(), rows().last()).forEach { row -> assertEquals(10, row.mapNotNull { it.action?.text }.distinct().size) }
        while (rows().size < LayoutDesign.MAX_ROWS) model.addRow(ime, false)
        model.addRow(ime, false)
        assertEquals(LayoutDesign.MAX_ROWS, rows().size)
        repeat(20) { model.removeRow(0) }
        assertEquals(1, rows().size)
        while (model.edit(ime).undo.isNotEmpty()) model.undo()
        assertEquals(before, rows())
    }
}

/** which keyboard is shown after pressing keys */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class SectionSwitchTest : DesignerTestBase() {
    private var ids = listOf(0, 1, 2, 3, 4)
    private var shown = ""
    private val state = KeyboardState(object : KeyboardState.SwitchActions {
        override fun setAlphabetKeyboard(shiftMode: ShiftMode) { shown = "main" }
        override fun setEmojiKeyboard() { shown = "emoji" }
        override fun setClipboardKeyboard() { shown = "clipboard" }
        override fun setNumpadKeyboard() { shown = "numpad" }
        override fun setDpadKeyboard() { shown = "dpad" }
        override fun setSymbolsKeyboard() { shown = "1" }
        override fun setSymbolsShiftedKeyboard() { shown = "2" }
        override fun setSectionKeyboard(id: Int) { shown = "$id" }
        override fun getSections() = ids
        override fun startDoubleTapShiftKeyTimer() {}
        override fun popDoubleTapShiftKeyTimer() = false
        override fun cancelDoubleTapShiftKeyTimer() {}
        override fun setOneHandedModeEnabled(enabled: Boolean) {}
        override fun switchOneHandedMode() {}
        override fun setFloatingKeyboardEnabled(enabled: Boolean) {}
    })

    init {
        build(subtype("en-US", "qwerty"), KeyboardElement.ALPHABET)
        state.onLoadKeyboard(0, null, false)
    }

    private fun press(code: Int): String {
        state.onPressKey(code, 1, 0, null)
        state.onEvent(if (code < 0) Event.createSoftwareKeypressEvent(Event.NOT_A_CODE_POINT, code, 0, 0, 0, false)
            else Event.createSoftwareKeypressEvent(code, 0, 0, 0, 0, false), 0, null)
        state.onReleaseKey(code, false, 0, null)
        return shown
    }

    /** from a key that opens a section to a letter there, and then lift the finger */
    private fun slide(code: Int): Pair<String, String> {
        state.onPressKey(code, 1, 0, null)
        state.onReleaseKey(code, true, 0, null)
        val during = shown
        state.onFinishSlidingInput(0, null)
        return during to shown
    }

    @Test fun switching() {
        assertEquals("3", press(Sections.codeOf(3)))
        assertEquals("4", press(Sections.codeOf(4)))
        assertEquals("3", press(Sections.codeOf(4))) // the same key again goes back
        assertEquals("main", press(KeyCode.SYMBOL_ALPHA))
        assertEquals("1", press(KeyCode.SYMBOL_ALPHA))
        assertEquals("2", press(KeyCode.SHIFT))
        assertEquals("3", press(Sections.codeOf(3)))
        assertEquals("3", press(KeyCode.SHIFT))
        assertEquals("3", press('x'.code))
        assertEquals("main", press(KeyCode.ALPHA))
        assertEquals("2", press(Sections.codeOf(2)))
    }

    @Test fun sliding() {
        assertEquals("3" to "main", slide(Sections.codeOf(3)))
        press(Sections.codeOf(3))
        assertEquals("4" to "3", slide(Sections.codeOf(4)))
        press(KeyCode.EMOJI)
        assertEquals("3", press(KeyCode.EMOJI))
    }

    @Test fun reload() {
        press(Sections.codeOf(4))
        state.onSaveKeyboardState()
        state.onLoadKeyboard(0, null, false)
        assertEquals("4", shown)
        state.onSaveKeyboardState()
        ids = listOf(0, 1)
        state.onLoadKeyboard(0, null, false)
        assertEquals("main", shown)
    }

    @Test fun removed() {
        ids = listOf(0, 3)
        assertEquals("3", press(KeyCode.SYMBOL_ALPHA))
        assertEquals("main", press(KeyCode.SYMBOL_ALPHA))
        assertEquals("3", press(KeyCode.SYMBOL))
        assertEquals("main", press(KeyCode.SYMBOL))
        ids = listOf(0, 2)
        assertEquals("2", press(KeyCode.SYMBOL_ALPHA))
        assertEquals("main", press(KeyCode.SYMBOL_ALPHA))
        ids = listOf(0)
        listOf(KeyCode.SYMBOL_ALPHA, KeyCode.SYMBOL, Sections.codeOf(3), Sections.codeOf(2)).forEach { assertEquals("main", press(it)) }
        assertNotEquals("main", press(KeyCode.NUMPAD))
    }
}
