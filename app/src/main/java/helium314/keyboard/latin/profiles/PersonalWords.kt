// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.provider.UserDictionary.Words
import helium314.keyboard.latin.dictionary.ExpandableDictionaryUtils
import helium314.keyboard.latin.dictionary.UserBinaryDictionary
import helium314.keyboard.latin.utils.Log
import kotlinx.serialization.Serializable
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

@Serializable
data class PersonalWord(val word: String, val frequency: Int = DEFAULT_FREQUENCY, val locale: String? = null, val shortcut: String? = null) {
    companion object {
        /** what Android's own editor uses */
        const val DEFAULT_FREQUENCY = 250
    }
}

/**
 * The personal dictionary of the current profile. The first profile uses the one of Android, like the keyboard always did.
 * Android has only that one and shares it with other apps, so all other profiles have their own file, with the same columns.
 */
object PersonalWords {
    private const val TAG = "PersonalWords"
    private const val FILE = "personal_words.db"
    private const val TABLE = "words"
    private val COLUMNS = arrayOf(Words.WORD, Words.FREQUENCY, Words.LOCALE, Words.SHORTCUT)

    private class Store(context: Context, file: File) : SQLiteOpenHelper(context, file.path, null, 1) {
        override fun onCreate(db: SQLiteDatabase) = db.execSQL("CREATE TABLE $TABLE (${Words._ID} INTEGER PRIMARY KEY, " +
            "${Words.WORD} TEXT, ${Words.FREQUENCY} INTEGER, ${Words.LOCALE} TEXT, ${Words.SHORTCUT} TEXT)")
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private val stores = HashMap<String, Store>()
    /** called (on any thread) when words are changed here, or when the profile is switched */
    private val listeners = CopyOnWriteArraySet<Runnable>()

    fun addListener(listener: Runnable) { listeners.add(listener) }
    fun removeListener(listener: Runnable) { listeners.remove(listener) }

    /** null: Android's own personal dictionary */
    private fun store(context: Context, profileId: String): Store? {
        if (profileId == Profiles.FIRST) return null
        return synchronized(stores) {
            stores.getOrPut(profileId) {
                val dir = Profiles.ownDir(context, profileId)
                dir.mkdirs()
                Store(context.applicationContext ?: context, File(dir, FILE))
            }
        }
    }

    /** to be called before the files of a profile are copied or deleted; it is opened again when needed */
    fun close(profileId: String) = synchronized(stores) { stores.remove(profileId)?.close() }

    /** the words of [profileId]: a dictionary has to stay with the profile it was made for */
    @JvmStatic
    @JvmOverloads
    fun query(context: Context, projection: Array<String>, selection: String?, args: Array<String>?, sort: String?,
              profileId: String = Profiles.currentId): Cursor? {
        val store = store(context, profileId)
            ?: return context.contentResolver.query(Words.CONTENT_URI, projection, selection, args, sort)
        return store.readableDatabase.query(TABLE, projection, selection, args, null, null, sort)
    }

    /** false if it could not be deleted: Android lets only the keyboard in use change its dictionary */
    fun delete(context: Context, word: PersonalWord): Boolean = runCatching {
        val args = mutableListOf(word.word, word.frequency.toString())
        val locale = if (word.locale == null) "${Words.LOCALE} IS NULL" else { args.add(word.locale); "${Words.LOCALE}=?" }
        val shortcut = if (word.shortcut.isNullOrEmpty()) "(${Words.SHORTCUT} IS NULL OR ${Words.SHORTCUT}='')"
            else { args.add(word.shortcut); "${Words.SHORTCUT}=?" }
        val selection = "${Words.WORD}=? AND ${Words.FREQUENCY}=? AND $locale AND $shortcut"
        val store = store(context, Profiles.currentId)
        if (store == null) context.contentResolver.delete(Words.CONTENT_URI, selection, args.toTypedArray()) > 0
        else (store.writableDatabase.delete(TABLE, selection, args.toTypedArray()) > 0).also { onChanged() }
    }.getOrElse { Log.w(TAG, "can't delete word", it); false }

    /** false if it could not be added, see [delete] */
    fun add(context: Context, word: PersonalWord): Boolean = runCatching {
        val store = store(context, Profiles.currentId)
        // some devices have no personal dictionary: that throws
        if (store == null) context.contentResolver.insert(Words.CONTENT_URI, word.toValues()) != null
        else (store.add(word) >= 0).also { onChanged() }
    }.getOrElse { Log.w(TAG, "can't add word", it); false }

    private fun PersonalWord.toValues() = ContentValues(4).also {
        it.put(Words.WORD, word)
        it.put(Words.FREQUENCY, frequency.coerceIn(0, 255))
        it.put(Words.LOCALE, locale)
        it.put(Words.SHORTCUT, shortcut)
    }

    private fun Store.add(word: PersonalWord): Long = writableDatabase.insert(TABLE, null, word.toValues())

    fun getAll(context: Context, profileId: String = Profiles.currentId): List<PersonalWord> = try {
        val words = mutableListOf<PersonalWord>()
        query(context, COLUMNS, null, null, null, profileId)?.use {
            while (it.moveToNext())
                words.add(PersonalWord(it.getString(0) ?: continue, it.getInt(1), it.getString(2), it.getString(3)))
        }
        words
    } catch (e: Exception) {
        Log.w(TAG, "can't read personal dictionary", e) // some devices have none
        emptyList()
    }

    /**
     * Makes [words] the personal dictionary of the profile, e.g. from a backup. In Android's own dictionary they are only
     * added to what is there: it is also used by other apps.
     */
    fun set(context: Context, words: List<PersonalWord>, profileId: String = Profiles.currentId) {
        val store = store(context, profileId)
        if (store == null) {
            val existing = getAll(context, profileId).mapTo(HashSet()) { Triple(it.word, it.locale, it.shortcut.orEmpty()) }
            words.filter { Triple(it.word, it.locale, it.shortcut.orEmpty()) !in existing }.forEach {
                runCatching { context.contentResolver.insert(Words.CONTENT_URI, it.toValues()) }
            }
        } else {
            val db = store.writableDatabase
            db.beginTransaction()
            try {
                db.delete(TABLE, null, null)
                words.forEach { store.add(it) }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
        if (profileId == Profiles.currentId) onChanged()
    }

    fun onChanged() {
        ExpandableDictionaryUtils.setNeedsUpdate(UserBinaryDictionary.NAME)
        listeners.forEach { it.run() }
    }
}
