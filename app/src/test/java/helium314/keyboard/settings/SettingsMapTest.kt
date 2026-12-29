// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.KeyboardActionListener.SwipeAction
import helium314.keyboard.latin.App
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Keeps the settings easy to find when some are added: see [SettingsMap] for how to do that. */
@RunWith(RobolectricTestRunner::class)
class SettingsMapTest {
    private val context = ApplicationProvider.getApplicationContext<App>()
    private val container by lazy { SettingsContainer(context) }

    @BeforeTest fun setUp() {
        AudioAndHapticFeedbackManager.init(context)
        context.prefs().edit { clear() }
    }

    // that no setting has two places is checked by SettingsMap itself
    @Test fun `every setting has a place, and every place a setting`() {
        val placed = SettingsMap.allPlaces.map { it.item.key }.toSet()
        assertEquals(emptySet(), container.keys - placed, "settings without a place in SettingsMap")
        assertEquals(emptySet(), placed - container.keys, "places without a setting: create it in a create...Settings function")
    }

    @Test fun `pages stay short`() {
        SettingsMap.pages.forEach { page ->
            val common = page.groups.sumOf { group -> group.items.count { it.available(context) } }
            assertTrue(common <= 18, "page ${page.id} has $common settings: move rarely needed ones to 'more', or make a new page")
            page.allGroups.forEach { assertTrue(it.items.isNotEmpty(), "empty group in ${page.id}") }
        }
        assertTrue(SettingsMap.pages.count { it.parent == null } <= 9, "too many pages on the main screen")
    }

    @Test fun `no two settings have the same name`() {
        val same = container.keys.groupBy { container[it]!!.title.lowercase() }.filter { it.value.size > 1 }
        assertEquals(emptyMap(), same)
    }

    @Test fun `what a setting needs exists and comes before it`() {
        val order = SettingsMap.allPlaces.map { it.item.key }
        SettingsMap.allPlaces.forEach { place ->
            place.item.needs.forEach { need ->
                val other = assertNotNull(SettingsMap.place(need.key), "${place.item.key} needs ${need.key}, which has no place")
                if (other.page == place.page)
                    assertTrue(order.indexOf(need.key) < order.indexOf(place.item.key), "${need.key} has to come before ${place.item.key}")
            }
        }
    }

    @Test fun `layouts of the designer have no other setting`() {
        fun key(type: LayoutType) = Settings.PREF_LAYOUT_PREFIX + type.name
        LayoutType.entries.forEach { assertNull(container[key(it)]) }
        listOf("numpad", "phone", "bottom row").forEach { term -> assertTrue(SettingsWithoutKey.DESIGNER in container.filter(term).map { it.key }, term) }
        // what was chosen before is still used
        context.prefs().edit { putString(key(LayoutType.SYMBOLS), "symbols_arabic") }
        assertEquals("symbols_arabic", Settings.readDefaultLayoutName(LayoutType.SYMBOLS, context.prefs()))
        context.prefs().edit { remove(key(LayoutType.SYMBOLS)) }
    }

    @Test fun `the language key is added in the designer`() {
        assertNull(container[Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY])
        assertNull(container[Settings.PREF_LANGUAGE_SWITCH_KEY]) // it always switches the language
        assertTrue(SettingsWithoutKey.DESIGNER in container.filter("show language key").take(3).map { it.key })
    }

    @Test fun `extra keys are added in the designer`() {
        listOf(Settings.PREF_SHOW_NUMBER_ROW, Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS,
            Settings.PREF_SHOW_EMOJI_KEY, Settings.PREF_SHOW_DPAD_KEY).forEach { assertNull(container[it]) }
        listOf("number row", "emoji key", "arrow keys").forEach { term ->
            assertTrue(SettingsWithoutKey.DESIGNER in container.filter(term).take(3).map { it.key }, "$term: ${container.filter(term).map { it.key }}")
        }
    }

    @Test fun `symbols with shift are only offered with a number row`() {
        val item = SettingsMap.place(Settings.PREF_NUMBER_ROW_SHIFT_SYMBOLS)!!.item
        assertTrue(item.available(context))
        context.prefs().edit { putBoolean(Settings.PREF_SHOW_NUMBER_ROW, false) }
        assertTrue(!item.available(context))
    }

