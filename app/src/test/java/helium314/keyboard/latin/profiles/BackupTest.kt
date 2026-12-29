// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.App
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.database.Database
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.shortcuts.TextShortcut
import helium314.keyboard.latin.shortcuts.TextShortcuts
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A backup has to bring back everything, and a file that is no good must not change anything. */
@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val context = ApplicationProvider.getApplicationContext<App>()
    private val prefs get() = context.prefs()
    private val shared = Settings.PREF_ENABLE_HARDWARE_KEYBOARD // the same in all profiles

    @BeforeTest fun setUp() {
        AudioAndHapticFeedbackManager.init(context)
        DeviceProtectedUtils::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(null, null)
        context.prefs()
        SmartCorrect.init(context)
        SmartCorrect::class.java.getDeclaredField("appContext").apply { isAccessible = true }.set(SmartCorrect, context)
        SmartCorrect.changeProfile { }
        // left over from earlier tests, with their files
        Profiles.listeners.clear()
        Database.closeInstance()
    }

    @AfterTest fun cleanUp() = ProfileSwitcher.switchTo(context, Profiles.all.first().id)

    private fun history() = File(Profiles.filesDir(context), "UserHistoryDictionary.de.dict/UserHistoryDictionary.de.dict.body")
    private fun layout() = File(DeviceProtectedUtils.getFilesDir(context), "layouts/main/custom.x.")

    /** something of every kind in the current profile */
    private fun fill(name: String) {
        prefs.edit {
            putString("string", name); putInt("int", 3); putLong("long", 4L); putFloat("float", 0.5f); putBoolean("boolean", true)
            putStringSet("set", setOf(name, "x\ny"))
        }
        TextShortcuts.change(prefs, null, TextShortcut("sc", name))
        SmartCorrect.addWord(context, name)
        SmartCorrect.onAutoCorrected("teh", "the")
        if (Profiles.currentId != Profiles.FIRST) PersonalWords.add(context, PersonalWord(name))
        ClipboardDao.getInstance(context)!!.addClip(System.currentTimeMillis(), true, name)
        layout().apply { parentFile!!.mkdirs() }.writeText(name)
        history().apply { parentFile!!.mkdirs() }.writeText(name)
        File(Profiles.filesDir(context), "not_for_backup").writeText(name)
    }

    private fun check(name: String) {
        assertEquals(name, prefs.getString("string", null))
        assertEquals(3, prefs.getInt("int", 0))
        assertEquals(4L, prefs.getLong("long", 0))
        assertEquals(0.5f, prefs.getFloat("float", 0f))
        assertTrue(prefs.getBoolean("boolean", false))
        assertEquals(setOf(name, "x\ny"), prefs.getStringSet("set", null))
        assertEquals(TextShortcut("sc", name), TextShortcuts.read(prefs).all.single())
        assertEquals(listOf(name), SmartCorrect.learnedWords(context).map { it.first })
        assertEquals(1, SmartCorrect.corrections(context).size)
        assertEquals(name, ClipboardDao.getInstance(context)!!.getAll().single().text)
        assertEquals(name, layout().readText())
        assertEquals(name, history().readText())
    }

    private fun save(): ByteArray {
        val out = ByteArrayOutputStream()
        runBlocking { Backup.save(context) { out } }
        return out.toByteArray()
    }
    private fun open(file: ByteArray) = Backup.open(context, ByteArrayInputStream(file))
    private fun load(file: ByteArray) = runBlocking {
        val opened = open(file)
        try { Backup.load(context, opened) } finally { opened.close() }
    }

    private fun twoProfiles() {
        fill("home")
        prefs.edit { putBoolean(shared, true) }
        ProfileSwitcher.switchTo(context, Profiles.add(context, "Work").id)
        fill("office")
    }

    private fun edit(file: ByteArray, change: (name: String, content: ByteArray) -> ByteArray?): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { to ->
            ZipInputStream(ByteArrayInputStream(file)).use { from ->
                generateSequence { from.nextEntry }.forEach {
                    val content = change(it.name, from.readBytes()) ?: return@forEach
                    to.putNextEntry(ZipEntry(it.name)); to.write(content); to.closeEntry()
                }
            }
        }
        return out.toByteArray()
    }

    @Test fun `all profiles come back, on this phone and on a new one`() {
        assertEquals(0L, prefs.getLong(Backup.PREF_LAST_SAVED, 0L))
        twoProfiles()
        val file = save()
        assertTrue(prefs.getLong(Backup.PREF_LAST_SAVED, 0L) > 0L)
        val opened = open(file)
        assertEquals(listOf("Default", "Work"), opened.profiles!!.map { it.displayName(context) })
        assertTrue(System.currentTimeMillis() - opened.time in 0..60_000)
        opened.close()

        // things change, and are different on a new phone
        prefs.edit { putString("string", "changed"); putString("new", "x"); putBoolean(shared, false); putLong(Backup.PREF_LAST_SAVED, 7L) }
        SmartCorrect.addWord(context, "changed")
        val other = Profiles.add(context, "Other")
        repeat(2) { // loading the same twice is fine
            val before = Profiles.all
            load(file)
            assertEquals(listOf("Default", "Work"), Profiles.all.map { it.displayName(context) })
            assertEquals("Work", Profiles.current.name)
            check("office")
            assertEquals("office", PersonalWords.getAll(context).single().word)
            assertNull(prefs.getString("new", null))
            assertTrue(prefs.getBoolean(shared, false))
            assertEquals(7L, prefs.getLong(Backup.PREF_LAST_SAVED, 0L)) // still about this phone
            assertFalse(File(Profiles.filesDir(context), "not_for_backup").exists())
            ProfileSwitcher.switchTo(context, Profiles.all.first().id)
            check("home")
            before.filter { it.id != Profiles.FIRST }.forEach { assertFalse(Profiles.ownDir(context, it.id).exists(), it.id) }
        }
        assertFalse(Profiles.all.any { it.id == other.id })
        assertFalse(File(context.cacheDir, "backup_to_load.zip").exists())
    }

    @Test fun `a file that is no good changes nothing`() {
        twoProfiles()
        val file = save()
        val profiles = Profiles.all
        fun folders() = File(context.filesDir.parentFile, "profiles").list()!!.toSet()
        val folders = folders()
        fun unchanged() {
            assertEquals(profiles, Profiles.all)
            check("office")
            assertEquals(folders, folders())
            assertFalse(File(context.cacheDir, "backup_to_load.zip").exists())
        }
        assertFailsWith<Backup.NotABackupException> { load("hello".toByteArray()) }
        assertFailsWith<Backup.NotABackupException> { load(ByteArray(0)) }
        assertFailsWith<Backup.NotABackupException> { load(file.copyOf(file.size / 2)) } // download was cut off
        assertFailsWith<Backup.NotABackupException> { load(edit(file) { name, content -> content.takeIf { "learned" in name } }) }
        unchanged()
        assertFailsWith<Backup.NewerBackupException> {
            load(edit(file) { name, c -> if (name == "backup.json") String(c).replace("\"version\":1", "\"version\":2").toByteArray() else c })
        }
        unchanged()
        // damaged in the second profile, when the first one is stored already
        val work = "profiles/${profiles[1].id}/"
        assertFailsWith<Exception> { load(edit(file) { name, c -> if (name == work + "preferences.json") c.copyOf(c.size / 2) else c }) }
        unchanged()
        assertFailsWith<Exception> { load(edit(file) { name, c -> if (name == work + "heliboard.db") "hello".toByteArray() else c }) }
        unchanged()
        assertFailsWith<Exception> { load(edit(file) { name, c -> c.takeIf { name != work + "preferences.json" } }) }
        unchanged()
    }

    @Test fun `files can't get outside of the profile`() {
        val dir = Profiles.filesDir(context)!!
        assertNull(Backup.fileIn(dir, "clipboard/../../evil"))
        assertNull(Backup.fileIn(dir, "evil"))
        assertEquals(File(dir, "clipboard/a"), Backup.fileIn(dir, "clipboard/a"))
    }

    @Test fun `an old backup replaces only the current profile`() {
        twoProfiles()
        // how they were made before: without folders, and only the current profile
        val work = "profiles/${Profiles.currentId}/"
        val old = edit(save()) { _, c -> c }.let { file ->
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { to ->
                ZipInputStream(ByteArrayInputStream(file)).use { from ->
                    generateSequence { from.nextEntry }.filter { it.name.startsWith(work) }.forEach {
                        val name = it.name.removePrefix(work).removePrefix("files/").replace("protected/", "unprotected/")
                        to.putNextEntry(ZipEntry(name)); to.write(from.readBytes()); to.closeEntry()
                    }
                }
            }
            out.toByteArray()
        }
        assertNull(open(old).also { it.close() }.profiles)
        val profiles = Profiles.all
        prefs.edit { putString("string", "changed"); putString("new", "x") }
        SmartCorrect.addWord(context, "changed")
        load(old)
        check("office")
        assertNull(prefs.getString("new", null))
        assertEquals(profiles, Profiles.all)

        // damaged: like before
        assertFailsWith<Exception> { load(edit(old) { name, c -> if (name == "preferences.json") c.copyOf(c.size / 2) else c }) }
        check("office")
        ProfileSwitcher.switchTo(context, Profiles.FIRST)
        check("home")
    }
}
