// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import android.content.SharedPreferences
import androidx.annotation.Keep
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import java.util.Collections
import java.util.WeakHashMap

/**
 * The settings the app works with: those of the current profile, plus the ones shared by all profiles ([Profiles.isGlobal]).
 * There is a single instance, and it stays valid when the profile is switched, so it can be kept (and listened to) anywhere.
 */
internal class ProfilePrefs(private val global: SharedPreferences, profile: SharedPreferences) : SharedPreferences {
    @Volatile private var profile = profile

    // weak, like in the implementation of Android
    private val listeners = Collections.newSetFromMap(WeakHashMap<OnSharedPreferenceChangeListener, Boolean>())

    // Android only keeps weak references to these, so they need to be fields. R8 removes fields that are never read: hence Keep
    @field:Keep private val profileListener = OnSharedPreferenceChangeListener { prefs, key ->
        // the check is for changes that were still on their way when the profile was switched
        if (prefs === this.profile && (key == null || !Profiles.isGlobal(key))) notifyListeners(key)
    }
    @field:Keep private val globalListener = OnSharedPreferenceChangeListener { _, key ->
        if (key != null && Profiles.isGlobal(key)) notifyListeners(key)
    }

    init {
        profile.registerOnSharedPreferenceChangeListener(profileListener)
        global.registerOnSharedPreferenceChangeListener(globalListener)
    }

    /** From now on these are the settings of [new]. Listeners have to be told afterwards, using the returned keys and [notifyListeners]. */
    fun switchTo(new: SharedPreferences): Set<String> {
        val old = profile
        old.unregisterOnSharedPreferenceChangeListener(profileListener)
        new.registerOnSharedPreferenceChangeListener(profileListener)
        profile = new
        val before = old.all
        val after = new.all
        return (before.keys + after.keys).filterTo(mutableSetOf()) { !Profiles.isGlobal(it) && before[it] != after[it] }
    }

    fun notifyListeners(key: String?) {
        val current = synchronized(listeners) { listeners.toList() }
        current.forEach { it.onSharedPreferenceChanged(this, key) }
    }

    private fun prefs(key: String?) = if (key != null && Profiles.isGlobal(key)) global else profile

    override fun getAll(): Map<String, *> =
        profile.all.filterKeys { !Profiles.isGlobal(it) } + global.all.filterKeys { Profiles.isGlobal(it) }
    override fun getString(key: String?, defValue: String?) = prefs(key).getString(key, defValue)
    override fun getStringSet(key: String?, defValues: Set<String>?): Set<String>? = prefs(key).getStringSet(key, defValues)
    override fun getInt(key: String?, defValue: Int) = prefs(key).getInt(key, defValue)
    override fun getLong(key: String?, defValue: Long) = prefs(key).getLong(key, defValue)
    override fun getFloat(key: String?, defValue: Float) = prefs(key).getFloat(key, defValue)
    override fun getBoolean(key: String?, defValue: Boolean) = prefs(key).getBoolean(key, defValue)
    override fun contains(key: String?) = prefs(key).contains(key)

    override fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        synchronized(listeners) { listeners.add(listener) }
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    override fun edit(): SharedPreferences.Editor = Editor(profile.edit(), global.edit())

    private class Editor(
        private val profile: SharedPreferences.Editor,
        private val global: SharedPreferences.Editor
    ) : SharedPreferences.Editor {
        private var globalChanged = false

        private inline fun change(key: String?, action: SharedPreferences.Editor.() -> Unit) = apply {
            if (key != null && Profiles.isGlobal(key)) {
                globalChanged = true
                global.action()
            } else profile.action()
        }

        override fun putString(key: String?, value: String?) = change(key) { putString(key, value) }
        override fun putStringSet(key: String?, values: Set<String>?) = change(key) { putStringSet(key, values) }
        override fun putInt(key: String?, value: Int) = change(key) { putInt(key, value) }
        override fun putLong(key: String?, value: Long) = change(key) { putLong(key, value) }
        override fun putFloat(key: String?, value: Float) = change(key) { putFloat(key, value) }
        override fun putBoolean(key: String?, value: Boolean) = change(key) { putBoolean(key, value) }
        override fun remove(key: String?) = change(key) { remove(key) }

        /** only the settings of the profile: the others don't belong to it */
        override fun clear() = change(null) { clear() }

        override fun commit(): Boolean {
            val done = profile.commit()
            return (!globalChanged || global.commit()) && done
        }

        override fun apply() {
            profile.apply()
            if (globalChanged) global.apply()
        }
    }
}

/** adds everything in [values], replacing what is there */
internal fun SharedPreferences.Editor.putAll(values: Map<String, *>) = apply {
    values.forEach { (key, value) ->
        when (value) {
            is String -> putString(key, value)
            is Int -> putInt(key, value)
            is Long -> putLong(key, value)
            is Float -> putFloat(key, value)
            is Boolean -> putBoolean(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }
}
