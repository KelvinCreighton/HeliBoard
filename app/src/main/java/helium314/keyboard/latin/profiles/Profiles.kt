// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.MainThread
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.database.Database
import helium314.keyboard.latin.define.DebugFlags
import helium314.keyboard.latin.settings.DebugSettings
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.JniUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.isToolbarKeyEnabled
import helium314.keyboard.latin.utils.setToolbarKeyEnabled
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

/** [name] is null for the first profile until the user gives it a name */
@Serializable
data class Profile(val id: String, val name: String? = null) {
    fun displayName(context: Context) = name ?: context.getString(R.string.profile_first_name)
}

/**
 * Profiles are separate keyboards in one app: each has its own settings, languages, look, learned words, personal dictionary,
 * clipboard history and so on. Everything that is stored has to go through one of these, then it belongs to the profile:
 *  - settings: context.prefs()
 *  - files: [filesDir], or DeviceProtectedUtils.getFilesDir for what is needed before the device is unlocked
 *  - database: [Database]
 *  - personal dictionary: [PersonalWords]
 * What is kept in memory has to be reloaded in [ProfileSwitcher], or by a [Listener].
 *
 * The first profile has its data where it was before there were profiles, all others have it in a folder named by their id.
 */
object Profiles {
    private const val TAG = "Profiles"
    const val FIRST = "default"
    private const val GLOBAL_PREFS = "_global"
    private const val KEY_PROFILES = "profiles"
    private const val KEY_CURRENT = "current_profile"

    /** Settings that are about the phone or the app and not about how to write: there is one value for all profiles. */
    private val globalSettings = hashSetOf(
        Settings.PREF_SHOW_SETUP_WIZARD_ICON,
        Settings.PREF_EMOJI_MAX_SDK,
        Settings.PREF_ENABLE_HARDWARE_KEYBOARD,
        Settings.PREF_ENABLE_EMOJI_ALT_PHYSICAL_KEY,
        Settings.PREF_SHOW_ONLY_TOOLBAR_WITH_HARDWARE_KEYBOARD,
        Backup.PREF_LAST_SAVED,
        DebugSettings.PREF_DEBUG_MODE,
        DebugSettings.PREF_SHOW_DEBUG_SETTINGS,
        DebugSettings.PREF_SHOW_SUGGESTION_INFOS,
        DebugSettings.PREF_FORCE_NON_DISTINCT_MULTITOUCH,
    )
    private const val GLOBAL_PREFIX = "gesture_data_" // choices for sharing swipes, especially what must not be shared

    fun isGlobal(key: String) = key in globalSettings || key.startsWith(GLOBAL_PREFIX)

    /** For everything that has data of the current profile in memory. Called on the main thread. */
    interface Listener {
        /** write what is not stored yet; the profile stays the same */
        fun saveProfileData()
        /** store everything and let go of it: after this the profile changes */
        fun beforeProfileSwitch()
        /** the data of the new profile can be loaded */
        fun afterProfileSwitch()
    }

    internal val listeners = CopyOnWriteArraySet<Listener>()
    @JvmStatic fun addListener(listener: Listener) { listeners.add(listener) }
    @JvmStatic fun removeListener(listener: Listener) { listeners.remove(listener) }

    private lateinit var global: SharedPreferences
    internal lateinit var prefs: ProfilePrefs
        private set
    private val state = MutableStateFlow(State(listOf(Profile(FIRST)), FIRST))

    class State(val all: List<Profile>, val currentId: String) {
        val current get() = all.first { it.id == currentId }
    }

    /** for showing them, and noticing changes */
    val flow: StateFlow<State> get() = state
    val all get() = state.value.all
    val current get() = state.value.current
    val currentId get() = state.value.currentId

