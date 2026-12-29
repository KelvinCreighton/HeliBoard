// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import android.content.SharedPreferences
import android.os.Looper
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.App
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.database.Database
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.shortcuts.TextShortcut
import helium314.keyboard.latin.shortcuts.TextShortcuts
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.getEnabledToolbarKeys
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.setToolbarKeyEnabled
import helium314.keyboard.latin.utils.upgradeToolbarPrefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Each profile has to be like its own app: nothing may get from one into another. */
@RunWith(RobolectricTestRunner::class)
class ProfilesTest {
    private val context = ApplicationProvider.getApplicationContext<App>()
    private val prefs get() = context.prefs()

    /** any of the settings that are the same in all profiles */
    private val SHARED = "gesture_data_test"

    /** like after a restart of the app */
    private fun restart() {
        DeviceProtectedUtils::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        context.prefs()
    }

    @BeforeTest fun setUp() {
        AudioAndHapticFeedbackManager.init(context)
        restart()
        SmartCorrect.init(context)
        // it is a singleton that still has the app of the previous test
        SmartCorrect::class.java.getDeclaredField("appContext").apply { isAccessible = true }.set(SmartCorrect, context)
        SmartCorrect.changeProfile { }
        // left over from earlier tests, with their files
        Profiles.listeners.clear()
        Database.closeInstance()
    }

    @AfterTest fun cleanUp() {
        ProfileSwitcher.switchTo(context, Profiles.all.first().id)
    }

    private fun switchTo(profile: Profile) = ProfileSwitcher.switchTo(context, profile.id)
    private val first get() = Profiles.all.first { it.id == Profiles.FIRST }

    @Test fun `there is one profile at first, with the settings from before`() {
        assertEquals(listOf(Profile(Profiles.FIRST)), Profiles.all)
        prefs.edit { putString("a", "b") }
        assertEquals("b", DeviceProtectedUtils.getFirstProfilePreferences(context).getString("a", null))
        assertEquals(context.filesDir, Profiles.filesDir(context))
    }

    @Test fun `shared settings from before profiles are kept`() {
        DeviceProtectedUtils.openPreferences(context, "_global").edit(commit = true) { clear() }
        DeviceProtectedUtils.getFirstProfilePreferences(context).edit(commit = true) { putBoolean(Settings.PREF_SHOW_SETUP_WIZARD_ICON, false) }
        restart()
        assertFalse(prefs.getBoolean(Settings.PREF_SHOW_SETUP_WIZARD_ICON, true))
        switchTo(Profiles.add(context, "Work"))
        assertFalse(prefs.getBoolean(Settings.PREF_SHOW_SETUP_WIZARD_ICON, true))
    }

