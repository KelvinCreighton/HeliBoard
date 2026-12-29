// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.annotation.MainThread
import androidx.core.content.edit
import helium314.keyboard.latin.database.Database
import helium314.keyboard.latin.designer.DesignHistory
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * A backup is a zip file with all profiles:
 *  - backup.json: [Info]
 *  - shared_preferences.json: the settings shared by all profiles
 *  - profiles/(id)/: preferences.json, personal_words.json, [Database.NAME], files/ and protected/ (see [filePatterns])
 * Older backups have only one profile and no backup.json, see [OldBackup].
 */
object Backup {
    /** when the last backup was saved; not a setting, and never part of a backup */
    const val PREF_LAST_SAVED = "last_backup_saved"

    private const val VERSION = 1
    private const val INFO = "backup.json"
    private const val SHARED_PREFS = "shared_preferences.json"
    internal const val PREFS = "preferences.json"
    internal const val PERSONAL_WORDS = "personal_words.json"
    private const val FILES = "files/"
    private const val PROTECTED_FILES = "protected/"
    private const val TEMP_FILE = "backup_to_load.zip"

    @Serializable
    private class Info(val version: Int, val time: Long, val profiles: List<Profile>, val current: String)

    /** A backup that was opened, but not loaded yet. [profiles] is null for an old backup, which has a single one without name. */
    class Opened internal constructor(internal val file: File, val time: Long, val profiles: List<Profile>?, internal val current: String?) {
        /** it has what the user typed: to be called when it is not needed any more */
        fun close() { file.delete() }
    }

    class NotABackupException : Exception("not a backup")
    class NewerBackupException : Exception("made by a newer version")

    // ------------------------------------------ save ------------------------------------------

    /** Writes everything to [open], which is only called when all is ready. To be called on the main thread. */
    suspend fun save(context: Context, open: () -> OutputStream?) {
        Profiles.saveCurrent() // what is only in memory
        val time = System.currentTimeMillis()
        withContext(Dispatchers.IO) {
            val out = open() ?: throw Exception("can't write the file")
            out.use { write(context, it, time) }
        }
        context.prefs().edit { putLong(PREF_LAST_SAVED, time) }
    }

    private fun write(context: Context, out: OutputStream, time: Long) {
        val profiles = Profiles.all
        val zip = ZipOutputStream(out.buffered())
        fun add(name: String, write: (OutputStream) -> Unit) {
            zip.putNextEntry(ZipEntry(name))
            write(zip)
            zip.closeEntry()
        }
        fun addFiles(dir: File?, name: String) = dir?.walk()?.filter { it.isFile }?.forEach { file ->
            val path = file.relativeTo(dir).invariantSeparatorsPath
            if (isBackupFile(path)) add(name + path) { to -> file.inputStream().use { it.copyTo(to) } }
        }
        add(INFO) { it.write(Json.encodeToString(Info(VERSION, time, profiles, Profiles.currentId)).toByteArray()) }
        add(SHARED_PREFS) { to ->
            writeSettings(context.prefs().all.filterKeys { Profiles.isGlobal(it) && it != PREF_LAST_SAVED }, to)
        }
        for (profile in profiles) {
            val name = folder(profile.id)
            add(name + PREFS) { to -> writeSettings(Profiles.prefsOf(context, profile.id).all.filterKeys { !Profiles.isGlobal(it) }, to) }
            add(name + PERSONAL_WORDS) { it.write(Json.encodeToString(PersonalWords.getAll(context, profile.id)).toByteArray()) }
            val database = Profiles.databaseFile(context, profile.id)
            if (database.exists()) add(name + Database.NAME) { to -> database.inputStream().use { it.copyTo(to) } }
            addFiles(Profiles.filesDir(context, profile.id), name + FILES)
            addFiles(Profiles.protectedFilesDir(context, profile.id), name + PROTECTED_FILES)
        }
        zip.finish()
        zip.flush()
    }

    private fun folder(id: String) = "profiles/$id/"

    // ------------------------------------------ load ------------------------------------------

