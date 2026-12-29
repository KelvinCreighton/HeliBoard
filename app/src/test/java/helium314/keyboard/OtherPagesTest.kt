// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import androidx.core.content.edit
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardId
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.KeyboardMode
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.UniqueKeysCache
import helium314.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
import helium314.keyboard.latin.RichInputMethodSubtype
import helium314.keyboard.latin.designer.*
import helium314.keyboard.latin.designer.LayoutDesign.Position
import helium314.keyboard.latin.settings.Defaults.default
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.settings.screens.designer.DesignerModel
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** number pads and so on, see [DesignPage.others] */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class OtherPagesTest : DesignerTestBase() {
    private val english = subtype("en-US", "qwerty")
    private val emoji = DesignPage.of(LayoutType.EMOJI_BOTTOM)
    private val number = DesignPage.of(LayoutType.NUMBER)
    private val phone = DesignPage.of(LayoutType.PHONE)

    @BeforeTest fun clean() {
        LayoutType.entries.forEach { type ->
            LayoutUtilsCustom.getLayoutFiles(type, ime).forEach { it.delete() }
            prefs.edit { remove(Settings.PREF_LAYOUT_PREFIX + type.name) }
        }
        LayoutUtilsCustom.onLayoutFileChanged()
        Settings.getInstance().loadSettings(ime)
        LayoutParser.clearCache()
    }
    @AfterTest fun cleanUp() = clean()

    private fun build(subtype: InputMethodSubtype, page: DesignPage, mode: KeyboardMode = KeyboardMode.TEXT, emojiSearch: Boolean = true): Keyboard {
        Settings.getInstance().loadSettings(ime)
        LayoutParser.clearCache()
        val set = KeyboardLayoutSet.Params()
        set.editorInfo = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        set.mode = mode
        set.emojiSearchAvailable = emojiSearch
        set.subtype = RichInputMethodSubtype.get(subtype)
        set.settingsValues = Settings.getValues()
        set.keyboardWidth = 1080
        set.keyboardHeight = 800
        return KeyboardBuilder(ime, KeyboardParams(UniqueKeysCache.NO_CACHE)).run { load(KeyboardId(page.element, set)); build() }
    }

    private fun Key.look() = listOf(describe(), x, width, y, height, Key::class.java.getDeclaredField("mBackgroundType").apply { isAccessible = true }.getInt(this),
        hasLabels(), noPanel()).toString()
    private fun Key.hasLabels() = hasLabelsInPopupKeys()
    private fun Key.noPanel() = hasNoPanelAutoPopupKey()

    private fun compare(tag: String, layout: String, pages: List<DesignPage> = DesignPage.others) = pages.forEach { page ->
        val s = subtype(tag, layout)
        val states = KeyboardMode.entries.flatMap { listOf(it to true, it to false) }
        fun all() = states.associateWith { (mode, search) -> build(s, page, mode, search).real() }
        val before = all()
        assertFalse(DesignStore.canReset(ime, s, page))
        val rows = DesignStore.load(ime, s, page)
        assertEquals(emptyList(), LayoutDesign.missingKeys(rows, page), "$page")
        val saved = DesignStore.save(ime, s, page, rows)
        assertTrue(DesignStore.isDesigned(ime, saved, page))
        assertTrue(LayoutUtilsCustom.checkLayout(LayoutUtilsCustom.getLayoutFile(DesignStore.layoutName(ime, saved, page), page.type, ime).readText(), ime))
        val after = all()
        before.forEach { (state, keys) ->
            val new = after[state]!!
            assertEquals(keys.map { it.describe() }, new.map { it.describe() }, "$tag $page $state")
            keys.zip(new).forEach { (a, b) ->
                if (listOf(a.x - b.x, a.width - b.width, a.y - b.y, a.height - b.height).any { abs(it) > 2 }
                    || a.look().substringAfterLast("]") != b.look().substringAfterLast("]")
                    || a.hasLabels() != b.hasLabels() || a.noPanel() != b.noPanel()) assertEquals(a.look(), b.look(), "$tag $page $state")
            }
        }
        // the file has everything that is needed to edit it again
        val again = DesignStore.load(ime, saved, page)
        assertEquals(rows.map { row -> row.map { it.copy(width = 0f) } }, again.map { row -> row.map { it.copy(width = 0f) } })
        DesignStore.reset(ime, saved, page)
        assertFalse(DesignStore.canReset(ime, s, page))
        assertTrue(LayoutUtilsCustom.getLayoutFiles(page.type, ime).isEmpty())
    }

    @Test fun english() = compare("en-US", "qwerty")
    @Test fun german() = compare("de", "qwertz+")
    @Test fun arabic() = compare("ar", "arabic")
    @Test fun hindi() = compare("hi", "hindi")
    @Test @Config(qualifiers = "+land") fun landscape() {
        // the upright number pad is not used now
        compare("en-US", "qwerty", DesignPage.others.filter { it.type != LayoutType.NUMPAD })
    }

    @Test fun dateAndTime() {
        val rows = DesignStore.load(ime, english, number)
        val (r, i) = rows.indexOfFirst { row -> row.any { it.action?.label == "." } }.let { r -> r to rows[r].indexOfFirst { it.action?.label == "." } }
        assertEquals(setOf("/", ":"), rows[r][i].variants.filterKeys { it != FieldVariant.DATETIME }.values.map { it.action!!.label }.toSet())
        // moving and resizing keeps it, another key is the same everywhere
        val moved = LayoutDesign.move(rows, Position(r, i), LayoutDesign.Drop.Before(Position(0, 0))).first
        DesignStore.save(ime, english, number, LayoutDesign.change(moved, Position(0, 0)) { it.copy(width = 0.2f) })
        fun first(mode: KeyboardMode) = build(english, number, mode).real().first().label
        assertEquals(listOf(".", "/", ":"), listOf(first(KeyboardMode.NUMBER), first(KeyboardMode.DATE), first(KeyboardMode.TIME)))
        DesignStore.save(ime, english, number, LayoutDesign.change(moved, Position(0, 0)) { it.withAction(KeyAction("x")) })
        assertEquals(listOf("x", "x", "x"), listOf(first(KeyboardMode.NUMBER), first(KeyboardMode.DATE), first(KeyboardMode.TIME)))
    }

    @Test fun heldKeys() {
        val rows = DesignStore.load(ime, english, phone)
        val r = rows.indexOfFirst { row -> row.any { it.action?.text == "0" } }
        val at = Position(r, rows[r].indexOfFirst { it.action?.text == "0" })
        fun zero() = build(english, phone).real().first { it.code == '0'.code }
        DesignStore.save(ime, english, phone, rows)
        assertTrue(zero().hasNoPanelAutoPopupKey())
        // with two to choose from they have to be shown
        DesignStore.save(ime, english, phone, LayoutDesign.change(rows, at) { it.copy(popups = it.popups + "x") })
        assertFalse(zero().hasNoPanelAutoPopupKey())
        assertEquals(listOf("+", "x"), zero().popupKeys!!.map { it.mLabel })
    }

    @Test fun resetGoesToTheStandard() {
        // chosen before, with the setting that is gone now
        prefs.edit { putString(Settings.PREF_LAYOUT_PREFIX + LayoutType.EMOJI_BOTTOM.name, "emoji_bottom_row_with_action") }
        assertTrue(DesignStore.canReset(ime, english, emoji))
        val rows = DesignStore.load(ime, english, emoji)
        assertEquals(KeyLabel.ACTION, rows.single().last().action!!.label)
        DesignStore.save(ime, english, emoji, rows)
        DesignStore.reset(ime, english, emoji)
        assertEquals(LayoutType.EMOJI_BOTTOM.default, DesignStore.layoutName(ime, english, emoji))
        prefs.edit { putString(Settings.PREF_LAYOUT_PREFIX + LayoutType.EMOJI_BOTTOM.name, "emoji_bottom_row_with_action") }
        DesignStore.reset(ime, english, emoji)
        assertFalse(DesignStore.canReset(ime, english, emoji))
    }

    @Test fun designer() {
        val model = DesignerModel()
        model.start(ime)
        // the row below the emojis stays one row
        model.page = emoji
        val rows = model.edit(ime).rows
        model.addRow(ime, true)
        assertEquals(rows, model.edit(ime).rows)
        val space = Position(0, rows[0].indexOfFirst { it.action?.label == KeyLabel.SPACE })
        assertNull(LayoutDesign.step(rows, space, LayoutDesign.Direction.UP, emoji.maxRows))
        assertNull(LayoutDesign.dropAt(rows, space, 0.5f, 1.5f, emoji.maxRows))
        assertEquals(listOf(KeyLabel.ALPHA), LayoutDesign.missingKeys(listOf(rows[0].filter { it.action?.label != KeyLabel.ALPHA }), emoji))
        assertTrue(model.canBeOpened(ime))
        // undo is only for what is shown
        model.selectButton(0)
        model.changeToolbar(model.toolbar.buttons.drop(1), null)
        assertTrue(model.canUndo)
        model.showToolbars(false)
        assertFalse(model.canUndo)
        model.change(LayoutDesign.remove(rows, space), null)
        model.undo()
        assertEquals(rows, model.edit(ime).rows)
        assertTrue(model.toolbar.isChanged)
        assertFalse(model.canUndo)
        // new keys look like the others
        model.page = number
        model.edit(ime)
        model.addRow(ime, false)
        assertTrue(model.edit(ime).rows.last().all { it.type == KeyType.NUMERIC })
        assertEquals(KeyType.NUMERIC, DesignKey(KeyAction("1"), type = KeyType.NUMERIC).withAction(KeyAction("x")).type)
        model.save(ime)
        assertTrue(model.edit(ime).canReset)
        assertNotEquals(LayoutType.NUMBER.default, DesignStore.layoutName(ime, model.subtype, number))
        model.reset(ime)
        assertFalse(model.edit(ime).isDesigned)
        assertEquals(LayoutType.NUMBER.default, DesignStore.layoutName(ime, model.subtype, number))
    }

    @Test fun names() = DesignPage.others.forEach {
        assertTrue(KeyCatalog.pageName(ime, it, Sections.standard).isNotEmpty() && KeyCatalog.pageDescription(ime, it).isNotEmpty())
    }
}
