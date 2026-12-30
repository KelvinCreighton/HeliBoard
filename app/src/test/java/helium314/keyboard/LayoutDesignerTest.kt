// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardId
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.UniqueKeysCache
import helium314.keyboard.keyboard.internal.keyboard_parser.LayoutParser
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.RichInputMethodSubtype
import helium314.keyboard.latin.designer.*
import helium314.keyboard.latin.designer.LayoutDesign.Drop
import helium314.keyboard.latin.designer.LayoutDesign.Position
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.SubtypeUtilsAdditional
import helium314.keyboard.latin.utils.prefs
import androidx.core.content.edit
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

abstract class DesignerTestBase {
    protected val ime: LatinIME = Robolectric.setupService(LatinIME::class.java)
    protected val prefs = ime.prefs()

    protected fun build(subtype: InputMethodSubtype, element: KeyboardElement, type: Int = InputType.TYPE_CLASS_TEXT): Keyboard {
        Settings.getInstance().loadSettings(ime)
        LayoutParser.clearCache()
        val set = KeyboardLayoutSet.Params()
        set.editorInfo = EditorInfo().apply { inputType = type }
        set.mode = when (type) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS -> helium314.keyboard.keyboard.KeyboardMode.EMAIL
            else -> helium314.keyboard.keyboard.KeyboardMode.TEXT
        }
        set.subtype = RichInputMethodSubtype.get(subtype)
        set.settingsValues = Settings.getValues()
        set.keyboardWidth = 1080
        set.keyboardHeight = 800
        val builder = KeyboardBuilder(ime, KeyboardParams(UniqueKeysCache.NO_CACHE))
        builder.load(KeyboardId(element, set))
        return builder.build()
    }

    protected fun Keyboard.real() = sortedKeys.filterNot { it.isSpacer }

    protected fun Key.describe(withPopups: Boolean = true) = "$label $iconName $code ${outputText} hint=$hintLabel " +
            if (withPopups) popupKeys?.map { "${it.mLabel ?: it.mIconName}/${it.mCode}/${it.mOutputText}" } else ""

    protected fun subtype(tag: String, layout: String) = SubtypeSettings.getResourceSubtypesForLocale(Locale.forLanguageTag(tag)).firstOrNull()
        ?.takeIf { RichInputMethodSubtype.get(it).mainLayoutName == layout }
        ?: SubtypeUtilsAdditional.createAdditionalSubtype(Locale.forLanguageTag(tag), "KeyboardLayoutSet=MAIN:$layout", true, true)
}

private val alphabet = listOf(KeyboardElement.ALPHABET, KeyboardElement.ALPHABET_AUTOMATIC_SHIFTED, KeyboardElement.ALPHABET_MANUAL_SHIFTED, KeyboardElement.ALPHABET_SHIFT_LOCKED)