    @Test fun `the designer is on the main screen, the keys are a part of the keyboard setup`() {
        val design = SettingsMap.place(SettingsWithoutKey.DESIGNER)!!.page
        assertNull(design.parent)
        assertEquals(SettingsDestination.Designer, design.opens)
        assertEquals(SettingsMap.LANGUAGES, SettingsMap.page(SettingsMap.KEYS)!!.parent)
        assertEquals(SettingsMap.LANGUAGES, SettingsMap.place(SettingsWithoutKey.KEYS)!!.page.id)
    }

    @Test fun `the speed of the language model is kept`() {
        val file = java.io.File(context.noBackupFilesDir, "language_model_speed.txt")
        file.writeText("12 34.5 78")
        assertEquals(SmartCorrect.Speed(12, 34.5, 78), SmartCorrect.speed(context))
    }

    @Test fun `sub pages have a parent page`() =
        SettingsMap.pages.forEach { page -> page.parent?.let { assertNotNull(SettingsMap.page(it)) } }

    @Test fun `settings are shown when what they need is switched on`() {
        val revise = SettingsMap.place(SmartCorrect.PREF_REVISE)!!.item
        assertNull(revise.firstUnmetNeed(context.prefs()))
        context.prefs().edit { putBoolean(SmartCorrect.PREF_NEURAL, false) }
        assertEquals(SmartCorrect.PREF_NEURAL, revise.firstUnmetNeed(context.prefs())?.key)
        context.prefs().edit { putBoolean(Settings.PREF_AUTO_CORRECTION, false) }
        assertEquals(Settings.PREF_AUTO_CORRECTION, revise.firstUnmetNeed(context.prefs())?.key)
    }

    @Test fun `search finds settings by everyday words`() {
        fun top(query: String, n: Int = 3) = container.filter(query).take(n).map { it.key }
        fun check(query: String, key: String, n: Int = 3) = assertTrue(key in top(query, n), "$query: ${top(query, 8)}")
        listOf("autocorrect", "auto-correct", "Auto correct").forEach { check(it, Settings.PREF_AUTO_CORRECTION, 1) }
        check("click", Settings.PREF_SOUND_ON)
        check("dark", Settings.PREF_THEME_DAY_NIGHT)
        check("glide", Settings.PREF_GESTURE_INPUT)
        check("swear", Settings.PREF_BLOCK_POTENTIALLY_OFFENSIVE)
        check("ai", SmartCorrect.PREF_NEURAL)
        check("smart autocorrect", Settings.PREF_AUTO_CORRECTION)
        check("bigger", Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX)
        check("keyboard height", Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX, 1)
        check("backup", SettingsWithoutKey.BACKUP_SAVE, 2)
        check("restore", SettingsWithoutKey.BACKUP_LOAD, 1)
        check("bluetooth", SettingsWithoutKey.PHYSICAL_KEYBOARD)
        check("hidden features", SettingsWithoutKey.TIPS)
        check("log", SettingsWithoutKey.SAVE_LOG)
        check("version", SettingsWithoutKey.VERSION)
        check("spacebar cursor", Settings.PREF_SPACE_HORIZONTAL_SWIPE)
        check("personal dictionary", SettingsWithoutKey.MY_WORDS, 1)
        check("dictionary", SettingsWithoutKey.LANGUAGES)
        check("forget", SettingsWithoutKey.SMART_CORRECT_RESET)
        check("learned words", SettingsWithoutKey.SMART_CORRECT_STATUS)
        check("long press time", Settings.PREF_KEY_LONGPRESS_TIMEOUT)
        assertEquals(emptyList(), top("xyzzy"))
    }

    @Test fun `every setting is found by its name`() = container.keys.forEach { key ->
        val setting = container[key]!!
        if (SettingsMap.place(key)!!.item.available(context))
            assertTrue(key in container.filter(setting.title).take(2).map { it.key }, setting.title)
    }

    @Test fun `a space bar choice that was removed counts as the default`() {
        context.prefs().edit { putString(Settings.PREF_SPACE_HORIZONTAL_SWIPE, "TOGGLE_NUMPAD"); putString(Settings.PREF_SPACE_VERTICAL_SWIPE, "TOGGLE_DPAD") }
        assertEquals(SwipeAction.MOVE_CURSOR, Settings.readHorizontalSpaceSwipe(context.prefs()))
        assertEquals(SwipeAction.NONE, Settings.readVerticalSpaceSwipe(context.prefs()))
    }
}