    /** only to be called by [DeviceProtectedUtils.getSharedPreferences], which everything uses */
    fun createPrefs(context: Context): SharedPreferences {
        global = DeviceProtectedUtils.openPreferences(context, GLOBAL_PREFS)
        if (!global.contains(KEY_PROFILES)) {
            // first start with profiles: what was set so far belongs to the first one, except for the shared settings
            val old = DeviceProtectedUtils.getFirstProfilePreferences(context).all.filterKeys { isGlobal(it) }
            global.edit { putAll(old) }
            save(State(listOf(Profile(FIRST)), FIRST))
        } else {
            val profiles = runCatching { Json.decodeFromString<List<Profile>>(global.getString(KEY_PROFILES, "")!!) }
                .onFailure { Log.e(TAG, "can't read profiles", it) }
                .getOrNull()?.takeIf { it.isNotEmpty() } ?: listOf(Profile(FIRST))
            val id = global.getString(KEY_CURRENT, FIRST)
            state.value = State(profiles, profiles.firstOrNull { it.id == id }?.id ?: profiles.first().id)
        }
        prefs = ProfilePrefs(global, prefsOf(context, currentId))
        return prefs
    }

    /** copying and deleting is done in background, and the user may switch at the same time */
    @Synchronized private fun change(to: (State) -> State) = save(to(state.value))

    private fun save(new: State) {
        global.edit(commit = true) {
            putString(KEY_PROFILES, Json.encodeToString(new.all))
            putString(KEY_CURRENT, new.currentId)
        }
        state.value = new
    }

    // ------------------------------------ where the data is -------------------------------------

    internal fun prefsOf(context: Context, id: String): SharedPreferences =
        if (id == FIRST) DeviceProtectedUtils.getFirstProfilePreferences(context)
        else DeviceProtectedUtils.openPreferences(context, "_$id")

    /** the folder with everything of a profile that is not the first one, except for the settings */
    internal fun ownDir(context: Context, id: String) = File(context.filesDir.parentFile, "profiles/$id")

    internal fun filesDir(context: Context, id: String): File =
        if (id == FIRST) context.filesDir else File(ownDir(context, id), "files")

    /** replaces context.filesDir for everything that belongs to a profile */
    @JvmStatic fun filesDir(context: Context): File? {
        // null happens for compose previews, and maybe if the device is not unlocked yet
        @Suppress("USELESS_ELVIS") val dir: File = context.filesDir ?: return null
        if (currentId == FIRST) return dir
        return filesDir(context, currentId).apply { mkdirs() }
    }

    internal fun protectedFilesDir(context: Context, id: String): File? {
        val dir: File? = DeviceProtectedUtils.getGlobalFilesDir(context)
        return if (id == FIRST || dir == null) dir else File(dir.parentFile, "profiles/$id/files")
    }

    /** to be used through [DeviceProtectedUtils.getFilesDir] */
    fun protectedFilesDir(context: Context): File? =
        protectedFilesDir(context, currentId)?.apply { if (currentId != FIRST) mkdirs() }

    internal fun databaseFile(context: Context, id: String): File =
        if (id == FIRST) context.getDatabasePath(Database.NAME) else File(ownDir(context, id), Database.NAME)

    /** the first profile shares its folder with things that belong to the app */
    private fun isAppFile(context: Context, name: String) = name == JniUtils.JNI_LIB_IMPORT_FILE_NAME || name.startsWith("tmp")
            || name.startsWith("temp_") || name.startsWith("profile") || name.startsWith(DebugFlags.CRASH_REPORT_PREFIX)
            || name == context.getString(R.string.gesture_data_directory)