    @Test fun `settings are separate, except for the shared ones`() {
        prefs.edit { putBoolean(Settings.PREF_SHOW_NUMBER_ROW, true); putInt(SHARED, 30) }
        TextShortcuts.change(prefs, null, TextShortcut("brb", "be right back"))
        val work = Profiles.add(context, "Work")
        switchTo(work)
        assertFalse(prefs.contains(Settings.PREF_SHOW_NUMBER_ROW))
        assertTrue(TextShortcuts.read(prefs).isEmpty())
        assertEquals(30, prefs.getInt(SHARED, 0))
        prefs.edit { putInt(SHARED, 31); putString("only", "work") }
        assertEquals("work", prefs.all["only"])
        switchTo(first)
        assertTrue(prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, false))
        assertEquals(31, prefs.getInt(SHARED, 0))
        assertNull(prefs.getString("only", null))
        assertEquals("be right back", TextShortcuts.read(prefs).all.single().text)
    }

    @Test fun `clearing settings only clears those of the profile`() {
        prefs.edit { putInt(SHARED, 30); putString("a", "b") }
        prefs.edit { clear() }
        assertEquals(setOf(SHARED), prefs.all.keys - Settings.PREF_EMOJI_MAX_SDK)
    }

    @Test fun `listeners notice changes in all profiles and the switch itself`() {
        shadowOf(Looper.getMainLooper()).idle() // some are changed when the app starts
        val keys = mutableListOf<String?>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != Settings.PREF_EMOJI_MAX_SDK) keys.add(key) // set in background when the app starts
        }
        val kept = prefs // like the many places that keep it
        kept.registerOnSharedPreferenceChangeListener(listener)
        kept.edit { putString("a", "b") }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf<String?>("a"), keys)
        keys.clear()
        switchTo(Profiles.add(context, "Work"))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("a" in keys)
        keys.clear()
        kept.edit { putString("c", "d"); putInt(SHARED, 29) }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(setOf<String?>("c", SHARED), keys.toSet())
        assertEquals("d", context.prefs().getString("c", null))
    }

    @Test fun `learned words are separate, also if they were not saved yet`() {
        SmartCorrect.addWord(context, "heliboard")
        SmartCorrect.onAutoCorrected("teh", "the")
        val work = Profiles.add(context, "Work")
        switchTo(work)
        assertEquals(emptyList(), SmartCorrect.learnedWords(context))
        assertEquals(emptyList(), SmartCorrect.corrections(context))
        SmartCorrect.addWord(context, "invoice")
        SmartCorrect.flush()
        switchTo(first)
        assertEquals(listOf("heliboard"), SmartCorrect.learnedWords(context).map { it.first })
        assertEquals(1, SmartCorrect.corrections(context).size)
        SmartCorrect.flush()
        switchTo(work)
        assertEquals(listOf("invoice"), SmartCorrect.learnedWords(context).map { it.first })
    }

    @Test fun `learned words can be moved to another profile with the file`() {
        SmartCorrect.addWord(context, "heliboard")
        val file = java.io.ByteArrayOutputStream().also { SmartCorrect.exportLearned(context, it) }.toByteArray()
        switchTo(Profiles.add(context, "Work"))
        assertTrue(SmartCorrect.importLearned(context, file.inputStream()))
        assertEquals(listOf("heliboard"), SmartCorrect.learnedWords(context).map { it.first })
        SmartCorrect.resetAll()
        switchTo(first)
        assertEquals(listOf("heliboard"), SmartCorrect.learnedWords(context).map { it.first })
    }

    @Test fun `clipboard, files and personal words are separate`() {
        ClipboardDao.getInstance(context)!!.addClip(System.currentTimeMillis(), true, "private")
        File(Profiles.filesDir(context), "blacklists").apply { mkdirs() }.resolve("en.txt").writeText("word")
        val work = Profiles.add(context, "Work")
        switchTo(work)
        assertEquals(0, ClipboardDao.getInstance(context)!!.count())
        assertFalse(File(Profiles.filesDir(context), "blacklists").exists())
        assertFalse(Profiles.filesDir(context)!!.startsWith(context.filesDir)) // or it would be in the backup of the first
        ClipboardDao.getInstance(context)!!.addClip(System.currentTimeMillis(), true, "office")
        assertTrue(PersonalWords.add(context, PersonalWord("invoice", locale = "en_US")))
        assertEquals("en_US", PersonalWords.getAll(context).single().locale)
        val home = Profiles.add(context, "Home")
        switchTo(home)
        assertEquals(emptyList(), PersonalWords.getAll(context))
        switchTo(first)
        assertEquals("private", ClipboardDao.getInstance(context)!!.getAll().single().text)
        switchTo(work)
        assertEquals("office", ClipboardDao.getInstance(context)!!.getAll().single().text)
        assertEquals("invoice", PersonalWords.getAll(context).single().word)
        assertTrue(PersonalWords.delete(context, PersonalWords.getAll(context).single()))
        assertEquals(emptyList(), PersonalWords.getAll(context))
    }

    @Test fun `deleting one of my words keeps those that only look the same`() {
        switchTo(Profiles.add(context, "Work"))
        val words = listOf(PersonalWord("Acme"), PersonalWord("Acme", locale = "de"), PersonalWord("Acme", shortcut = "ac"),
            PersonalWord("Acme", shortcut = ""), PersonalWord("Acme", 100), PersonalWord("acme"))
        words.forEach { assertTrue(PersonalWords.add(context, it)) }
        assertEquals(words, PersonalWords.getAll(context))
        assertTrue(PersonalWords.delete(context, words[1]))
        assertTrue(PersonalWords.delete(context, words[2]))
        assertEquals(words - words[1] - words[2], PersonalWords.getAll(context))
        assertFalse(PersonalWords.delete(context, words[1])) // not there any more
    }

    @Test fun `forgetting removes everything learned, only in this profile, and keeps my words`() {
        fun history(language: String) = File(Profiles.filesDir(context), "UserHistoryDictionary.$language.dict")
        fun learn() {
            SmartCorrect.addWord(context, "heliboard")
            SmartCorrect.onAutoCorrected("teh", "the")
            SmartCorrect.flush()
            // a language not used right now
            history("de").apply { mkdirs() }.resolve("body").writeText("typed")
        }
        learn()
        val firstHistory = history("de")
        switchTo(Profiles.add(context, "Work"))
        learn()
        PersonalWords.add(context, PersonalWord("Acme"))
        TextShortcuts.change(prefs, null, TextShortcut("omw", "on my way"))
        var waitingDropped = false
        SmartCorrect.decoderForgetAll = { waitingDropped = true }
        try {
            SmartCorrect.forgetEverything(context)
        } finally {
            SmartCorrect.decoderForgetAll = null
        }
        assertTrue(waitingDropped)
        assertEquals(emptyList(), SmartCorrect.learnedWords(context))
        assertEquals(emptyList(), SmartCorrect.corrections(context))
        assertFalse(history("de").exists())
        assertEquals("Acme", PersonalWords.getAll(context).single().word)
        assertEquals("omw", TextShortcuts.read(prefs).all.single().shortcut)
        switchTo(first)
        assertTrue(firstHistory.exists())
        assertEquals(listOf("heliboard"), SmartCorrect.learnedWords(context).map { it.first })
        assertEquals(1, SmartCorrect.corrections(context).size)
        firstHistory.deleteRecursively()
    }

    @Test fun `a copy has everything and is separate from then on`() {
        val work = Profiles.add(context, "Work")
        switchTo(work)
        prefs.edit { putString("a", "b") }
        SmartCorrect.addWord(context, "invoice")
        ClipboardDao.getInstance(context)!!.addClip(System.currentTimeMillis(), true, "office")
        PersonalWords.add(context, PersonalWord("Acme", shortcut = "ac"))
        File(DeviceProtectedUtils.getFilesDir(context), "layouts/main").apply { mkdirs() }.resolve("custom.x.").writeText("q w e")
        Profiles.saveCurrent()
        val copy = Profiles.duplicate(context, work, "Copy")
        assertEquals(work.id, Profiles.currentId)
        prefs.edit { putString("a", "changed") }
        switchTo(copy)
        assertEquals("b", prefs.getString("a", null))
        assertEquals(listOf("invoice"), SmartCorrect.learnedWords(context).map { it.first })
        assertEquals("office", ClipboardDao.getInstance(context)!!.getAll().single().text)
        assertEquals(PersonalWord("Acme", 250, null, "ac"), PersonalWords.getAll(context).single())
        assertEquals("q w e", File(DeviceProtectedUtils.getFilesDir(context), "layouts/main/custom.x.").readText())
        SmartCorrect.resetAll()
        PersonalWords.delete(context, PersonalWords.getAll(context).single())
        switchTo(work)
        assertEquals("changed", prefs.getString("a", null))
        assertEquals(1, SmartCorrect.learnedWords(context).size)
        assertEquals(1, PersonalWords.getAll(context).size)
    }

    @Test fun `the first profile can be copied`() {
        prefs.edit { putString("a", "b"); putInt(SHARED, 30) }
        SmartCorrect.addWord(context, "heliboard")
        File(context.filesDir, "libjni_latinime.so").writeText("app file")
        Profiles.saveCurrent()
        switchTo(Profiles.duplicate(context, first, "Copy"))
        assertEquals("b", prefs.getString("a", null))
        assertEquals(listOf("heliboard"), SmartCorrect.learnedWords(context).map { it.first })
        assertFalse(File(Profiles.filesDir(context), "libjni_latinime.so").exists())
    }

    @Test fun `a deleted profile leaves nothing behind`() {
        val work = Profiles.add(context, "Work")
        switchTo(work)
        prefs.edit { putString("a", "b") }
        PersonalWords.add(context, PersonalWord("Acme"))
        SmartCorrect.addWord(context, "invoice")
        assertFailsWith<IllegalArgumentException> { Profiles.delete(context, work) }
        switchTo(first)
        Profiles.delete(context, work)
        assertEquals(listOf(first), Profiles.all)
        assertFalse(Profiles.ownDir(context, work.id).exists())
        assertTrue(Profiles.prefsOf(context, work.id).all.isEmpty())
        assertNull(prefs.getString("a", null))
    }

    @Test fun `the first profile can be deleted too`() {
        val library = File(context.filesDir, "libjni_latinime.so").apply { writeText("app file") }
        prefs.edit { putString("a", "b"); putInt(SHARED, 30) }
        SmartCorrect.addWord(context, "heliboard")
        SmartCorrect.flush()
        val old = first
        switchTo(Profiles.add(context, "Work"))
        SmartCorrect.addWord(context, "invoice")
        Profiles.delete(context, old)
        assertEquals(listOf("Work"), Profiles.all.map { it.name })
        assertFalse(File(context.filesDir, "smartcorrect").exists())
        assertTrue(library.exists())
        restart()
        assertEquals("Work", Profiles.current.name)
        assertNull(prefs.getString("a", null))
        assertEquals(30, prefs.getInt(SHARED, 0))
        assertEquals(listOf("invoice"), SmartCorrect.learnedWords(context).map { it.first })
    }

    @Test fun `names and the current profile survive a restart`() {
        val work = Profiles.add(context, " Work ")
        switchTo(work)
        prefs.edit(commit = true) { putString("a", "b") }
        Profiles.rename(work, "Office")
        assertNotNull(Profiles.nameError(context, "office"))
        assertNull(Profiles.nameError(context, "office", work))
        restart()
        assertEquals("Office", Profiles.current.name)
        assertEquals("b", prefs.getString("a", null))
        assertEquals(2, Profiles.all.size)
    }

    @Test fun `files are named after the profile`() {
        assertEquals("", Profiles.fileNamePart(context))
        switchTo(Profiles.add(context, "Work / größe: 2!"))
        assertEquals("_Work_größe_2", Profiles.fileNamePart(context))
    }

    @Test fun `the toolbar button is for all profiles`() {
        assertTrue(Profiles.isToolbarButtonShown())
        val work = Profiles.add(context, "Work")
        Profiles.showToolbarButton(context, false)
        assertFalse(Profiles.isToolbarButtonShown())
        switchTo(work)
        assertFalse(Profiles.isToolbarButtonShown())
        switchTo(Profiles.add(context, "Home"))
        assertFalse(Profiles.isToolbarButtonShown())
        Profiles.showToolbarButton(context, true)
        switchTo(first)
        assertEquals(listOf(ToolbarKey.SETTINGS, ToolbarKey.PROFILE), getEnabledToolbarKeys(prefs).take(2))
    }

    @Test fun `an update adds the button to a customized toolbar once`() {
        prefs.edit { putString(Settings.PREF_TOOLBAR_KEYS, listOf("COPY" to true, "SETTINGS" to true, "UNDO" to false, "PASTE" to true)
            .joinToString(Separators.ENTRY) { it.first + Separators.KV + it.second }) }
        upgradeToolbarPrefs(prefs)
        assertEquals(listOf(ToolbarKey.COPY, ToolbarKey.SETTINGS, ToolbarKey.PROFILE, ToolbarKey.PASTE, ToolbarKey.CHARACTER_SEARCH), getEnabledToolbarKeys(prefs))
        // someone who has the profile button hidden
        prefs.edit { putString(Settings.PREF_TOOLBAR_KEYS, listOf("SETTINGS" to true, "PROFILE" to false, "PASTE" to true)
            .joinToString(Separators.ENTRY) { it.first + Separators.KV + it.second }) }
        upgradeToolbarPrefs(prefs)
        assertEquals(listOf(ToolbarKey.SETTINGS, ToolbarKey.PASTE, ToolbarKey.CHARACTER_SEARCH), getEnabledToolbarKeys(prefs))
        prefs.edit { setToolbarKeyEnabled(prefs, ToolbarKey.CHARACTER_SEARCH, false) }
        upgradeToolbarPrefs(prefs)
        assertEquals(listOf(ToolbarKey.SETTINGS, ToolbarKey.PASTE), getEnabledToolbarKeys(prefs))
        Profiles.showToolbarButton(context, false)
        upgradeToolbarPrefs(prefs)
        assertFalse(Profiles.isToolbarButtonShown())
    }
}
