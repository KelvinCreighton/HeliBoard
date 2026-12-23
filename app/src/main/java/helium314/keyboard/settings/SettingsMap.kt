// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import helium314.keyboard.keyboard.KeyboardActionListener.SwipeAction
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.DebugSettings
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.utils.JniUtils
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.screens.localesWithLocalizedNumberRow

/*
 * Where every setting lives. The pages, the main screen and the search are made from this file.
 *
 * To add a setting:
 *  1. create it in one of the create...Settings functions (name, explanation, and what it looks like: switch, slider...)
 *  2. add one line for it to a group below: item(key, "words people may search for", needs...)
 * To add a page: add one page(...) below. Nothing else has to know about it.
 * SettingsMapTest fails if a setting has no place, has two, or if a page gets too long.
 */

/**
 * A condition of a setting: it does nothing unless [isMet]. [key] is the setting that has to be changed for it.
 * [isPart]: the setting is a detail of that one, and shown as such.
 */
class Need(val key: String, val isSwitch: Boolean = true, val isPart: Boolean = true, val isMet: (SharedPreferences) -> Boolean)

class Item(
    val key: String,
    /** more words to find it by, in English, separated by spaces */
    val words: String,
    /** all have to be met, or the setting is not shown on its page. Order: what has to be changed first comes first. */
    val needs: List<Need>,
    /** false if the setting makes no sense on this device or in this build, then it is shown nowhere */
    val available: (Context) -> Boolean,
) {
    fun firstUnmetNeed(prefs: SharedPreferences) = needs.firstOrNull { !it.isMet(prefs) }
}

class Group(@StringRes val title: Int, val items: List<Item>)

class Page(
    val id: String,
    @StringRes val title: Int,
    /** what is inside, shown on the main screen */
    @StringRes val summary: Int?,
    @DrawableRes val icon: Int?,
    /** null: shown on the main screen */
    val parent: String?,
    val groups: List<Group>,
    /** rarely needed settings, folded away at the end of the page */
    val more: List<Group>,
) {
    val allGroups get() = groups + more
}

class Place(val page: Page, val group: Group, val item: Item, val isMore: Boolean)

object SettingsMap {
    const val LANGUAGES = "keyboard_setup"
    const val LAYOUTS = "symbol_layouts"
    const val LOOK = "look"
    const val KEYS = "keys"
    const val CORRECTION = "correction"
    const val SWIPING = "swiping"
    const val TOOLBAR = "toolbar"
    const val WORDS = "words_privacy"
    const val SYSTEM = "backup_about"

    // ---------------------------------------- conditions ----------------------------------------

    private fun on(key: String, default: Boolean) = Need(key) { it.getBoolean(key, default) }

    private val numberRow = on(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW)
    private val noNumberRow = Need(Settings.PREF_SHOW_NUMBER_ROW, isSwitch = false, isPart = false) { !numberRow.isMet(it) }
    private val hints = on(Settings.PREF_SHOW_HINTS, Defaults.PREF_SHOW_HINTS)
    private val vibration = on(Settings.PREF_VIBRATE_ON, Defaults.PREF_VIBRATE_ON)
    private val sound = on(Settings.PREF_SOUND_ON, Defaults.PREF_SOUND_ON)