/** what the designer starts with has to be the keyboard as it was */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class DesignerCaptureTest : DesignerTestBase() {
    @AfterTest fun resetSettings() = prefs.edit {
        listOf(Settings.PREF_SHOW_NUMBER_ROW, Settings.PREF_NUMBER_ROW_SHIFT_SYMBOLS,
            Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, Settings.PREF_SHOW_EMOJI_KEY).forEach { remove(it) }
    }

    private fun compare(tag: String, layout: String) {
        val original = subtype(tag, layout)
        var current = original
        DesignPage.standard.forEach { page ->
            val elements = if (page == DesignPage.LETTERS) alphabet else listOf(page.element)
            val before = elements.associateWith { build(original, it).real() }
            val rows = DesignStore.load(ime, original, page)
            assertEquals(rows, LayoutDesign.read(LayoutDesign.write(rows, "x")).map { r -> r.map { it } }.let { read ->
                // widths are rounded in the file
                read.mapIndexed { r, row -> row.mapIndexed { i, k -> if (abs(k.width - rows[r][i].width) < 0.0001f) k.copy(width = rows[r][i].width) else k } }
            }, "$layout $page")
            current = DesignStore.save(ime, current, page, rows)
            assertTrue(DesignStore.isDesigned(ime, current, page))
            assertTrue(LayoutUtilsCustom.checkLayout(LayoutUtilsCustom.getLayoutFile(DesignStore.layoutName(ime, current, page), page.type, ime).readText(), ime))
            before.forEach { (element, keys) ->
                val after = build(current, element).real()
                fun Key.popupSet() = popupKeys?.map { "${it.mLabel ?: it.mIconName}/${it.mCode}/${it.mOutputText}" }.orEmpty().toSet() - "language_switch_key/-227/null" // depends on enabled languages
                val differences = keys.zip(after).filter { (a, b) ->
                    a.describe(false) != b.describe(false) || a.popupSet() != b.popupSet() || abs(a.x - b.x) > 2 || abs(a.width - b.width) > 2 || a.y != b.y || a.backgroundType() != b.backgroundType()
                }
                assertEquals(keys.size, after.size, "$tag $layout $element ${keys.map { it.label ?: it.iconName }} ${after.map { it.label ?: it.iconName }}")
                assertTrue(differences.isEmpty(), "$tag $layout $element ${differences.size}" + differences.take(3).joinToString(" ;; ") { (a, b) ->
                    "${a.describe()} ${a.x} ${a.width} ${a.y} ${a.backgroundType()}   -> ${b.describe()} ${b.x} ${b.width} ${b.y} ${b.backgroundType()}" })
            }
        }
        DesignPage.standard.forEach { current = DesignStore.reset(ime, current, it); assertTrue(!DesignStore.isDesigned(ime, current, it)) }
        assertEquals(layout, RichInputMethodSubtype.get(current).mainLayoutName)
        LayoutType.entries.forEach { assertTrue(LayoutUtilsCustom.getLayoutFiles(it, ime).isEmpty()) }
    }

    private fun Key.backgroundType() = Key::class.java.getDeclaredField("mBackgroundType").apply { isAccessible = true }.getInt(this)

    @Test fun english() = compare("en-US", "qwerty")
    @Test fun englishNoNumberRow() { prefs.edit { putBoolean(Settings.PREF_SHOW_NUMBER_ROW, false) }; compare("en-US", "qwerty") }
    @Test fun englishLanguageAndEmojiKey() {
        prefs.edit { putBoolean(Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, true); putBoolean(Settings.PREF_SHOW_EMOJI_KEY, true) }
        compare("en-US", "qwerty")
    }
    @Test fun englishShiftSymbols() { prefs.edit { putBoolean(Settings.PREF_NUMBER_ROW_SHIFT_SYMBOLS, true) }; compare("en-US", "qwerty") }
    @Test fun englishNoNumberRowShiftSymbols() {
        prefs.edit { putBoolean(Settings.PREF_SHOW_NUMBER_ROW, false); putBoolean(Settings.PREF_NUMBER_ROW_SHIFT_SYMBOLS, true) }
        compare("en-US", "qwerty")
    }
    @Test fun german() = compare("de", "qwertz+")
    @Test fun french() = compare("fr", "azerty")
    @Test fun dvorak() = compare("en-US", "dvorak")
    @Test fun colemak() = compare("en-US", "colemak")
    @Test fun russian() = compare("ru", "ru")
    @Test fun greek() = compare("el", "greek")
    @Test fun arabic() = compare("ar", "arabic")
    @Test fun hebrew() = compare("iw", "hebrew")
    @Test fun hindi() = compare("hi", "hindi")
    @Test fun swedish() = compare("sv", "nordic")
    @Test fun turkish() = compare("tr", "qwerty+")
}

