// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import android.content.Context
import android.content.Intent
import androidx.annotation.MainThread
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.checkVersionUpgrade
import helium314.keyboard.latin.common.FileUtils
import helium314.keyboard.latin.database.Database
import helium314.keyboard.dictionarypack.DictionaryPackConstants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.transferOldPinnedClips
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.ExecutorUtils
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.protectedPrefs
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.zip.ZipFile

/** Loads backups of HeliBoard, and those made before [Backup] had all profiles. They replace the current profile. */
internal object OldBackup {
    private const val TAG = "OldBackup"
    private const val PROTECTED_PREFS = "protected_preferences.json"
    private const val UNPROTECTED = "unprotected/" // the files that are available before the device is unlocked

    /** throws an exception if it does not work, then everything is as before */
    @MainThread
    fun load(context: Context, backup: File) {
        val wait = CountDownLatch(1)
        var error: Throwable? = null
        Settings.getInstance().stopListener()
        // the keyboard writes its dictionaries there, so not at the same time
        ExecutorUtils.getBackgroundExecutor(ExecutorUtils.KEYBOARD).execute {
            try {
                replaceData(context, backup)
            } catch (t: Throwable) {
                Log.w(TAG, "error during restore", t)
                error = t
            } finally {
                wait.countDown()
            }
        }
        wait.await()
        checkVersionUpgrade(context)
        transferOldPinnedClips(context)
        Settings.getInstance().startListener()
        SubtypeSettings.reloadEnabledSubtypes(context)
        context.sendBroadcast(Intent(DictionaryPackConstants.NEW_DICTIONARY_INTENT_ACTION))
        LayoutUtilsCustom.onLayoutFileChanged()
        LayoutUtilsCustom.removeMissingLayouts(context)
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        error?.let { throw it }
    }

    private fun replaceData(context: Context, backup: File) {
        val restoredDb = context.getDatabasePath(Database.NAME + "_restored")
        val oldPrefs = context.prefs().all.toMap()
        val oldProtectedPrefs = context.protectedPrefs().all.toMap()
        val filesDir = Profiles.filesDir(context)!!
        val protectedFilesDir = DeviceProtectedUtils.getFilesDir(context)
        val filesDir2 = File(filesDir.absolutePath + "2")
        val protectedFilesDir2 = File(protectedFilesDir.absolutePath + "2")
        filesDir.renameTo(filesDir2)
        protectedFilesDir.renameTo(protectedFilesDir2)
        var personalWords: List<PersonalWord>? = null // null for backups that have none
        try {
            ZipFile(backup).use { zip ->
                LayoutUtilsCustom.onLayoutFileChanged()
                for (entry in zip.entries()) {
                    if (entry.isDirectory) continue
                    fun text() = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                    fun copyTo(file: File) = zip.getInputStream(entry).use { copy(it, file) }
                    when (val name = entry.name) {
                        Database.NAME -> copyTo(restoredDb)
                        Backup.PREFS -> {
                            val settings = Backup.readSettings(text())
                            context.prefs().edit {
                                clear()
                                // what is shared with other profiles stays as it is
                                putAll(settings.filterKeys { Profiles.all.size == 1 || !Profiles.isGlobal(it) })
                            }
                        }
                        Backup.PERSONAL_WORDS -> personalWords = Json.decodeFromString(text())
                        PROTECTED_PREFS -> if (Profiles.currentId == Profiles.FIRST) { // it has nothing of the other profiles
                            val settings = Backup.readSettings(text())
                            context.protectedPrefs().edit { clear().putAll(settings) }
                        }
                        else -> {
                            val file = if (name.startsWith(UNPROTECTED)) Backup.fileIn(protectedFilesDir, name.removePrefix(UNPROTECTED))
                                else Backup.fileIn(filesDir, name)
                            if (file != null) copyTo(file)
                            else Log.w(TAG, "skipping $name")
                        }
                    }
                }
            }
            Database.copyFromDb(restoredDb, context)
            personalWords?.let { PersonalWords.set(context, it) }
            SmartCorrect.loadData()
            filesDir2.deleteRecursively()
            protectedFilesDir2.deleteRecursively()
        } catch (t: Throwable) {
            restoredDb.delete()
            filesDir.deleteRecursively()
            filesDir2.renameTo(filesDir)
            if (protectedFilesDir2.exists()) {
                protectedFilesDir.deleteRecursively()
                protectedFilesDir2.renameTo(protectedFilesDir)
            }
            context.prefs().edit { clear().putAll(oldPrefs) }
            context.protectedPrefs().edit { clear().putAll(oldProtectedPrefs) }
            throw t
        }
    }

    private fun copy(from: InputStream, file: File) = FileUtils.copyStreamToNewFile(from, file)
}