    private val autocorrect = on(Settings.PREF_AUTO_CORRECTION, Defaults.PREF_AUTO_CORRECTION)
    private val smart = on(SmartCorrect.PREF_ENABLED, true)
    private val sentence = on(SmartCorrect.PREF_NEURAL, true)
    private val revise = on(SmartCorrect.PREF_REVISE, true)
    private val suggestionBar = Need(Settings.PREF_TOOLBAR_MODE, false) {
        Settings.readToolbarMode(it) in listOf(ToolbarMode.SUGGESTION_STRIP, ToolbarMode.EXPANDABLE)
    }
    private val suggestions = on(Settings.PREF_SHOW_SUGGESTIONS, Defaults.PREF_SHOW_SUGGESTIONS)
    private val suggestionsOrAutocorrect = Need(Settings.PREF_SHOW_SUGGESTIONS) {
        autocorrect.isMet(it) || suggestionBar.isMet(it) && suggestions.isMet(it)
    }
    private val alwaysSuggest = on(Settings.PREF_ALWAYS_SHOW_SUGGESTIONS, Defaults.PREF_ALWAYS_SHOW_SUGGESTIONS)
    private val punctuation = on(Settings.PREF_SUGGEST_PUNCTUATION, Defaults.PREF_SUGGEST_PUNCTUATION)
    private val learning = on(Settings.PREF_KEY_USE_PERSONALIZED_DICTS, Defaults.PREF_KEY_USE_PERSONALIZED_DICTS)

    private val swipeTyping = on(Settings.PREF_GESTURE_INPUT, Defaults.PREF_GESTURE_INPUT)
    private val swipePreview = on(Settings.PREF_GESTURE_FLOATING_PREVIEW_TEXT, Defaults.PREF_GESTURE_FLOATING_PREVIEW_TEXT)
    private val swipeTrail = Need(Settings.PREF_GESTURE_PREVIEW_TRAIL) {
        it.getBoolean(Settings.PREF_GESTURE_PREVIEW_TRAIL, Defaults.PREF_GESTURE_PREVIEW_TRAIL) || swipePreview.isMet(it)
    }
    private val touchpad = Need(Settings.PREF_SPACE_VERTICAL_SWIPE, false) {
        Settings.readVerticalSpaceSwipe(it) == SwipeAction.TOUCHPAD_MODE
    }
    private val languageSwipe = Need(Settings.PREF_SPACE_HORIZONTAL_SWIPE, false) {
        Settings.readHorizontalSpaceSwipe(it) == SwipeAction.SWITCH_LANGUAGE || Settings.readVerticalSpaceSwipe(it) == SwipeAction.SWITCH_LANGUAGE
    }

    private fun toolbar(vararg modes: ToolbarMode) = Need(Settings.PREF_TOOLBAR_MODE, false) { Settings.readToolbarMode(it) in modes }
    private val anyToolbar = Need(Settings.PREF_TOOLBAR_MODE, false) { Settings.readToolbarMode(it) != ToolbarMode.HIDDEN }
    private val expandable = toolbar(ToolbarMode.EXPANDABLE)
    private val clipboardToolbar = Need(Settings.PREF_TOOLBAR_MODE, false) {
        anyToolbar.isMet(it) || !it.getBoolean(Settings.PREF_TOOLBAR_HIDING_GLOBAL, Defaults.PREF_TOOLBAR_HIDING_GLOBAL)
    }
    private val clipboardHistory = on(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, Defaults.PREF_ENABLE_CLIPBOARD_HISTORY)
    private val clipboardFiles = on(Settings.PREF_CLIPBOARD_USE_FILES, Defaults.PREF_CLIPBOARD_USE_FILES)

    private val dayNight = on(Settings.PREF_THEME_DAY_NIGHT, Defaults.PREF_THEME_DAY_NIGHT)
    private val keyBorders = on(Settings.PREF_THEME_KEY_BORDERS, Defaults.PREF_THEME_KEY_BORDERS)
    private val split = Need(Settings.PREF_ENABLE_SPLIT_KEYBOARD) { prefs ->
        listOf(Settings.PREF_ENABLE_SPLIT_KEYBOARD, Settings.PREF_ENABLE_SPLIT_KEYBOARD_LANDSCAPE,
            Settings.PREF_ENABLE_SPLIT_KEYBOARD_FOLDED, Settings.PREF_ENABLE_SPLIT_KEYBOARD_FOLDED_LANDSCAPE
        ).any { prefs.getBoolean(it, Defaults.PREF_ENABLE_SPLIT_KEYBOARD) }
    }
    private val emojiSize = Need(Settings.PREF_EMOJI_FONT_SCALE, false) {
        it.getFloat(Settings.PREF_EMOJI_FONT_SCALE, Defaults.PREF_EMOJI_FONT_SCALE) != 1f
    }
    private val emojiVersion = Need(Settings.PREF_EMOJI_MAX_SDK, false) { it.getInt(Settings.PREF_EMOJI_MAX_SDK, 0) >= 24 }