    /** Finds out what is in the file, without changing anything. Not on the main thread. */
    fun open(context: Context, input: InputStream): Opened {
        val file = File(context.cacheDir, TEMP_FILE)
        try {
            input.use { from -> file.outputStream().use { from.copyTo(it) } }
            val zip = runCatching { ZipFile(file) }.getOrElse { throw NotABackupException() }
            zip.use {
                val infoEntry = it.getEntry(INFO)
                if (infoEntry == null) {
                    val prefs = it.getEntry(PREFS) ?: throw NotABackupException()
                    return Opened(file, prefs.time, null, null)
                }
                val info = runCatching { json.decodeFromString<Info>(it.text(infoEntry)) }.getOrElse { throw NotABackupException() }
                if (info.version > VERSION) throw NewerBackupException()
                if (info.profiles.isEmpty()) throw NotABackupException()
                return Opened(file, info.time, info.profiles, info.current)
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    /**
     * Replaces everything with what is in the backup. The profiles of the backup are first stored next to the ones that are
     * here, which are deleted only when that worked: if anything goes wrong, an exception is thrown and nothing has changed.
     */
    @MainThread
    suspend fun load(context: Context, backup: Opened) {
        if (backup.profiles == null) {
            OldBackup.load(context, backup.file)
            return
        }
        val old = Profiles.all
        val new = Profiles.newIds(backup.profiles.size).zip(backup.profiles) { id, profile -> profile to Profile(id, profile.name) }
        val shared = withContext(Dispatchers.IO) {
            try {
                ZipFile(backup.file).use { zip ->
                    new.forEach { (from, to) -> store(context, zip, folder(from.id), to.id, from.id == Profiles.FIRST) }
                    zip.getEntry(SHARED_PREFS)?.let { readSettings(zip.text(it)) } ?: emptyMap()
                }
            } catch (e: Exception) {
                new.forEach { runCatching { Profiles.deleteData(context, it.second.id) } }
                throw e
            }
        }
        Profiles.addWithData(new.map { it.second })
        context.prefs().edit { putAll(shared.filterKeys { Profiles.isGlobal(it) && it != PREF_LAST_SAVED }) }
        ProfileSwitcher.switchTo(context, (new.firstOrNull { it.first.id == backup.current } ?: new.first()).second.id)
        withContext(Dispatchers.IO) { old.forEach { Profiles.delete(context, it) } }
    }

    /** stores what is in [folder] of the backup as the data of the new profile [id] */
    private fun store(context: Context, zip: ZipFile, folder: String, id: String, wasFirst: Boolean) {
        val settings = readSettings(zip.text(zip.getEntry(folder + PREFS) ?: throw Exception("settings are missing")))
        zip.entries().asSequence().filter { it.name.startsWith(folder) && !it.isDirectory }.forEach { entry ->
            val name = entry.name.removePrefix(folder)
            val target = when {
                name == Database.NAME -> Profiles.databaseFile(context, id)
                name.startsWith(FILES) -> fileIn(Profiles.filesDir(context, id), name.removePrefix(FILES))
                name.startsWith(PROTECTED_FILES) ->
                    Profiles.protectedFilesDir(context, id)?.let { fileIn(it, name.removePrefix(PROTECTED_FILES)) }
                else -> null
            } ?: return@forEach
            target.parentFile?.mkdirs()
            zip.getInputStream(entry).use { from -> target.outputStream().use { from.copyTo(it) } }
        }
        val database = Profiles.databaseFile(context, id)
        if (database.exists()) // or the clipboard would only fail when the old data is gone
            SQLiteDatabase.openDatabase(database.path, null, SQLiteDatabase.OPEN_READWRITE).use {
                if (it.version !in 1..Database.VERSION) throw NewerBackupException()
            }
        var words = zip.getEntry(folder + PERSONAL_WORDS)?.let { json.decodeFromString<List<PersonalWord>>(zip.text(it)) } ?: emptyList()
        // the first profile has the personal dictionary of Android, which may have words from elsewhere: they stay
        if (wasFirst && Profiles.all.any { it.id == Profiles.FIRST })
            words = (words + PersonalWords.getAll(context, Profiles.FIRST)).distinctBy { Triple(it.word, it.locale, it.shortcut.orEmpty()) }
        PersonalWords.set(context, words, id)
        val stored = Profiles.prefsOf(context, id).edit().putAll(settings.filterKeys { !Profiles.isGlobal(it) }).commit()
        if (!stored) throw Exception("can't store the settings")
    }

    // ----------------------------------------- content ----------------------------------------

    private val json = Json { ignoreUnknownKeys = true }

    private fun ZipFile.text(entry: ZipEntry) = getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }

    /** null if the file does not belong into a backup, or would end up outside of [dir] */
    internal fun fileIn(dir: File, path: String): File? {
        if (!isBackupFile(path)) return null
        val file = File(dir, path)
        return file.takeIf { it.canonicalPath.startsWith(dir.canonicalPath + File.separator) }
    }

    private fun isBackupFile(path: String) = filePatterns.any { path.matches(it) }

    /** what was typed and learned, and what the user added */
    private val filePatterns by lazy { listOf(
        "blacklists/.*\\.txt".toRegex(),
        "layouts/.*${LayoutUtilsCustom.CUSTOM_LAYOUT_PREFIX}+\\..{0,4}".toRegex(), // can't expect a period at the end, as this would break restoring older backups
        "dicts/.*/.*user\\.dict".toRegex(),
        "UserHistoryDictionary.*/UserHistoryDictionary.*\\.(body|header)".toRegex(),
        "custom_background_image.*".toRegex(),
        "custom_font".toRegex(),
        "custom_emoji_font".toRegex(),
        "clipboard/.*".toRegex(),
        DesignHistory.FILE_NAME.replace(".", "\\.").toRegex(),
        "smartcorrect/(ngram|corrections)\\.tsv".toRegex(), // smart autocorrect: learned data
    ) }

    // each type has two lines: a title, and a json object
    private const val BOOLEANS = "boolean settings"
    private const val INTS = "int settings"
    private const val LONGS = "long settings"
    private const val FLOATS = "float settings"
    private const val STRINGS = "string settings"
    private const val STRING_SETS = "string set settings"

    private fun writeSettings(settings: Map<String, *>, out: OutputStream) {
        val text = listOf(
            BOOLEANS, Json.encodeToString(settings.ofType<Boolean>()),
            INTS, Json.encodeToString(settings.ofType<Int>()),
            LONGS, Json.encodeToString(settings.ofType<Long>()),
            FLOATS, Json.encodeToString(settings.ofType<Float>()),
            STRINGS, Json.encodeToString(settings.ofType<String>()),
            STRING_SETS, Json.encodeToString(settings.ofType<Set<*>>().mapValues { it.value.filterIsInstance<String>().toSet() }),
        ).joinToString("\n")
        out.write(text.toByteArray())
    }

    private inline fun <reified T> Map<String, *>.ofType(): Map<String, T> =
        entries.mapNotNull { (key, value) -> (value as? T)?.let { key to it } }.toMap()

    /** throws an exception if anything can't be read */
    internal fun readSettings(text: String): Map<String, Any> {
        val lines = text.split("\n").iterator()
        val settings = HashMap<String, Any>()
        var types = 0
        while (lines.hasNext()) {
            types++
            when (lines.next()) {
                BOOLEANS -> settings.putAll(Json.decodeFromString<Map<String, Boolean>>(lines.next()))
                INTS -> settings.putAll(Json.decodeFromString<Map<String, Int>>(lines.next()))
                LONGS -> settings.putAll(Json.decodeFromString<Map<String, Long>>(lines.next()))
                FLOATS -> settings.putAll(Json.decodeFromString<Map<String, Float>>(lines.next()))
                STRINGS -> settings.putAll(Json.decodeFromString<Map<String, String>>(lines.next()))
                STRING_SETS -> settings.putAll(Json.decodeFromString<Map<String, Set<String>>>(lines.next()))
                else -> throw Exception("settings are damaged")
            }
        }
        if (types != 6) throw Exception("settings are incomplete")
        return settings
    }
}