    /** for names of files with data of the current profile, to tell them apart; empty if there is only one profile */
    fun fileNamePart(context: Context): String {
        if (all.size == 1) return ""
        return "_" + current.displayName(context).replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), "_").trim('_').ifEmpty { currentId }
    }

    // ----------------------------------------- changes ------------------------------------------

    /** null if ok, or the reason why this can't be the name of a profile */
    fun nameError(context: Context, name: String, except: Profile? = null): Int? = when {
        all.any { it.id != except?.id && it.displayName(context).equals(name.trim(), true) } -> R.string.profile_name_exists
        else -> null
    }

    fun rename(profile: Profile, name: String) =
        change { old -> State(old.all.map { if (it.id == profile.id) it.copy(name = name.trim()) else it }, old.currentId) }

    /** a new profile starts like a freshly installed keyboard */
    fun add(context: Context, name: String): Profile {
        val profile = Profile(newId(), name.trim())
        if (!isToolbarButtonShown())
            prefsOf(context, profile.id).let { it.edit { setToolbarKeyEnabled(it, ToolbarKey.PROFILE, false) } }
        change { State(it.all + profile, it.currentId) }
        return profile
    }

    /** Copies everything. May take a moment, so better not on the main thread; if [from] is in use, call [saveCurrent] before. */
    fun duplicate(context: Context, from: Profile, name: String): Profile {
        val profile = Profile(newId(), name.trim())
        try {
            copyFiles(context, filesDir(context, from.id), filesDir(context, profile.id))
            val protected = protectedFilesDir(context, from.id)
            if (protected != null)
                copyFiles(context, protected, protectedFilesDir(context, profile.id)!!)
            val database = databaseFile(context, from.id)
            if (database.exists())
                database.copyTo(databaseFile(context, profile.id).apply { parentFile?.mkdirs() }, true)
            PersonalWords.set(context, PersonalWords.getAll(context, from.id), profile.id)
            prefsOf(context, profile.id).edit(commit = true) {
                putAll(prefsOf(context, from.id).all.filterKeys { !isGlobal(it) })
            }
        } catch (e: Exception) {
            deleteData(context, profile.id) // don't leave half a profile
            throw e
        }
        change { State(it.all + profile, it.currentId) }
        return profile
    }

    /** writes everything of the current profile, so that its files are complete */
    @MainThread fun saveCurrent() = ProfileSwitcher.saveAll()

    /** Deletes the profile with all its data. It must not be the current one, so there always is one left. */
    fun delete(context: Context, profile: Profile) {
        change { old ->
            require(profile.id != old.currentId) { "the current profile can't be deleted" }
            State(old.all.filter { it.id != profile.id }, old.currentId)
        }
        deleteData(context, profile.id)
    }

    /** see [ProfileSwitcher.switchTo] for doing it completely; returns the settings that are different now */
    internal fun setCurrent(context: Context, id: String): Set<String> {
        // it might have been deleted at this moment: then the old one stays
        change { old -> if (old.all.any { it.id == id }) State(old.all, id) else old }
        return prefs.switchTo(prefsOf(context, currentId))
    }

    private fun newId() = newIds(1).first()

    internal fun newIds(count: Int): List<String> = generateSequence(System.currentTimeMillis()) { it + 1 }
        .map { "p" + it.toString(36) }.filter { id -> all.none { it.id == id } }.take(count).toList()

    /** adds profiles that have their data already, stored under one of the [newIds] */
    internal fun addWithData(profiles: List<Profile>) = change { State(it.all + profiles, it.currentId) }

    private fun copyFiles(context: Context, from: File, to: File) {
        to.mkdirs()
        from.listFiles()?.filterNot { isAppFile(context, it.name) }?.forEach { it.copyRecursively(File(to, it.name), true) }
    }

    internal fun deleteData(context: Context, id: String) {
        PersonalWords.close(id)
        if (id == FIRST) {
            // Android's personal dictionary is left alone, other apps use it too
            context.deleteDatabase(Database.NAME)
            listOfNotNull(filesDir(context, id), protectedFilesDir(context, id)).forEach { dir ->
                dir.listFiles()?.filterNot { isAppFile(context, it.name) }?.forEach { it.deleteRecursively() }
            }
            DeviceProtectedUtils.deletePreferences(context, "")
        } else {
            ownDir(context, id).deleteRecursively()
            protectedFilesDir(context, id)?.parentFile?.deleteRecursively()
            DeviceProtectedUtils.deletePreferences(context, "_$id")
        }
    }

    // --------------------------------- the button in the toolbar --------------------------------

    fun isToolbarButtonShown() = isToolbarKeyEnabled(prefs, ToolbarKey.PROFILE)

    /** in all profiles: without the button it would be hard to get back from one that has none */
    fun showToolbarButton(context: Context, show: Boolean) = all.forEach {
        // for the current profile this has to use the normal prefs, or it would not be noticed
        val prefs = if (it.id == currentId) prefs else prefsOf(context, it.id)
        prefs.edit { setToolbarKeyEnabled(prefs, ToolbarKey.PROFILE, show) }
    }
}