    private val hasVibrator = { _: Context -> AudioAndHapticFeedbackManager.getInstance().hasVibrator() }
    private val dayNightSupported = { _: Context -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.P }

    // ------------------------------------------ pages -------------------------------------------

    val pages: List<Page> = listOf(
        page(LANGUAGES, R.string.settings_page_languages, R.string.settings_page_languages_summary, R.drawable.ic_settings_preferences,
            groups = listOf(
                group(R.string.settings_group_languages,
                    item(SettingsWithoutKey.LANGUAGES, "add keyboard qwerty azerty dvorak multilingual"),
                    item(SettingsWithoutKey.DESIGNER, "custom layout customize editor create own keys move add remove remap letters copy paste esc arrows order toolbar bar buttons"),
                    item(SettingsWithoutKey.LAYOUTS, "symbols numbers numpad emoji bottom row customize"),
                    item(Settings.PREF_LOCALIZED_NUMBER_ROW, "digits arabic hindi numerals", available = {
                        SubtypeSettings.getEnabledSubtypes(true).any { it.locale().language in localesWithLocalizedNumberRow }
                    }),
                ),
                group(R.string.settings_group_clipboard,
                    item(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, "copy paste copied"),
                    item(Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME, "copy paste keep delete how long", clipboardHistory),
                    item(Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST, "copy paste order", clipboardHistory),
                    item(Settings.PREF_CLIPBOARD_USE_FILES, "copy paste pictures photos", clipboardHistory),
                    item(Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT, "copy paste storage", clipboardHistory, clipboardFiles),
                    item(Settings.PREF_SUGGEST_CLIPBOARD_CONTENT, "copy paste copied"),
                ),
                group(R.string.settings_group_switching,
                    item(Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY, "globe change button"),
                    item(Settings.PREF_LANGUAGE_SWITCH_KEY, "globe change button"),
                    item(Settings.PREF_SPACE_TO_CHANGE_LANG, "spacebar hold input method"),
                    item(Settings.PREF_SAVE_SUBTYPE_PER_APP, "each application"),
                ),
            ),
            more = listOf(
                group(R.string.settings_group_special_characters,
                    item(Settings.PREF_MORE_POPUP_KEYS, "accents diacritics umlaut foreign"),
                    item(Settings.PREF_CUSTOM_CURRENCY_KEY, "money dollar euro pound sign"),
                ),
            )
        ),
        page(LOOK, R.string.settings_page_look, R.string.settings_page_look_summary, R.drawable.ic_settings_appearance,
            groups = listOf(
                group(R.string.settings_screen_theme,
                    item(Settings.PREF_THEME_STYLE, "theme design look"),
                    item(Settings.PREF_THEME_COLORS, "colours theme dark light black"),
                    item(Settings.PREF_THEME_DAY_NIGHT, "dark light automatic theme", available = dayNightSupported),
                    item(Settings.PREF_THEME_COLORS_NIGHT, "colours dark black theme", dayNight, available = dayNightSupported),
                    item(Settings.PREF_THEME_KEY_BORDERS, "outline buttons"),
                    item(SettingsWithoutKey.BACKGROUND_IMAGE, "picture photo wallpaper"),
                ),
                group(R.string.settings_group_size,
                    item(Settings.PREF_KEYBOARD_HEIGHT_SCALE_PREFIX, "size bigger smaller taller resize"),
                    item(Settings.PREF_BOTTOM_PADDING_SCALE_PREFIX, "size gap space raise lift move up"),
                    item(Settings.PREF_ENABLE_SPLIT_KEYBOARD, "tablet two halves thumbs"),
                    item(Settings.PREF_SPLIT_SPACER_SCALE_PREFIX, "gap middle", split),
                ),
                group(R.string.settings_group_text_emoji,
                    item(Settings.PREF_FONT_SCALE, "font text bigger letters size"),
                    item(Settings.PREF_EMOJI_FONT_SCALE, "font bigger emojis size smiley"),
                ),
            ),
            more = listOf(
                group(R.string.settings_screen_theme,
                    item(Settings.PREF_ICON_STYLE, "symbols"),
                    item(Settings.PREF_CUSTOM_ICON_NAMES, "symbols change"),
                    item(Settings.PREF_ACCENT_SHIFTED_ICON, "color caps"),
                    item(Settings.PREF_NAVBAR_COLOR, "buttons bottom system bar"),
                    item(SettingsWithoutKey.BACKGROUND_IMAGE_LANDSCAPE, "picture photo wallpaper sideways"),
                ),
                group(R.string.settings_group_size,
                    item(Settings.PREF_BOTTOM_ROW_SCALE_PREFIX, "size space bar taller"),
                    item(Settings.PREF_SIDE_PADDING_SCALE_PREFIX, "size margin narrow edge"),
                    item(Settings.PREF_KEY_GAP_SCALE_PREFIX, "space between spacing", keyBorders),
                ),
                group(R.string.settings_group_text_emoji,
                    item(Settings.PREF_SPACE_BAR_TEXT, "spacebar label name"),
                    item(Settings.PREF_HINT_FONT_SCALE, "small letters corner text", hints),
                    item(SettingsWithoutKey.CUSTOM_FONT, "typeface ttf letters"),
                    item(SettingsWithoutKey.CUSTOM_EMOJI_FONT, "typeface ttf emojis"),
                    item(Settings.PREF_EMOJI_KEY_FIT, "bigger emojis", emojiSize),
                    item(Settings.PREF_EMOJI_MAX_SDK, "android missing new emojis"),
                    item(Settings.PREF_EMOJI_SKIN_TONE, "color emojis hand", emojiVersion),
                ),
            )
        ),
        page(KEYS, R.string.settings_page_keys, R.string.settings_page_keys_summary, R.drawable.ic_settings_layout,
            groups = listOf(
                group(R.string.settings_group_extra_keys,
                    item(Settings.PREF_SHOW_NUMBER_ROW, "digits top"),
                    item(Settings.PREF_NUMBER_ROW_SHIFT_SYMBOLS, "digits caps", numberRow),
                    item(Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS, "digits", noNumberRow),
                    item(Settings.PREF_SHOW_EMOJI_KEY, "smiley button"),
                    item(Settings.PREF_SHOW_DPAD_KEY, "arrows cursor directions"),
                ),
                group(R.string.settings_group_key_press,
                    item(Settings.PREF_VIBRATE_ON, "buzz haptic feedback", available = hasVibrator),
                    item(Settings.PREF_VIBRATION_DURATION_SETTINGS, "buzz haptic strength length", vibration, available = hasVibrator),
                    item(Settings.PREF_VIBRATE_IN_DND_MODE, "buzz haptic silent dnd", vibration, available = hasVibrator),
                    item(Settings.PREF_SOUND_ON, "click noise audio"),
                    item(Settings.PREF_KEYPRESS_SOUND_VOLUME, "loud quiet click noise", sound),
                    item(Settings.PREF_POPUP_ON, "preview bubble enlarge letter"),
                ),
                group(R.string.settings_group_long_press,
                    item(Settings.PREF_KEY_LONGPRESS_TIMEOUT, "hold time duration speed"),
                    item(Settings.PREF_SHOW_HINTS, "small letters corner symbols"),
                ),
            ),
            more = listOf(
                group(R.string.settings_group_long_press,
                    item(Settings.PREF_SHOW_NUMBER_ROW_HINTS, "small symbols digits", hints, numberRow),
                    item(Settings.PREF_POPUP_KEYS_HINT_ORDER, "small letters corner", hints),
                    item(Settings.PREF_POPUP_KEYS_ORDER, "hold sort"),
                    item(Settings.PREF_SHOW_POPUP_HINTS, "dots corner special"),
                    item(Settings.PREF_REMOVE_REDUNDANT_POPUPS, "duplicate"),
                    item(Settings.PREF_SHOW_TLD_POPUP_KEYS, "web address tld com org email domain"),
                    item(Settings.PREFS_LONG_PRESS_SYMBOLS_FOR_NUMPAD, "hold number pad digits"),
                    item(Settings.PREF_SHOW_EMOJI_DESCRIPTIONS, "name meaning hold"),
                ),
                group(R.string.settings_group_back_to_letters,
                    item(Settings.PREF_ABC_AFTER_SYMBOL_SPACE, "abc return main switch"),
                    item(Settings.PREF_ABC_AFTER_NUMPAD_SPACE, "abc return main switch number pad"),
                    item(Settings.PREF_ABC_AFTER_EMOJI, "abc return main switch close"),
                    item(Settings.PREF_ABC_AFTER_CLIP, "abc return main switch close paste"),
                ),
                group(R.string.settings_group_special_keys,
                    item(Settings.PREF_TIMESTAMP_FORMAT, "date time clock"),
                ),
            )
        ),
        page(CORRECTION, R.string.settings_page_correction, R.string.settings_page_correction_summary, R.drawable.ic_settings_correction,
            groups = listOf(
                group(R.string.settings_group_autocorrect,
                    item(Settings.PREF_AUTO_CORRECTION, "spelling typos mistakes fix"),
                    item(Settings.PREF_BACKSPACE_REVERTS_AUTOCORRECT, "undo delete", autocorrect),
                    item(SmartCorrect.PREF_ENABLED, "ai intelligent learning spelling"),
                    item(SmartCorrect.PREF_AGGRESSIVENESS, "ai strength strong weak more less", smart),
                    item(SmartCorrect.PREF_NEURAL, "ai llm language model context grammar", smart),
                    item(SmartCorrect.PREF_REVISE, "ai previous past", autocorrect, smart, sentence),
                    item(SmartCorrect.PREF_REVISE_COUNT, "ai previous number how many", autocorrect, smart, sentence, revise),
                    item(SmartCorrect.PREF_SYMBOL_FIX, "ai punctuation numbers", autocorrect, smart, sentence),
                ),
                group(R.string.settings_category_suggestions,
                    item(Settings.PREF_SHOW_SUGGESTIONS, "predictions words bar strip", suggestionBar),
                    item(Settings.PREF_SUGGEST_EMOJIS, "smiley emoticon", suggestionsOrAutocorrect),
                    item(Settings.PREF_BIGRAM_PREDICTIONS, "predict prediction following"),
                    item(Settings.PREF_BLOCK_POTENTIALLY_OFFENSIVE, "swear curse bad words profanity filter"),
                ),
                group(R.string.settings_group_spaces_capitals,
                    item(Settings.PREF_AUTO_CAP, "uppercase shift sentence"),
                    item(Settings.PREF_KEY_USE_DOUBLE_SPACE_PERIOD, "dot full stop spacebar twice"),
                    item(Settings.PREF_AUTOSPACE_AFTER_PUNCTUATION, "automatic comma dot"),
                    item(Settings.PREF_PUNCTUATION_BEFORE_SPACE, "remove delete fix comma period dot full stop question exclamation mark"),
                    item(Settings.PREF_AUTOSPACE_AFTER_SUGGESTION, "automatic"),
                ),
            ),
            more = listOf(
                group(R.string.settings_group_autocorrect,
                    item(Settings.PREF_AUTO_CORRECT_CONFIDENCE, "strength strong weak threshold", autocorrect),
                    item(Settings.PREF_MORE_AUTO_CORRECTION, "fields everywhere", autocorrect),
                    item(Settings.PREF_AUTOCORRECT_SHORTCUTS, "abbreviations expand text", autocorrect),
                    item(Settings.PREF_AUTOCORRECT_CAPITALIZED_SUGGESTION, "uppercase shift", autocorrect),
                    item(Settings.PREF_URL_DETECTION, "web address link email website"),
                    item(Settings.PREF_SPELLCHECK_SUGGEST, "red underline spell checker",
                        available = { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }),
                ),
                group(R.string.settings_category_suggestions,
                    item(Settings.PREF_CENTER_SUGGESTION_TEXT_TO_ENTER, "center space", suggestionBar, suggestions),
                    item(Settings.PREF_INLINE_EMOJI_SEARCH, "colon smiley find", suggestionsOrAutocorrect),
                    item(Settings.PREF_ALWAYS_SHOW_SUGGESTIONS, "force apps", suggestionBar, suggestions),
                    item(Settings.PREF_ALWAYS_SHOW_SUGGESTIONS_EXCEPT_WEB_TEXT, "browser website", suggestionBar, suggestions, alwaysSuggest),
                    item(Settings.PREF_SUGGEST_PUNCTUATION, "comma dot question mark"),
                    item(Settings.PREF_PUNCTUATION_SUGGESTIONS, "comma dot customize", punctuation),
                ),
                group(R.string.settings_group_spaces_capitals,
                    item(Settings.PREF_SHIFT_REMOVES_AUTOSPACE, "automatic"),
                ),
            )
        ),
        page(SWIPING, R.string.settings_page_swiping, R.string.settings_page_swiping_summary, R.drawable.ic_settings_gesture,
            groups = listOf(
                group(R.string.settings_group_swipe_typing,
                    item(Settings.PREF_GESTURE_INPUT, "glide gesture slide swype", available = swipeAvailable),
                    item(Settings.PREF_GESTURE_PREVIEW_TRAIL, "glide gesture line", swipeTyping, available = swipeAvailable),
                    item(Settings.PREF_GESTURE_FLOATING_PREVIEW_TEXT, "glide gesture word popup", swipeTyping, available = swipeAvailable),
                    item(Settings.PREF_GESTURE_FLOATING_PREVIEW_DYNAMIC, "glide gesture follow finger", swipeTyping, swipePreview, available = swipeAvailable),
                    item(Settings.PREF_AUTOSPACE_BEFORE_GESTURE_TYPING, "glide gesture automatic", swipeTyping, available = swipeAvailable),
                    item(Settings.PREF_AUTOSPACE_AFTER_GESTURE_TYPING, "glide gesture automatic", swipeTyping, available = swipeAvailable),
                ),
                group(R.string.settings_group_space_bar,
                    item(Settings.PREF_SPACE_HORIZONTAL_SWIPE, "spacebar gesture cursor left right move"),
                    item(Settings.PREF_SPACE_VERTICAL_SWIPE, "spacebar gesture cursor up down hide touchpad move"),
                    item(Settings.PREF_LANGUAGE_SWIPE_DISTANCE, "spacebar gesture sensitivity", languageSwipe),
                    item(Settings.PREF_TOUCHPAD_SENSITIVITY, "spacebar mouse cursor speed", touchpad),
                    item(Settings.PREF_TOUCHPAD_EDGE_SCROLL, "spacebar mouse cursor", touchpad),
                ),
                group(R.string.settings_group_delete_key,
                    item(Settings.PREF_DELETE_SWIPE, "backspace gesture erase words"),
                ),
            ),
            more = listOf(
                group(R.string.settings_group_swipe_typing,
                    item(Settings.PREF_GESTURE_FAST_TYPING_COOLDOWN, "glide gesture accidental delay", swipeTyping, available = swipeAvailable),
                    item(Settings.PREF_GESTURE_TRAIL_FADEOUT_DURATION, "glide gesture line fade time", swipeTyping, swipeTrail, available = swipeAvailable),
                    // the built-in decoder reads one word per swipe
                    item(Settings.PREF_GESTURE_SPACE_AWARE, "glide gesture several words", swipeTyping, available = { JniUtils.sHaveGestureLib }),
                    item(SettingsWithoutKey.LOAD_GESTURE_LIB, "glide gesture google file so", available = { BuildConfig.BUILD_TYPE != "nouserlib" }),
                ),
            )
        ),
        page(WORDS, R.string.settings_page_words, R.string.settings_page_words_summary, R.drawable.ic_dictionary,
            groups = listOf(
                group(R.string.settings_group_your_words,
                    item(SettingsWithoutKey.TEXT_SHORTCUTS, "custom shortcut words abbreviation snippet expand replace add"),
                    item(SettingsWithoutKey.EDIT_PERSONAL_DICTIONARY, "add custom words names"),
                    item(SettingsWithoutKey.SMART_CORRECT_STATUS, "ai model speed corrections forget", smart),
                    item(SettingsWithoutKey.DICTIONARIES, "download add language word list emoji"),
                ),
                group(R.string.settings_group_learning,
                    item(Settings.PREF_ALWAYS_INCOGNITO_MODE, "private privacy secret"),
                    item(Settings.PREF_KEY_USE_PERSONALIZED_DICTS, "privacy history remember"),
                    item(Settings.PREF_ADD_TO_PERSONAL_DICTIONARY, "learn save automatic", learning),
                    item(Settings.PREF_USE_CONTACTS, "people names privacy"),
                    item(Settings.PREF_USE_APPS, "applications names"),
                    item(SettingsWithoutKey.SMART_CORRECT_RESET, "delete clear reset ai privacy"),
                ),
            )
        ),
        page(SYSTEM, R.string.settings_page_system, R.string.settings_page_system_summary, R.drawable.ic_settings_about,
            groups = listOf(
                group(R.string.profiles,
                    item(SettingsWithoutKey.PROFILES, "account user personal work professional private switch separate duplicate copy"),
                ),
                group(R.string.settings_group_backup,
                    item(SettingsWithoutKey.BACKUP_RESTORE, "save export import transfer new phone"),
                ),
                group(R.string.settings_group_physical_keyboard,
                    item(Settings.PREF_ENABLE_HARDWARE_KEYBOARD, "bluetooth usb external"),
                    item(Settings.PREF_ENABLE_EMOJI_ALT_PHYSICAL_KEY, "bluetooth usb external hardware"),
                    item(Settings.PREF_SHOW_ONLY_TOOLBAR_WITH_HARDWARE_KEYBOARD, "bluetooth usb external hardware", anyToolbar),
                ),
                group(R.string.settings_group_help,
                    item(SettingsWithoutKey.GITHUB_WIKI, "help manual guide documentation faq"),
                    item(SettingsWithoutKey.HIDDEN_FEATURES, "tips tricks help"),
                    item(SettingsWithoutKey.COMMUNITY_LINKS, "forum chat help contact"),
                ),
                group(R.string.settings_group_about,
                    item(SettingsWithoutKey.APP, "about"),
                    item(SettingsWithoutKey.VERSION, "about update number"),
                    item(SettingsWithoutKey.LICENSE, "about gpl"),
                    item(SettingsWithoutKey.GITHUB, "about source code"),
                ),
            ),
            more = listOf(
                group(R.string.settings_group_troubleshooting,
                    item(SettingsWithoutKey.SAVE_LOG, "bug error crash report problem"),
                    item(Settings.PREF_SHOW_SETUP_WIZARD_ICON, "launcher home screen",
                        available = { Build.VERSION.SDK_INT < Build.VERSION_CODES.Q }),
                    item(SettingsWithoutKey.DEBUG_SETTINGS, "developer", available = {
                        BuildConfig.DEBUG || it.prefs().getBoolean(DebugSettings.PREF_SHOW_DEBUG_SETTINGS, Defaults.PREF_SHOW_DEBUG_SETTINGS)
                    }),
                ),
            )
        ),
        // last, so in search the settings of the main pages come first
        // a tab of the designer, not a page of its own
        page(TOOLBAR, R.string.designer, null, null, parent = LANGUAGES,
            groups = listOf(
                group(R.string.settings_screen_toolbar,
                    item(Settings.PREF_TOOLBAR_MODE, "bar strip above show hide off"),
                    item(Settings.PREF_TOOLBAR_HIDING_GLOBAL, "bar", toolbar(ToolbarMode.HIDDEN)),
                    item(Settings.PREF_TOOLBAR_KEYS, "buttons customize add reorder", toolbar(ToolbarMode.EXPANDABLE, ToolbarMode.TOOLBAR_KEYS)),
                    item(Settings.PREF_PINNED_TOOLBAR_KEYS, "buttons customize always", toolbar(ToolbarMode.EXPANDABLE, ToolbarMode.SUGGESTION_STRIP)),
                    item(SettingsWithoutKey.PROFILE_BUTTON, "switch account user personal work", toolbar(ToolbarMode.EXPANDABLE, ToolbarMode.TOOLBAR_KEYS)),
                    item(SettingsWithoutKey.CHARACTER_SEARCH_BUTTON, "find special symbol unicode any sign", toolbar(ToolbarMode.EXPANDABLE, ToolbarMode.TOOLBAR_KEYS)),
                ),
                group(R.string.settings_group_toolbar_opening,
                    item(Settings.PREF_TOOLBAR_SWIPE_DOWN_TO_HIDE, "gesture close dismiss", anyToolbar),
                    item(Settings.PREF_AUTO_SHOW_TOOLBAR, "automatic open", expandable),
                    item(Settings.PREF_AUTO_HIDE_TOOLBAR, "automatic close", expandable),
                ),
            ),
            more = listOf(
                group(R.string.settings_screen_toolbar,
                    item(Settings.PREF_QUICK_PIN_TOOLBAR_KEYS, "buttons hold", expandable),
                    item(Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, "buttons customize copy paste", clipboardToolbar),
                    item(Settings.PREF_TOOLBAR_CUSTOM_KEY_CODES, "buttons action code", clipboardToolbar),
                    item(Settings.PREF_VARIABLE_TOOLBAR_DIRECTION, "right to left rtl arabic hebrew", anyToolbar),
                ),
            )
        ),
        page(LAYOUTS, R.string.settings_screen_secondary_layouts, null, null, parent = LANGUAGES,
            groups = listOf(
                group(R.string.settings_group_layouts,
                    *LayoutType.entries.filter { it != LayoutType.MAIN }.map { item(Settings.PREF_LAYOUT_PREFIX + it.name, "layout customize") }.toTypedArray()
                )
            )
        ),
    )

    private val pagesById = pages.associateBy { it.id }
    private val places = LinkedHashMap<String, Place>().apply {
        for (page in pages) for (group in page.allGroups) for (item in group.items)
            require(put(item.key, Place(page, group, item, group in page.more)) == null) { "${item.key} has two places" }
    }

    val allPlaces: Collection<Place> get() = places.values
    fun page(id: String): Page? = pagesById[id]
    fun place(key: String): Place? = places[key]

    /** what the item depends on, if that is on the same page: then it is shown as belonging to it */
    fun parentOnPage(place: Place): String? =
        place.item.needs.lastOrNull { need -> need.isPart && place.group.items.any { it.key == need.key } }?.key
}

private val swipeAvailable = { _: Context -> JniUtils.HAVE_SWIPE_TYPING }

private fun item(key: String, words: String, vararg needs: Need, available: (Context) -> Boolean = { true }) =
    Item(key, words, needs.toList(), available)

private fun group(@StringRes title: Int, vararg items: Item) = Group(title, items.toList())

private fun page(id: String, @StringRes title: Int, @StringRes summary: Int?, @DrawableRes icon: Int?, parent: String? = null,
                 groups: List<Group>, more: List<Group> = emptyList()) = Page(id, title, summary, icon, parent, groups, more)
