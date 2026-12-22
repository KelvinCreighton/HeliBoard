// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.profiles

import android.content.Context
import androidx.annotation.MainThread
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.emoji.EmojiPalettesView
import helium314.keyboard.keyboard.emoji.EmojiSearchActivity
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.latin.checkVersionUpgrade
import helium314.keyboard.latin.database.Database
import helium314.keyboard.latin.dictionary.ExpandableDictionaryUtils
import helium314.keyboard.latin.dictionary.history.UserHistoryDictUtils
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.utils.BackgroundGatheringCache
import helium314.keyboard.latin.utils.ExecutorUtils
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.clearCustomToolbarKeyCodes
import helium314.keyboard.latin.utils.prefs

/** Changes the profile while the keyboard and the settings are running. */
object ProfileSwitcher {
    private const val TAG = "ProfileSwitcher"
    private const val MAX_WAIT_MS = 3000L

    @MainThread
    fun switchTo(context: Context, id: String) {
        if (id == Profiles.currentId || Profiles.all.none { it.id == id }) return
        val ctx = context.applicationContext ?: context
        Log.i(TAG, "switching profile")
        val settings = Settings.getInstance()

        // 1. everything learned so far is stored in the old profile, and nobody uses its data any more
        val listeners = Profiles.listeners.toList()
        listeners.forEach { attempt { it.beforeProfileSwitch() } }
        settings.stopListener() // loads all settings on each change
        attempt {
            EmojiPalettesView.closeDictionaryFacilitator()
            EmojiSearchActivity.closeDictionaryFacilitator()
            BackgroundGatheringCache.clear()
            UserHistoryDictUtils.forgetDictionaries()
        }
        ExecutorUtils.awaitTasks(ExecutorUtils.KEYBOARD, MAX_WAIT_MS) // the dictionaries are written there

        // 2. the change
        val changed = SmartCorrect.changeProfile {
            Database.closeInstance()
            Profiles.setCurrent(ctx, id)
        }

        // 3. load what is kept in memory
        attempt { checkVersionUpgrade(ctx) } // the profile may not have been used since an update
        attempt { ExpandableDictionaryUtils.reinitUpToDateDicts(ctx) }
        attempt {
            LayoutUtilsCustom.onLayoutFileChanged()
            LayoutUtilsCustom.removeMissingLayouts(ctx)
        }
        attempt { SubtypeSettings.reloadEnabledSubtypes(ctx) }
        attempt {
            clearCustomToolbarKeyCodes()
            Settings.clearCachedBackgroundImages()
            KeyboardTypeface.clearCache()
            KeyboardIconsSet.instance.loadIcons(ctx)
        }
        attempt { settings.current?.let { settings.loadSettings(ctx, it.mLocale, it.mInputAttributes) } }
        val prefs = ctx.prefs() as? ProfilePrefs
        changed.forEach { key -> attempt { prefs?.notifyListeners(key) } }
        settings.startListener()
        attempt { PersonalWords.onChanged() }

        listeners.forEach { attempt { it.afterProfileSwitch() } }
        attempt { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    }

    @MainThread
    internal fun saveAll() {
        Profiles.listeners.forEach { attempt { it.saveProfileData() } }
        attempt { SmartCorrect.flush() }
        ExecutorUtils.awaitTasks(ExecutorUtils.KEYBOARD, MAX_WAIT_MS)
        attempt { Database.closeFile() }
    }

    /** a problem in one part must not leave the app with the data of two profiles */
    private inline fun attempt(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.e(TAG, "error when switching the profile", e)
        }
    }
}
