// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import helium314.keyboard.latin.utils.JniUtils
import helium314.keyboard.settings.screens.createAboutSettings
import helium314.keyboard.settings.screens.createAdvancedSettings
import helium314.keyboard.settings.screens.createAppearanceSettings
import helium314.keyboard.settings.screens.createCorrectionSettings
import helium314.keyboard.settings.screens.createGestureTypingSettings
import helium314.keyboard.settings.screens.createLayoutSettings
import helium314.keyboard.settings.screens.createLinkSettings
import helium314.keyboard.settings.screens.createPreferencesSettings
import helium314.keyboard.settings.screens.createProfileSettings
import helium314.keyboard.settings.screens.createToolbarSettings

class SettingsContainer(private val context: Context) {
    private val list = createSettings(context)
    private val map: Map<String, Setting> = HashMap<String, Setting>(list.size).apply {
        list.forEach {
            if (put(it.key, it) != null)
                throw IllegalArgumentException("key $it added twice")
        }
    }

    operator fun get(key: Any): Setting? = map[key]

    // always have all settings in search, even if another setting has to be changed first for it to do anything:
    // the search result tells what has to be changed, see SettingSearchResult
    fun filter(searchTerm: String): List<Setting> = searchable
        .filter { SettingsMap.place(it.setting.key)?.item?.available?.invoke(context) != false }
        .mapNotNull { s -> SettingsSearch.rank(searchTerm, s.texts)?.let { it to s.setting } }
        .sortedBy { it.first } // stable: otherwise in the order of the pages
        .map { it.second }

    private class Searchable(val setting: Setting, val texts: SettingsSearch.Texts)
    private val searchable by lazy {
        val order = SettingsMap.allPlaces.withIndex().associate { it.value.item.key to it.index }
        list.sortedBy { order[it.key] ?: Int.MAX_VALUE }.map {
            val place = SettingsMap.place(it.key)
            val location = place?.let { p -> context.getString(p.page.title) + " " + context.getString(p.group.title) }
            Searchable(it, SettingsSearch.Texts(it.title, it.description, place?.item?.words.orEmpty(), location.orEmpty()))
        }
    }

    val keys: Set<String> get() = map.keys
}

@Immutable
class Setting(
    context: Context,
    val key: String,
    @StringRes titleId: Int,
    @StringRes descriptionId: Int? = null,
    private val content: @Composable (Setting) -> Unit
) {
    val title = context.getString(titleId)
    val description = descriptionId?.let { context.getString(it) }

    @Composable
    fun Preference() {
        content(this)
    }
}

// where they are shown is defined in SettingsMap
// intentionally not putting individual debug settings in here so user knows the context
private fun createSettings(context: Context) = createAboutSettings(context) + createAppearanceSettings(context) +
        createCorrectionSettings(context) + createPreferencesSettings(context) + createToolbarSettings(context) +
        createLayoutSettings(context) + createAdvancedSettings(context) + createLinkSettings(context) + createProfileSettings(context) +
        if (JniUtils.HAVE_SWIPE_TYPING) createGestureTypingSettings(context) else emptyList()

object SettingsWithoutKey {
    const val LANGUAGES = "languages"
    const val LAYOUTS = "layouts"
    const val DESIGNER = "keyboard_designer"
    const val DICTIONARIES = "dictionaries"
    const val EDIT_PERSONAL_DICTIONARY = "edit_personal_dictionary"
    const val PROFILES = "profiles_screen"
    const val PROFILE_BUTTON = "profile_button"
    const val CHARACTER_SEARCH_BUTTON = "character_search_button"
    const val TEXT_SHORTCUTS = "text_shortcuts_screen"
    const val SMART_CORRECT_RESET = "smart_correct_reset"
    const val SMART_CORRECT_STATUS = "smart_correct_status"
    const val APP = "app"
    const val VERSION = "version"
    const val LICENSE = "license"
    const val HIDDEN_FEATURES = "hidden_features"
    const val GITHUB = "github"
    const val GITHUB_WIKI = "github_wiki"
    const val COMMUNITY_LINKS = "community_links"
    const val SAVE_LOG = "save_log"
    const val BACKUP_RESTORE = "backup_restore"
    const val DEBUG_SETTINGS = "screen_debug"
    const val LOAD_GESTURE_LIB = "load_gesture_library"
    const val BACKGROUND_IMAGE = "background_image"
    const val BACKGROUND_IMAGE_LANDSCAPE = "background_image_landscape"
    const val CUSTOM_FONT = "custom_font"
    const val CUSTOM_EMOJI_FONT = "custom_emoji_font"
}