/** every key that can be chosen has to work, at all places */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class DesignerKeysTest : DesignerTestBase() {
    private val english = subtype("en-US", "qwerty")
    init { KeyCatalog.hasGlyph = { true } }

    private fun expect(action: KeyAction, key: Key) {
        val text = action.text
        if (text == null) { assertNotEquals(0, key.code, "$action"); return }
        val typed = if (key.code == KeyCode.MULTIPLE_CODE_POINTS) key.outputText else String(Character.toChars(key.code))
        assertEquals(text, typed, "$action ${key.describe()}")
        assertTrue(key.label != null || key.iconName != null, "$action")
    }

    private fun check(keys: List<CatalogKey>) {
        val page = 60 // 3 rows of 20
        var subtype = english
        keys.chunked(page).forEach { chunk ->
            val rows = chunk.chunked(20).map { row -> row.map { DesignKey(KeyAction("q")).withAction(it.action) } }
            subtype = DesignStore.save(ime, subtype, DesignPage.LETTERS, rows)
            assertEquals(rows, LayoutDesign.read(LayoutDesign.write(rows, "x")))
            val built = build(subtype, KeyboardElement.ALPHABET).real()
            assertEquals(chunk.size, built.size)
            chunk.zip(built).forEach { (wanted, key) -> expect(wanted.action, key); assertTrue(key.width > 0 && key.isEnabled) }
        }
        // held
        keys.chunked(100).forEach { chunk ->
            val rows = chunk.chunked(10).chunked(5).first().let { chunk.chunked(10) }.take(8).map { ten ->
                listOf(DesignKey(KeyAction("‽"), popups = ten.map { it.action.spec })) }
            subtype = DesignStore.save(ime, subtype, DesignPage.LETTERS, rows)
            val built = build(subtype, KeyboardElement.ALPHABET).real()
            rows.zip(built).forEachIndexed { i, (_, key) ->
                val wanted = chunk.chunked(10)[i]
                val popups = key.popupKeys?.toList().orEmpty()
                wanted.forEach { w ->
                    if (w.action.text != null) assertTrue(popups.any {
                        w.action.text == (if (it.mCode == KeyCode.MULTIPLE_CODE_POINTS) it.mOutputText else String(Character.toChars(it.mCode))) },
                        "${w.action} not in ${popups.map { "${it.mLabel} ${it.mCode} ${it.mOutputText}" }}")
                    else assertTrue(popups.isNotEmpty())
                }
                assertTrue(popups.size >= wanted.size - 1, "${wanted.map { it.action }}") // $ can be there twice
            }
        }
        // with shift
        keys.chunked(page).forEach { chunk ->
            val rows = chunk.chunked(20).map { row -> row.map { DesignKey(KeyAction("q"), shifted = it.action) } }
            subtype = DesignStore.save(ime, subtype, DesignPage.LETTERS, rows)
            assertEquals(rows, LayoutDesign.read(LayoutDesign.write(rows, "x")))
            assertTrue(build(subtype, KeyboardElement.ALPHABET).real().all { it.code == 'q'.code })
            chunk.zip(build(subtype, KeyboardElement.ALPHABET_MANUAL_SHIFTED).real()).forEach { (wanted, key) -> expect(wanted.action, key) }
        }
    }

    @Test fun functions() {
        val keys = KeyCatalog.functions.flatMap { it.keys }.filterNot { it.onlyLongPress }
        check(keys)
        assertEquals(keys.size, keys.map { it.action }.toSet().size)
        keys.forEach { key ->
            assertEquals(key, KeyCatalog.find(key.action))
            assertEquals(key.name, KeyCatalog.find(key.action.spec)?.name, key.action.spec)
            assertTrue(ime.getString(key.name!!, "x").isNotEmpty())
            assertTrue(KeyCatalog.shownText(key.action, true).isNotEmpty())
            assertTrue(key.icon == null || key.icon in helium314.keyboard.keyboard.internal.KeyboardIconsSet.instance.iconIds, "${key.icon}")
        }
    }
    @Test fun characters() = check(KeyCatalog.characters.flatMap { it.keys })
    @Test fun emojis() {
        val all = KeyCatalog.all(ime).flatMap { it.keys }
        println("keys to choose from: ${all.size}")
        assertTrue(all.size > 2000, "${all.size}")
        val known = (KeyCatalog.functions + KeyCatalog.characters).flatMap { it.keys }.toSet()
        check(all.filter { it !in known })
    }

    @Test fun difficultTexts() {
        val texts = listOf("a|b", "|", "\\", "\\\\", "a\\|", "space", "shift", "delete", "copy", "enter", "$$$", "$$$1", "!code/5", "!icon/copy", "!",
            "me@example.com", "ctrl", "hello world", ",", "%", "#", "\"", "'", "a,b", "👨‍👩‍👧", "https://example.com/a?b=c", "timestamp", ":-)", "Ab", "ß")
        check(texts.map { CatalogKey(KeyAction.ofText(it, if (it.length > 12) it.take(8) + "…" else null)) })
        assertNull(KeyAction("shift").text)
        assertEquals("shift", KeyAction.ofText("shift").text)
    }

    @Test fun repeat() {
        val s = DesignStore.save(ime, english, DesignPage.LETTERS, listOf(listOf(DesignKey(KeyAction("x"), popups = listOf("⟳|!code/${KeyCode.KEY_REPEAT}")))))
        assertTrue(build(s, KeyboardElement.ALPHABET).real().single().isRepeatable)
    }

    @Test fun shiftKinds() {
        // , has < only when the user pressed shift, a letter also at the start of a sentence. Small letters stay small
        val s = DesignStore.save(ime, english, DesignPage.LETTERS, listOf(listOf(
            DesignKey(KeyAction(","), shifted = KeyAction("<")), DesignKey(KeyAction("a"), shifted = KeyAction("ä")), DesignKey(KeyAction("b")))))
        fun labels(e: KeyboardElement) = build(s, e).real().map { it.label }
        assertEquals(listOf(",", "a", "b"), labels(KeyboardElement.ALPHABET))
        assertEquals(listOf(",", "ä", "B"), labels(KeyboardElement.ALPHABET_AUTOMATIC_SHIFTED))
        assertEquals(listOf("<", "ä", "B"), labels(KeyboardElement.ALPHABET_MANUAL_SHIFTED))
    }

    @Test fun logic() {
        fun found(term: String) = KeyCatalog.search(ime, term).take(8).mapNotNull { it.action.text }
        assertTrue("⋅" in found("conjunction") && "∧" in found("conjunction"))
        assertTrue("≡" in found("iff") && "≡" in found("if and only if"))
        assertTrue("⊃" in found("if then"), "${found("if then")}")
        assertEquals("∴", found("therefore").first())
        listOf("∧", "∨", "¬", "→", "↔", "∀", "∃", "∈", "∴", "⋅", "∼", "⊃", "≡", "∃!").forEach { symbol ->
            assertTrue(KeyCatalog.all(ime).any { g -> g.keys.any { it.action.text == symbol && it.meaning != null } }, symbol)
        }
        // an arrow on the keyboard is still called an arrow
        assertEquals("→", KeyCatalog.name(ime, KeyAction("→")))
    }

    @Test fun characterSearch() {
        fun first(term: String) = KeyCatalog.searchCharacters(ime, term).firstOrNull()?.action?.text
        assertEquals("é", first("e acute"))
        assertEquals("√", first("square root"))
        assertEquals("€", first("U+20AC"))
        assertEquals("€", first("euro"))
        assertEquals("≠", first("not equal"))
        assertEquals("∀", first("∀"))
        assertTrue("→" in KeyCatalog.searchCharacters(ime, "arrow").take(4).map { it.action.text })
        assertTrue("→" in KeyCatalog.searchCharacters(ime, "implies").take(4).map { it.action.text })
        assertTrue(KeyCatalog.searchCharacters(ime, "copy").all { it.action.text != null }) // no functions
        val groups = KeyCatalog.characterGroups(ime)
        assertTrue(groups.flatMap { it.keys }.none { it.action.text == null || it.action.text == "a" })
        groups.flatMap { it.keys }.forEach { assertTrue(KeyCatalog.describe(ime, it).isNotEmpty()) }
        listOf("√", "é", "\u00A0", "ा", "∃!").forEach { assertEquals(it, KeyCatalog.ofText(it).action.text) }
        val recent = helium314.keyboard.keyboard.emoji.RecentCharacters
        listOf("√", "\u00A0", "√").forEach { recent.add(ime, KeyCatalog.ofText(it)) }
        assertEquals(listOf("√", "\u00A0"), recent.get(ime).map { it.action.text })
    }

    @Test fun addedLanguages() {
        fun group(name: String) = KeyCatalog.all(ime).firstOrNull { it.title(ime) == name }?.keys?.mapNotNull { it.action.text }
        val german = subtype("de", "qwertz")
        val hindi = subtype("hi", "hindi")
        val before = SubtypeSettings.getEnabledSubtypes(false).toList()
        try {
            SubtypeSettings.addEnabledSubtype(prefs, german)
            assertNull(group("Hindi"))
            assertTrue(group("German")!!.containsAll(listOf("ä", "ö", "ü", "ß")), "${group("German")}")
            SubtypeSettings.addEnabledSubtype(prefs, hindi)
            assertTrue(group("Hindi")!!.containsAll(listOf("क", "ा", "१")), "${group("Hindi")}")
            check(KeyCatalog.languages(ime).flatMap { it.keys })
        } finally {
            listOf(german, hindi).filter { it !in before }.forEach { SubtypeSettings.removeEnabledSubtype(ime, it) }
        }
    }

    @Test fun tabs() {
        val all = KeyCatalog.all(ime)
        // every tab has something, and what the user doesn't need is only in the alphabets
        KeyTab.entries.filter { it != KeyTab.COMMON }.forEach { tab -> assertTrue(all.any { it.tab == tab && !it.isMore }, "$tab") }
        assertTrue(all.filter { it.isMore }.let { more -> more.size > 5 && more.all { it.tab == KeyTab.LETTERS } })
        assertTrue(all.filter { g -> g.keys.any { it.action.text == "😀" } }.all { it.tab == KeyTab.EMOJIS })
        assertEquals("a", KeyCatalog.forTab(all, KeyTab.LETTERS).first().keys.first().action.label)
        assertTrue(KeyCatalog.forTab(all, KeyTab.LETTERS).none { g -> g.keys.any { it.action.text == "½" } })
        assertEquals("1", KeyCatalog.forTab(all, KeyTab.SYMBOLS).first().keys.first().action.label)
        // nothing is lost
        val shown = KeyTab.entries.flatMap { KeyCatalog.forTab(all, it) }.flatMap { it.keys }.mapTo(HashSet()) { it.action }
        assertEquals(emptyList(), all.flatMap { it.keys }.map { it.action }.filter { it !in shown })
        assertEquals(12, KeyCatalog.common.keys.filter { it.name != null }.distinctBy { it.action }.size)
        check(KeyCatalog.common.keys)
    }

    @Test fun recentKeys() {
        prefs.edit { remove(RecentKeys.PREF) }
        assertEquals(emptyList(), KeyCatalog.recent(prefs).keys)
        val mail = KeyAction.ofText("a:b|c@example.com", "Mail")
        val f5 = KeyCatalog.search(ime, "f5").first().action
        listOf(mail, f5, KeyAction("€"), KeyAction("copy"), mail, KeyAction("section_3")).forEach { RecentKeys.add(prefs, it) }
        assertEquals(listOf(mail, KeyAction("€"), f5), KeyCatalog.recent(prefs).keys.map { it.action })
        assertTrue(KeyCatalog.recent(prefs).keys.last().isSmall)
        repeat(30) { RecentKeys.add(prefs, KeyAction("$it")) }
        assertEquals(8, KeyCatalog.recent(prefs).keys.size)
        assertEquals(12, RecentKeys.get(prefs).size)
        prefs.edit { putString(RecentKeys.PREF, "nonsense") }
        assertEquals(emptyList(), RecentKeys.get(prefs))
        prefs.edit { remove(RecentKeys.PREF) }
    }

    @Test fun fastSearch() {
        fun found(term: String) = KeyCatalog.searchFunctions(ime, term).map { it.action.label }
        assertEquals(setOf("left", "right", "up", "down"), found("arrow").take(4).toSet())
        assertEquals("copy", found("copy").first())
        // same order as in the full result, so nothing jumps
        val full = KeyCatalog.search(ime, "arrow").map { it.action.label }
        assertEquals(found("arrow"), full.take(found("arrow").size))
    }

    @Test fun search() {
        fun first(term: String) = KeyCatalog.search(ime, term).firstOrNull()?.action
        assertEquals("copy", first("copy")?.label)
        assertEquals("esc", first("esc")?.label)
        assertEquals("esc", first("escape")?.label)
        assertEquals("€", first("euro sign")?.text)
        assertEquals("€", first("€")?.text)
        assertEquals("€", first("U+20ac")?.text)
        assertEquals("shift", first("shift")?.label)
        assertTrue(KeyCatalog.search(ime, "heart").size > 10)
        assertEquals("F5", first("f5")?.label)
        assertTrue(KeyCatalog.search(ime, "snowman").any { it.action.text == "☃" })
        assertTrue(KeyCatalog.search(ime, "xqzy").isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class DesignerEditTest : DesignerTestBase() {
    private fun k(label: String, width: Float = 0.1f) = DesignKey(KeyAction(label), width)
    private val rows = listOf(listOf(k("a"), k("b"), k("c")), listOf(k("d", 0.2f), k("space", -1f)), listOf(k("e")))
    private fun Rows.text() = joinToString("/") { r -> r.joinToString("") { it.action?.label ?: "_" } }

    @Test fun placesAreThoseOfTheKeyboard() {
        val english = subtype("en-US", "qwerty")
        val layouts = listOf(rows, listOf(List(14) { k("x") }), listOf(listOf(k("a", 0.7f), k("b", 0.6f), DesignKey(null, 0.1f), k("c", -1f))),
            listOf(listOf(k("a", -1f), k("b", -1f), k("c", 0.05f))), DesignStore.load(ime, english, DesignPage.LETTERS))
        layouts.forEach { layout ->
            val s = DesignStore.save(ime, english, DesignPage.LETTERS, layout)
            val built = build(s, KeyboardElement.ALPHABET)
            val expected = layout.flatMap { row -> LayoutDesign.places(row).filterIndexed { i, _ -> !row[i].isGap } }
            built.real().zip(expected).forEach { (key, place) ->
                val center = (key.x + key.width / 2f) / 1080
                assertTrue(abs(center - (place.x + place.width / 2)) < 0.01f, "${key.label} $center $place")
            }
            assertEquals(expected.size, built.real().size)
            DesignStore.reset(ime, s, DesignPage.LETTERS)
        }
    }

    @Test fun move() {
        fun move(from: Position, to: Drop) = LayoutDesign.move(rows, from, to).also { (new, at) ->
            assertEquals(rows[from.row][from.index].action, LayoutDesign.key(new, at)?.action) }.first.text()
        assertEquals("bac/dspace/e", move(Position(0, 0), Drop.Before(Position(0, 2))))
        assertEquals("bca/dspace/e", move(Position(0, 0), Drop.Before(Position(0, 3))))
        assertEquals("cab/dspace/e", move(Position(0, 2), Drop.Before(Position(0, 0))))
        assertEquals("bc/daspace/e", move(Position(0, 0), Drop.Before(Position(1, 1))))
        assertEquals("abc/despace", move(Position(2, 0), Drop.Before(Position(1, 1))))
        assertEquals("ebc/dspace/a", move(Position(0, 0), Drop.Swap(Position(2, 0))))
        assertEquals("a/bc/dspace/e", move(Position(0, 0), Drop.NewRow(0)))
        assertEquals("e/abc/dspace", move(Position(2, 0), Drop.NewRow(0)))
        val single = listOf(listOf(k("a")), listOf(k("b"), k("c")))
        val (new, at) = LayoutDesign.move(single, Position(0, 0), Drop.Before(Position(1, 1)))
        assertEquals("bac", new.text()); assertEquals(Position(0, 1), at)
        val swapped = LayoutDesign.swap(rows, Position(0, 0), Position(1, 0))
        assertEquals(0.1f, swapped[0][0].width); assertEquals(0.2f, swapped[1][0].width)
    }

    @Test fun stepsAndWidths() {
        fun step(from: Position, d: LayoutDesign.Direction) = LayoutDesign.step(rows, from, d)?.let { (new, at) ->
            assertEquals(rows[from.row][from.index].action, LayoutDesign.key(new, at)?.action); new.text() }
        assertEquals("bac/dspace/e", step(Position(0, 0), LayoutDesign.Direction.RIGHT))
        assertEquals("acb/dspace/e", step(Position(0, 2), LayoutDesign.Direction.LEFT))
        assertNull(step(Position(0, 0), LayoutDesign.Direction.LEFT))
        assertNull(step(Position(0, 2), LayoutDesign.Direction.RIGHT))
        assertEquals("a/bc/dspace/e", step(Position(0, 0), LayoutDesign.Direction.UP))
        assertEquals("bc/dspacea/e".length, step(Position(0, 0), LayoutDesign.Direction.DOWN)!!.length)
        assertEquals("abc/dspacee", step(Position(2, 0), LayoutDesign.Direction.UP)!!.replace("dspacee", "dspacee").replace("despace", "dspacee"))
        assertNull(step(Position(2, 0), LayoutDesign.Direction.DOWN))
        val even = LayoutDesign.sameWidth(listOf(listOf(k("a", 0.3f), DesignKey(null, 0.2f), k("b", -1f))), 0)
        assertEquals(listOf(0.4f, 0.2f, 0.4f), even[0].map { it.width })
    }

    @Test fun dropAt() {
        // the first row starts at 0.35
        assertEquals(Drop.Swap(Position(0, 1)), LayoutDesign.dropAt(rows, Position(1, 0), 0.5f, 0.5f))
        assertEquals(Drop.Before(Position(0, 1)), LayoutDesign.dropAt(rows, Position(1, 0), 0.46f, 0.5f))
        assertEquals(Drop.Before(Position(0, 3)), LayoutDesign.dropAt(rows, Position(1, 0), 0.99f, 0.5f))
        assertEquals(Drop.NewRow(3), LayoutDesign.dropAt(rows, Position(0, 0), 0.5f, 3.5f))
        assertEquals(Drop.NewRow(0), LayoutDesign.dropAt(rows, Position(0, 0), 0.5f, -0.5f))
        assertNull(LayoutDesign.dropAt(rows, Position(0, 1), 0.5f, 0.5f))
        assertNull(LayoutDesign.dropAt(rows, Position(0, 1), 0.46f, 0.5f))
        assertNull(LayoutDesign.dropAt(rows, Position(2, 0), 0.5f, 3.5f))
        val full = listOf(List(20) { k("x") }, listOf(k("a")))
        (0..20).forEach { assertTrue(LayoutDesign.dropAt(full, Position(1, 0), it / 20f, 0.5f) !is Drop.Before) }
        val many = List(8) { listOf(k("a"), k("b")) }
        assertNull(LayoutDesign.dropAt(many, Position(0, 0), 0.5f, 9f))
    }

    @Test fun missingKeys() {
        val english = subtype("en-US", "qwerty")
        DesignPage.standard.forEach { page ->
            assertEquals(emptyList(), LayoutDesign.missingKeys(DesignStore.load(ime, english, page), page == DesignPage.LETTERS))
        }
        assertEquals(listOf("delete", "action", "shift", "symbol_alpha"), LayoutDesign.missingKeys(rows, true))
    }

    private fun showNumberRow(show: Boolean) = prefs.edit { putBoolean(Settings.PREF_SHOW_NUMBER_ROW, show) }
    private fun isShown() = prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, helium314.keyboard.latin.settings.Defaults.PREF_SHOW_NUMBER_ROW)
    private fun InputMethodSubtype.labels(element: KeyboardElement = KeyboardElement.ALPHABET) = build(this, element).real().map { it.label }
    private val digits = "1234567890".map { it.toString() }

    /** keyboard and designer have to show the same */
    private fun checkNumberRow(s: InputMethodSubtype, page: DesignPage, shown: Boolean) {
        val labels = s.labels(page.element)
        assertEquals(shown, labels.take(10) == digits, "$page $labels")
        val rows = DesignStore.load(ime, s, page)
        assertEquals(shown, LayoutDesign.numberRow(rows) == 0)
        assertEquals(rows.flatten().count { !it.isGap }, labels.size)
        assertEquals(rows.size, build(s, page.element).real().map { it.y }.distinct().size)
    }

    private fun shiftSymbols(on: Boolean) = prefs.edit { putBoolean(Settings.PREF_NUMBER_ROW_SHIFT_SYMBOLS, on) }
    private fun saveAsIs(s: InputMethodSubtype, page: DesignPage) = DesignStore.save(ime, s, page, DesignStore.load(ime, s, page))

    @Test fun numberRowIsARowLikeOthers() {
        val german = subtype("de", "qwertz+")
        var s = subtype("en-US", "qwerty")
        build(s, KeyboardElement.ALPHABET)
        val all = DesignStore.load(ime, s, DesignPage.LETTERS)
        assertEquals(digits, all.first().map { it.action?.text })
        // removing it changes only this keyboard
        s = DesignStore.save(ime, s, DesignPage.LETTERS, LayoutDesign.removeRow(all, 0))
        assertTrue(isShown())
        checkNumberRow(s, DesignPage.LETTERS, false)
        assertTrue(!DesignStore.hasNumberRow(ime, s))
        assertTrue(DesignStore.hasNumberRow(ime, german))
        checkNumberRow(german, DesignPage.LETTERS, true)
        checkNumberRow(s, DesignPage.SYMBOLS, true)
        checkNumberRow(s, DesignPage.MORE_SYMBOLS, true)
        // and back, also at another place
        val usual = DesignStore.usualNumberRow(ime, s, DesignPage.LETTERS)
        s = DesignStore.save(ime, s, DesignPage.LETTERS, listOf(usual) + DesignStore.load(ime, s, DesignPage.LETTERS))
        checkNumberRow(s, DesignPage.LETTERS, true)
        s = DesignStore.save(ime, s, DesignPage.LETTERS, all.drop(1).toMutableList().apply { add(1, all.first()) })
        assertEquals("q", s.labels().first())
        assertEquals(digits, s.labels().drop(10).take(10))
        assertTrue(DesignStore.hasNumberRow(ime, s))
    }

    @Test fun designsDontFollowTheOldSetting() {
        listOf(false, true).forEach { atStart ->
            showNumberRow(atStart)
            var s = subtype("en-US", "qwerty")
            DesignPage.standard.forEach { page -> build(s, page.element); s = saveAsIs(s, page) }
            val before = DesignPage.standard.map { s.labels(it.element) }
            showNumberRow(!atStart)
            assertEquals(before, DesignPage.standard.map { s.labels(it.element) })
            assertEquals(!atStart, isShown())
            DesignPage.standard.forEach { s = DesignStore.reset(ime, s, it) }
        }
    }

    @Test fun shiftSymbolsWorkWithDesign() {
        val symbols = "!@#$%^&*()".map { it.toString() }
        val shifted = listOf(KeyboardElement.ALPHABET_MANUAL_SHIFTED, KeyboardElement.ALPHABET_SHIFT_LOCKED)
        val original = subtype("en-US", "qwerty")
        listOf(false, true).forEach { atStart ->
            shiftSymbols(atStart)
            build(original, KeyboardElement.ALPHABET)
            var s = saveAsIs(original, DesignPage.LETTERS)
            listOf(!atStart, atStart).forEach { on ->
                shiftSymbols(on)
                shifted.forEach { assertEquals(if (on) symbols else digits, s.labels(it).take(10), "$it") }
                assertEquals(digits, s.labels(KeyboardElement.ALPHABET_AUTOMATIC_SHIFTED).take(10))
            }
            // the row was changed: 1 has something else for shift, 2 and 3 are swapped, 0 is another key
            val rows = DesignStore.load(ime, s, DesignPage.LETTERS)
            val top = rows.first().toMutableList()
            top[0] = top[0].copy(shifted = KeyAction("¡"))
            top[1] = rows.first()[2]; top[2] = rows.first()[1]
            top[9] = top[9].withAction(KeyAction("€"))
            s = DesignStore.save(ime, s, DesignPage.LETTERS, listOf<List<DesignKey>>(top) + rows.drop(1))
            shiftSymbols(true)
            shifted.forEach { assertEquals(listOf("¡", "#", "@", "$"), s.labels(it).take(4)); assertEquals("€", s.labels(it)[9]) }
            shiftSymbols(false)
            shifted.forEach { assertEquals(listOf("¡", "3", "2", "4"), s.labels(it).take(4)) }
            DesignStore.reset(ime, s, DesignPage.LETTERS)
        }
        shiftSymbols(false)
    }

    /** hold 1 for !, also in designs where the number row was not changed */
    @Test fun holdNumbersForSymbols() {
        val symbols = "!@#$%^&*()".map { it.toString() }
        val original = subtype("en-US", "qwerty")
        fun check(s: InputMethodSubtype) = build(s, KeyboardElement.ALPHABET).real().take(10).let { keys ->
            assertEquals(digits, keys.map { it.label })
            assertEquals(symbols, keys.map { it.hintLabel })
            assertEquals(symbols, keys.map { it.popupKeys!!.first().mLabel })
            assertTrue(keys.first().popupKeys!!.map { it.mLabel }.containsAll(listOf("¹", "½")))
        }
        check(original)
        assertEquals(symbols, DesignStore.load(ime, original, DesignPage.LETTERS).first().map { it.popups.first() })
        // saved before the symbols were there
        val s = saveAsIs(original, DesignPage.LETTERS)
        val old = DesignStore.load(ime, s, DesignPage.LETTERS).mapIndexed { i, row -> if (i > 0) row else row.map { it.copy(popups = it.popups.drop(1)) } }
        val file = LayoutUtilsCustom.getLayoutFiles(LayoutType.MAIN, ime).single()
        file.writeText(LayoutDesign.write(old, "qwerty", LayoutDesign.NumberRowMode.USUAL))
        check(s)
        // changed by the user: stays
        file.writeText(LayoutDesign.write(old, "qwerty", LayoutDesign.NumberRowMode.OWN))
        assertEquals("¹", build(s, KeyboardElement.ALPHABET).real().first().popupKeys!!.first().mLabel)
    }

    /** made by versions where the number row was switched by a setting: nothing changes for them */
    @Test fun numberRowOfMarkedDesigns() {
        val s = DesignStore.save(ime, subtype("en-US", "qwerty"), DesignPage.LETTERS, DesignStore.load(ime, subtype("en-US", "qwerty"), DesignPage.LETTERS))
        val rows = DesignStore.load(ime, s, DesignPage.LETTERS)
        val file = LayoutUtilsCustom.getLayoutFiles(LayoutType.MAIN, ime).single()
        listOf(LayoutDesign.NumberRowMode.STANDARD, LayoutDesign.NumberRowMode.CUSTOM).forEach { mode ->
            listOf(rows, rows.drop(1)).forEach { saved ->
                file.writeText(LayoutDesign.write(saved, "qwerty", mode))
                listOf(false, true).forEach { show ->
                    showNumberRow(show)
                    checkNumberRow(s, DesignPage.LETTERS, show)
                    assertEquals(show, DesignStore.hasNumberRow(ime, s))
                }
            }
        }
        // after saving it's a row like others
        assertEquals(s, saveAsIs(s, DesignPage.LETTERS))
        showNumberRow(false)
        checkNumberRow(s, DesignPage.LETTERS, true)
    }

    @Test fun numberRowOfOldDesigns() {
        // saved before the setting had an effect, without a mark
        showNumberRow(false)
        val s = DesignStore.save(ime, subtype("en-US", "qwerty"), DesignPage.LETTERS, rows)
        LayoutUtilsCustom.getLayoutFiles(LayoutType.MAIN, ime).single().writeText(LayoutDesign.write(rows, "qwerty"))
        showNumberRow(true)
        checkNumberRow(s, DesignPage.LETTERS, true)
        // digits that are always there
        showNumberRow(false)
        var pc = subtype("en-US", "pcqwerty")
        val before = pc.labels()
        pc = DesignStore.save(ime, pc, DesignPage.LETTERS, DesignStore.load(ime, pc, DesignPage.LETTERS))
        assertTrue(!isShown())
        assertEquals(before, pc.labels())
        // another symbol page than the setting says
        val without = DesignStore.load(ime, s, DesignPage.SYMBOLS).drop(1)
        val s2 = DesignStore.save(ime, s, DesignPage.SYMBOLS, without)
        assertTrue(!isShown())
        showNumberRow(true)
        checkNumberRow(s2, DesignPage.SYMBOLS, false)
    }

    @Test fun commaInEmailFields() {
        val english = subtype("en-US", "qwerty")
        val s = DesignStore.save(ime, english, DesignPage.LETTERS, DesignStore.load(ime, english, DesignPage.LETTERS))
        assertTrue(build(s, KeyboardElement.ALPHABET, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS).real().any { it.label == "@" })
        assertTrue(build(s, KeyboardElement.ALPHABET).real().any { it.label == "," })
    }

    @Test fun savingKeepsLanguages() {
        // nothing enabled by hand: the language of the phone is used
        prefs.edit { remove(Settings.PREF_ENABLED_SUBTYPES) }
        SubtypeSettings.reloadEnabledSubtypes(ime)
        assertEquals(emptyList(), SubtypeSettings.getEnabledSubtypes(false).map { it.toSettingsSubtype() })
        val before = SubtypeSettings.getEnabledSubtypes(true).toList()
        val selected = SubtypeSettings.getSelectedSubtype(prefs)
        val new = DesignStore.save(ime, selected, DesignPage.LETTERS, rows)
        assertNotEquals(selected, new)
        assertEquals(before.size, SubtypeSettings.getEnabledSubtypes(true).size)
        assertEquals(new.toSettingsSubtype(), SubtypeSettings.getSelectedSubtype(prefs).toSettingsSubtype())
        // again: same file
        val again = DesignStore.save(ime, new, DesignPage.LETTERS, rows.drop(1))
        assertEquals(new, again)
        assertEquals(1, LayoutUtilsCustom.getLayoutFiles(LayoutType.MAIN, ime).size)
        assertEquals(rows.drop(1), DesignStore.load(ime, again, DesignPage.LETTERS))
        val reset = DesignStore.reset(ime, again, DesignPage.LETTERS)
        assertEquals(selected.toSettingsSubtype(), reset.toSettingsSubtype())
        assertEquals(selected.toSettingsSubtype(), SubtypeSettings.getSelectedSubtype(prefs).toSettingsSubtype())
        assertEquals(before.size, SubtypeSettings.getEnabledSubtypes(true).size)
        assertNotNull(DesignStore.load(ime, reset, DesignPage.LETTERS))
    }
}
