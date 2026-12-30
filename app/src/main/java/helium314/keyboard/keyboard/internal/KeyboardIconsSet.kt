package helium314.keyboard.keyboard.internal

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.customIconIds
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.prefs
import java.util.Locale

class KeyboardIconsSet private constructor() {
    var iconIds = emptyMap<String, Int>()
        private set
    private val iconsByName = HashMap<String, Drawable>(80)

    fun loadIcons(context: Context) {
        val prefs = context.prefs()
        val defaultIds = getIconsForStyle(prefs.getString(Settings.PREF_THEME_STYLE, Defaults.PREF_THEME_STYLE))
        val overrideIds = customIconIds(context, prefs)
        val ids = if (overrideIds.isEmpty()) defaultIds else defaultIds + overrideIds
        if (!needsReload && ids == iconIds) return
        iconIds = ids
        iconsByName.clear()
        ids.forEach { (name, id) ->
            try {
                val icon = ContextCompat.getDrawable(context, id) ?: return@forEach
                icon.setBounds(0, 0, icon.intrinsicWidth, icon.intrinsicHeight)
                iconsByName[name] = icon
            } catch (_: Resources.NotFoundException) {
                Log.w(TAG, "Drawable resource for icon $name not found")
            }
        }
        needsReload = false
    }

    fun getIconDrawable(name: String?): Drawable? = name?.lowercase(Locale.US)?.let {
        iconsByName[it] ?: iconsByName[alternativeNames[it]]
    }

    /** gets drawable from resources, with mutate (might be necessary to avoid coloring issues...) */
    fun getNewDrawable(name: String?, context: Context): Drawable? = name?.lowercase(Locale.US)?.let { name ->
        (iconIds[name] ?: iconIds[alternativeNames[name]])?.let { ContextCompat.getDrawable(context, it)?.mutate() }
    }

    companion object {
        private val TAG = KeyboardIconsSet::class.simpleName
        const val PREFIX_ICON = "!icon/"

        const val NAME_SHIFT_KEY = "shift_key"
        const val NAME_SHIFT_KEY_SHIFTED = "shift_key_shifted"
        const val NAME_SHIFT_KEY_LOCKED = "shift_key_locked"
        const val NAME_DELETE_KEY = "delete_key"
        const val NAME_SPACE_KEY = "space_key"
        const val NAME_SPACE_KEY_FOR_NUMBER_LAYOUT = "space_key_for_number_layout"
        const val NAME_ENTER_KEY = "enter_key"
        const val NAME_GO_KEY = "go_key"
        const val NAME_SEARCH_KEY = "search_key"
        const val NAME_SEND_KEY = "send_key"
        const val NAME_NEXT_KEY = "next_key"
        const val NAME_DONE_KEY = "done_key"
        const val NAME_PREVIOUS_KEY = "previous_key"
        const val NAME_TAB_KEY = "tab_key"
        const val NAME_SHORTCUT_KEY_DISABLED = "shortcut_key_disabled"
        const val NAME_LANGUAGE_SWITCH_KEY = "language_switch_key"
        const val NAME_ZWNJ_KEY = "zwnj_key"
        const val NAME_ZWJ_KEY = "zwj_key"
        const val NAME_STOP_ONEHANDED_KEY = "stop_onehanded_mode_key"
        const val NAME_SWITCH_ONEHANDED_KEY = "switch_onehanded_key"
        const val NAME_RESIZE_ONEHANDED_KEY = "resize_onehanded_key"
        const val NAME_TOOLBAR_KEY = "toolbar_key"
        const val NAME_BIN = "bin"

        // names used in the past, and we can't just delete them because they might still be in use in some layouts
        // (also some of them are in use for internal layouts, but there we could just remove them...)
        private val alternativeNames = hashMapOf(
            "clear_clipboard_key" to ToolbarKey.CLEAR_CLIPBOARD.name.lowercase(Locale.US),
            "shortcut_key" to ToolbarKey.VOICE.name.lowercase(Locale.US),
            "emoji_action_key" to ToolbarKey.EMOJI.name.lowercase(Locale.US),
            "emoji_normal_key" to ToolbarKey.EMOJI.name.lowercase(Locale.US),
            "clipboard_action_key" to ToolbarKey.CLIPBOARD.name.lowercase(Locale.US),
            "clipboard_normal_key" to ToolbarKey.CLIPBOARD.name.lowercase(Locale.US),
            "cut_key" to ToolbarKey.CUT.name.lowercase(Locale.US),
            "incognito_key" to ToolbarKey.INCOGNITO.name.lowercase(Locale.US),
            "settings_key" to ToolbarKey.SETTINGS.name.lowercase(Locale.US),
            "start_onehanded_mode_key" to ToolbarKey.ONE_HANDED.name.lowercase(Locale.US),
        )

        // todo: incognito and force incognito should not be the same? or not the same as toolbar key?
        // not used by a style because it's incomplete and has different sizes, but the icons can be selected
        private val keyboardIconsHolo by lazy { hashMapOf(
            NAME_SHIFT_KEY to                   R.drawable.sym_keyboard_shift_holo,
            NAME_SHIFT_KEY_SHIFTED to           R.drawable.sym_keyboard_shifted_holo,
            NAME_SHIFT_KEY_LOCKED to            R.drawable.sym_keyboard_shift_lock_holo,
            NAME_DELETE_KEY to                  R.drawable.sym_keyboard_delete_holo,
//            NAME_SPACE_KEY to                   null,
            NAME_ENTER_KEY to                   R.drawable.sym_keyboard_return_holo,
//            NAME_GO_KEY to                      null,
            NAME_SEARCH_KEY to                  R.drawable.sym_keyboard_search_holo,
//            NAME_SEND_KEY to                    null,
//            NAME_DONE_KEY to                    null,
//            NAME_NEXT_KEY to                    null,
//            NAME_PREVIOUS_KEY to                null,
            NAME_TAB_KEY to                     R.drawable.sym_keyboard_tab_holo,
            NAME_SPACE_KEY_FOR_NUMBER_LAYOUT to R.drawable.sym_keyboard_space_holo,
            NAME_SHORTCUT_KEY_DISABLED to       R.drawable.sym_keyboard_voice_off_holo,
            NAME_LANGUAGE_SWITCH_KEY to         R.drawable.sym_keyboard_language_switch,
            NAME_ZWNJ_KEY to                    R.drawable.sym_keyboard_zwnj_holo,
            NAME_ZWJ_KEY to                     R.drawable.sym_keyboard_zwj_holo,
            NAME_STOP_ONEHANDED_KEY to          R.drawable.sym_keyboard_stop_onehanded_holo,
            NAME_SWITCH_ONEHANDED_KEY to        R.drawable.ic_arrow_left,
            NAME_RESIZE_ONEHANDED_KEY to        R.drawable.ic_arrow_horizontal,
            NAME_TOOLBAR_KEY to                 R.drawable.ic_arrow_right,
            NAME_BIN to                         R.drawable.ic_bin,
        ).apply {
            ToolbarKey.entries.forEach {
                put(it.name.lowercase(Locale.US), when (it) {
                    ToolbarKey.VOICE -> R.drawable.sym_keyboard_voice_holo
                    ToolbarKey.CLIPBOARD -> R.drawable.sym_keyboard_clipboard_holo
                    ToolbarKey.NUMPAD -> R.drawable.sym_keyboard_numpad_key_holo
                    ToolbarKey.DPAD -> R.drawable.ic_dpad
                    ToolbarKey.UNDO -> R.drawable.ic_undo
                    ToolbarKey.REDO -> R.drawable.ic_redo
                    ToolbarKey.SETTINGS -> R.drawable.sym_keyboard_settings_holo
                    ToolbarKey.SELECT_ALL -> R.drawable.ic_select_all
                    ToolbarKey.SELECT_WORD -> R.drawable.ic_select
                    ToolbarKey.COPY -> R.drawable.sym_keyboard_copy
                    ToolbarKey.CUT -> R.drawable.sym_keyboard_cut
                    ToolbarKey.PASTE -> R.drawable.sym_keyboard_paste
                    ToolbarKey.ONE_HANDED -> R.drawable.sym_keyboard_start_onehanded_holo
                    ToolbarKey.FLOATING -> R.drawable.ic_drag_indicator
                    ToolbarKey.INCOGNITO -> R.drawable.sym_keyboard_incognito_holo
                    ToolbarKey.AUTOCORRECT -> R.drawable.ic_autocorrect
                    ToolbarKey.CLEAR_CLIPBOARD -> R.drawable.sym_keyboard_clear_clipboard_holo
                    ToolbarKey.CLOSE_HISTORY -> R.drawable.ic_close
                    ToolbarKey.EMOJI -> R.drawable.sym_keyboard_smiley_holo
                    ToolbarKey.LEFT -> R.drawable.ic_dpad_left
                    ToolbarKey.RIGHT -> R.drawable.ic_dpad_right
                    ToolbarKey.UP -> R.drawable.ic_dpad_up
                    ToolbarKey.DOWN -> R.drawable.ic_dpad_down
                    ToolbarKey.WORD_LEFT -> R.drawable.ic_word_left
                    ToolbarKey.WORD_RIGHT -> R.drawable.ic_word_right
                    ToolbarKey.PAGE_UP -> R.drawable.ic_page_up
                    ToolbarKey.PAGE_DOWN -> R.drawable.ic_page_down
                    ToolbarKey.FULL_LEFT -> R.drawable.ic_to_start
                    ToolbarKey.FULL_RIGHT -> R.drawable.ic_to_end
                    ToolbarKey.PAGE_START -> R.drawable.ic_page_start
                    ToolbarKey.PAGE_END -> R.drawable.ic_page_end
                    ToolbarKey.SPLIT -> R.drawable.ic_ime_switcher
                    ToolbarKey.BACKGROUND_GATHERING -> R.drawable.ic_settings_gesture
                    ToolbarKey.PROFILE -> R.drawable.ic_profile
                    ToolbarKey.CHARACTER_SEARCH -> R.drawable.ic_character_search
                    ToolbarKey.LANGUAGE_SWITCH -> R.drawable.sym_keyboard_language_switch
                })
            }
        } }

        private val keyboardIconsMaterial by lazy { hashMapOf(
            NAME_SHIFT_KEY to                   R.drawable.sym_keyboard_shift_lxx,
            NAME_SHIFT_KEY_SHIFTED to           R.drawable.sym_keyboard_shifted_lxx,
            NAME_SHIFT_KEY_LOCKED to            R.drawable.sym_keyboard_shift_lock_lxx,
            NAME_DELETE_KEY to                  R.drawable.sym_keyboard_delete_lxx,
//            NAME_SPACE_KEY to                   null,
            NAME_ENTER_KEY to                   R.drawable.sym_keyboard_return_lxx,
            NAME_GO_KEY to                      R.drawable.sym_keyboard_go_lxx,
            NAME_SEARCH_KEY to                  R.drawable.sym_keyboard_search_lxx,
            NAME_SEND_KEY to                    R.drawable.ic_send_outlined,
            NAME_DONE_KEY to                    R.drawable.sym_keyboard_done_lxx,
            NAME_NEXT_KEY to                    R.drawable.ic_arrow_right,
            NAME_PREVIOUS_KEY to                R.drawable.ic_arrow_left,
            NAME_TAB_KEY to                     R.drawable.sym_keyboard_tab_lxx,
            NAME_SPACE_KEY_FOR_NUMBER_LAYOUT to R.drawable.sym_keyboard_space_lxx,
            NAME_SHORTCUT_KEY_DISABLED to       R.drawable.ic_voice_off_outlined,
            NAME_LANGUAGE_SWITCH_KEY to         R.drawable.sym_keyboard_language_switch_lxx,
            NAME_ZWNJ_KEY to                    R.drawable.sym_keyboard_zwnj_lxx,
            NAME_ZWJ_KEY to                     R.drawable.sym_keyboard_zwj_lxx,
            NAME_STOP_ONEHANDED_KEY to          R.drawable.sym_keyboard_stop_onehanded_lxx,
            NAME_SWITCH_ONEHANDED_KEY to        R.drawable.ic_arrow_left,
            NAME_RESIZE_ONEHANDED_KEY to        R.drawable.ic_arrow_horizontal,
            NAME_TOOLBAR_KEY to                 R.drawable.ic_arrow_right,
            NAME_BIN to                         R.drawable.ic_bin_outlined,
        ).apply {
            ToolbarKey.entries.forEach {
                put(it.name.lowercase(Locale.US), when (it) {
                    ToolbarKey.VOICE -> R.drawable.ic_voice_outlined
                    ToolbarKey.CLIPBOARD -> R.drawable.sym_keyboard_clipboard_lxx
                    ToolbarKey.NUMPAD -> R.drawable.sym_keyboard_numpad_key_lxx
                    ToolbarKey.DPAD -> R.drawable.ic_dpad
                    ToolbarKey.UNDO -> R.drawable.ic_undo_outlined
                    ToolbarKey.REDO -> R.drawable.ic_redo_outlined
                    ToolbarKey.SETTINGS -> R.drawable.ic_settings_outlined
                    ToolbarKey.SELECT_ALL -> R.drawable.ic_select_all
                    ToolbarKey.SELECT_WORD -> R.drawable.ic_select
                    ToolbarKey.COPY -> R.drawable.ic_copy_outlined
                    ToolbarKey.CUT -> R.drawable.sym_keyboard_cut
                    ToolbarKey.PASTE -> R.drawable.ic_paste_outlined
                    ToolbarKey.ONE_HANDED -> R.drawable.ic_one_handed_outlined
                    ToolbarKey.FLOATING -> R.drawable.ic_drag_indicator
                    ToolbarKey.INCOGNITO -> R.drawable.ic_incognito_outlined
                    ToolbarKey.AUTOCORRECT -> R.drawable.ic_autocorrect
                    ToolbarKey.CLEAR_CLIPBOARD -> R.drawable.ic_clear_clipboard_outlined
                    ToolbarKey.CLOSE_HISTORY -> R.drawable.ic_close
                    ToolbarKey.EMOJI -> R.drawable.sym_keyboard_smiley_lxx
                    ToolbarKey.LEFT -> R.drawable.ic_dpad_left
                    ToolbarKey.RIGHT -> R.drawable.ic_dpad_right
                    ToolbarKey.UP -> R.drawable.ic_dpad_up
                    ToolbarKey.DOWN -> R.drawable.ic_dpad_down
                    ToolbarKey.WORD_LEFT -> R.drawable.ic_word_left
                    ToolbarKey.WORD_RIGHT -> R.drawable.ic_word_right
                    ToolbarKey.PAGE_UP -> R.drawable.ic_page_up
                    ToolbarKey.PAGE_DOWN -> R.drawable.ic_page_down
                    ToolbarKey.FULL_LEFT -> R.drawable.ic_to_start
                    ToolbarKey.FULL_RIGHT -> R.drawable.ic_to_end
                    ToolbarKey.PAGE_START -> R.drawable.ic_page_start
                    ToolbarKey.PAGE_END -> R.drawable.ic_page_end
                    ToolbarKey.SPLIT -> R.drawable.ic_split_outlined
                    ToolbarKey.BACKGROUND_GATHERING -> R.drawable.ic_settings_gesture
                    ToolbarKey.PROFILE -> R.drawable.ic_profile
                    ToolbarKey.CHARACTER_SEARCH -> R.drawable.ic_character_search
                    ToolbarKey.LANGUAGE_SWITCH -> R.drawable.sym_keyboard_language_switch_lxx
                })
            }
        } }

        private val keyboardIconsRounded by lazy { hashMapOf(
            NAME_SHIFT_KEY to                   R.drawable.sym_keyboard_shift_rounded,
            NAME_SHIFT_KEY_SHIFTED to           R.drawable.sym_keyboard_shifted_rounded,
            NAME_SHIFT_KEY_LOCKED to            R.drawable.sym_keyboard_shift_lock_rounded,
            NAME_DELETE_KEY to                  R.drawable.sym_keyboard_delete_rounded,
//            NAME_SPACE_KEY to                   null,
            NAME_ENTER_KEY to                   R.drawable.sym_keyboard_return_rounded,
            NAME_GO_KEY to                      R.drawable.sym_keyboard_go_rounded,
            NAME_SEARCH_KEY to                  R.drawable.sym_keyboard_search_rounded,
            NAME_SEND_KEY to                    R.drawable.sym_keyboard_send_rounded,
            NAME_DONE_KEY to                    R.drawable.sym_keyboard_done_rounded,
            NAME_NEXT_KEY to                    R.drawable.ic_arrow_right_rounded,
            NAME_PREVIOUS_KEY to                R.drawable.ic_arrow_left_rounded,
            NAME_TAB_KEY to                     R.drawable.sym_keyboard_tab_rounded,
            NAME_SPACE_KEY_FOR_NUMBER_LAYOUT to R.drawable.sym_keyboard_space_rounded,
            NAME_SHORTCUT_KEY_DISABLED to       R.drawable.sym_keyboard_voice_off_rounded,
            NAME_LANGUAGE_SWITCH_KEY to         R.drawable.sym_keyboard_language_switch_lxx,
            NAME_ZWNJ_KEY to                    R.drawable.sym_keyboard_zwnj_lxx,
            NAME_ZWJ_KEY to                     R.drawable.sym_keyboard_zwj_lxx,
            NAME_STOP_ONEHANDED_KEY to          R.drawable.sym_keyboard_stop_onehanded_rounded,
            NAME_SWITCH_ONEHANDED_KEY to        R.drawable.ic_arrow_left_rounded,
            NAME_RESIZE_ONEHANDED_KEY to        R.drawable.ic_arrow_horizontal_rounded,
            NAME_TOOLBAR_KEY to                 R.drawable.ic_arrow_right_rounded,
            NAME_BIN to                         R.drawable.ic_bin_rounded,
        ).apply {
            ToolbarKey.entries.forEach {
                put(it.name.lowercase(Locale.US), when (it) {
                    ToolbarKey.VOICE -> R.drawable.sym_keyboard_voice_rounded
                    ToolbarKey.CLIPBOARD -> R.drawable.sym_keyboard_clipboard_rounded
                    ToolbarKey.NUMPAD -> R.drawable.sym_keyboard_numpad_key_lxx
                    ToolbarKey.DPAD -> R.drawable.ic_dpad_rounded
                    ToolbarKey.UNDO -> R.drawable.ic_undo_rounded
                    ToolbarKey.REDO -> R.drawable.ic_redo_rounded
                    ToolbarKey.SETTINGS -> R.drawable.sym_keyboard_settings_rounded
                    ToolbarKey.SELECT_ALL -> R.drawable.ic_select_all_rounded
                    ToolbarKey.SELECT_WORD -> R.drawable.ic_select_rounded
                    ToolbarKey.COPY -> R.drawable.ic_copy_round
                    ToolbarKey.CUT -> R.drawable.sym_keyboard_cut_rounded
                    ToolbarKey.PASTE -> R.drawable.sym_keyboard_paste_rounded
                    ToolbarKey.ONE_HANDED -> R.drawable.sym_keyboard_start_onehanded_rounded
                    ToolbarKey.FLOATING -> R.drawable.ic_drag_indicator
                    ToolbarKey.INCOGNITO -> R.drawable.ic_incognito_round
                    ToolbarKey.AUTOCORRECT -> R.drawable.ic_autocorrect_rounded
                    ToolbarKey.CLEAR_CLIPBOARD -> R.drawable.ic_clear_clipboard_round
                    ToolbarKey.CLOSE_HISTORY -> R.drawable.ic_close_rounded
                    ToolbarKey.EMOJI -> R.drawable.sym_keyboard_smiley_rounded
                    ToolbarKey.LEFT -> R.drawable.ic_dpad_left_rounded
                    ToolbarKey.RIGHT -> R.drawable.ic_dpad_right_rounded
                    ToolbarKey.UP -> R.drawable.ic_dpad_up_rounded
                    ToolbarKey.DOWN -> R.drawable.ic_dpad_down_rounded
                    ToolbarKey.WORD_LEFT -> R.drawable.ic_word_left_rounded
                    ToolbarKey.WORD_RIGHT -> R.drawable.ic_word_right_rounded
                    ToolbarKey.PAGE_UP -> R.drawable.ic_page_up_rounded
                    ToolbarKey.PAGE_DOWN -> R.drawable.ic_page_down_rounded
                    ToolbarKey.FULL_LEFT -> R.drawable.ic_to_start_rounded
                    ToolbarKey.FULL_RIGHT -> R.drawable.ic_to_end_rounded
                    ToolbarKey.PAGE_START -> R.drawable.ic_page_start_rounded
                    ToolbarKey.PAGE_END -> R.drawable.ic_page_end_rounded
                    ToolbarKey.SPLIT -> R.drawable.ic_split_round
                    ToolbarKey.BACKGROUND_GATHERING -> R.drawable.ic_gesture_round
                    ToolbarKey.PROFILE -> R.drawable.ic_profile_round
                    ToolbarKey.CHARACTER_SEARCH -> R.drawable.ic_character_search_round
                    ToolbarKey.LANGUAGE_SWITCH -> R.drawable.sym_keyboard_language_switch_lxx
                })
            }
        } }

        /** every style uses one complete set, so all icons on a keyboard have the same look */
        private fun getIconsForStyle(style: String?) =
            if (style == KeyboardTheme.STYLE_ROUNDED || style == KeyboardTheme.STYLE_PILL || style == KeyboardTheme.STYLE_OUTLINE) keyboardIconsRounded
            else keyboardIconsMaterial

        /** icons that are not used by any style (any more), but can still be selected */
        private val otherIcons by lazy { hashMapOf(
            NAME_SEND_KEY to listOf(R.drawable.sym_keyboard_send_lxx),
            NAME_SHORTCUT_KEY_DISABLED to listOf(R.drawable.sym_keyboard_voice_off_lxx),
            NAME_BIN to listOf(R.drawable.ic_bin),
        ).apply {
            mapOf(
                ToolbarKey.VOICE to listOf(R.drawable.sym_keyboard_voice_lxx),
                ToolbarKey.UNDO to listOf(R.drawable.ic_undo),
                ToolbarKey.REDO to listOf(R.drawable.ic_redo),
                ToolbarKey.SETTINGS to listOf(R.drawable.sym_keyboard_settings_lxx),
                ToolbarKey.COPY to listOf(R.drawable.sym_keyboard_copy, R.drawable.sym_keyboard_copy_rounded),
                ToolbarKey.PASTE to listOf(R.drawable.sym_keyboard_paste),
                ToolbarKey.ONE_HANDED to listOf(R.drawable.sym_keyboard_start_onehanded_lxx),
                ToolbarKey.INCOGNITO to listOf(R.drawable.sym_keyboard_incognito_lxx),
                ToolbarKey.CLEAR_CLIPBOARD to listOf(R.drawable.sym_keyboard_clear_clipboard_lxx, R.drawable.sym_keyboard_clear_clipboard_rounded),
                ToolbarKey.SPLIT to listOf(R.drawable.ic_ime_switcher),
                ToolbarKey.BACKGROUND_GATHERING to listOf(R.drawable.ic_settings_gesture),
                ToolbarKey.PROFILE to listOf(R.drawable.ic_profile),
                ToolbarKey.CHARACTER_SEARCH to listOf(R.drawable.ic_character_search),
            ).forEach { put(it.key.name.lowercase(Locale.US), it.value) }
        } }

        /** clearly different designs, so there are at least 4 to choose from for every icon */
        private val alternativeIcons by lazy { hashMapOf(
            NAME_SHIFT_KEY to listOf(R.drawable.ic_alt_arrow_up_bold_box_outline, R.drawable.ic_alt_format_letter_case),
            NAME_SHIFT_KEY_SHIFTED to listOf(R.drawable.ic_alt_arrow_up_bold_box, R.drawable.ic_alt_format_letter_case_upper),
            NAME_SHIFT_KEY_LOCKED to listOf(R.drawable.ic_alt_lock, R.drawable.ic_alt_caps_lock),
            NAME_DELETE_KEY to listOf(R.drawable.ic_alt_keyboard_backspace, R.drawable.ic_alt_eraser, R.drawable.ic_alt_arrow_left_thick),
            NAME_ENTER_KEY to listOf(R.drawable.ic_alt_arrow_left_bottom_bold, R.drawable.ic_alt_arrow_u_down_left_bold, R.drawable.ic_alt_format_pilcrow),
            NAME_GO_KEY to listOf(R.drawable.ic_alt_arrow_right_bold, R.drawable.ic_alt_arrow_right_circle_outline, R.drawable.ic_alt_open_in_new),
            NAME_SEARCH_KEY to listOf(R.drawable.ic_alt_text_search, R.drawable.ic_alt_magnify_scan, R.drawable.ic_alt_binoculars),
            NAME_SEND_KEY to listOf(R.drawable.ic_alt_send_circle_outline, R.drawable.ic_alt_email_fast_outline),
            NAME_DONE_KEY to listOf(R.drawable.ic_alt_check_circle_outline, R.drawable.ic_alt_check_all, R.drawable.ic_alt_check_decagram_outline),
            NAME_NEXT_KEY to listOf(R.drawable.ic_alt_arrow_right_thick, R.drawable.ic_alt_skip_next, R.drawable.ic_alt_arrow_right_circle_outline),
            NAME_PREVIOUS_KEY to listOf(R.drawable.ic_alt_arrow_left_thick, R.drawable.ic_alt_skip_previous, R.drawable.ic_alt_arrow_left_circle_outline),
            NAME_TAB_KEY to listOf(R.drawable.ic_alt_arrow_expand_right, R.drawable.ic_alt_format_indent_increase, R.drawable.ic_alt_ray_start_arrow),
            NAME_SPACE_KEY_FOR_NUMBER_LAYOUT to listOf(R.drawable.ic_alt_keyboard_space, R.drawable.ic_alt_arrow_left_right, R.drawable.ic_alt_format_letter_spacing),
            NAME_SHORTCUT_KEY_DISABLED to listOf(R.drawable.ic_alt_microphone_variant_off, R.drawable.ic_alt_microphone_message_off),
            NAME_LANGUAGE_SWITCH_KEY to listOf(R.drawable.ic_alt_translate, R.drawable.ic_alt_ideogram_cjk_variant, R.drawable.ic_alt_flag_outline),
            NAME_ZWNJ_KEY to listOf(R.drawable.ic_alt_arrow_split_vertical, R.drawable.ic_alt_link_variant_off),
            NAME_ZWJ_KEY to listOf(R.drawable.ic_alt_arrow_collapse_horizontal, R.drawable.ic_alt_link_variant),
            NAME_STOP_ONEHANDED_KEY to listOf(R.drawable.ic_alt_arrow_expand_horizontal, R.drawable.ic_alt_fullscreen, R.drawable.ic_alt_keyboard_outline),
            NAME_SWITCH_ONEHANDED_KEY to listOf(R.drawable.ic_alt_swap_horizontal, R.drawable.ic_alt_arrow_left_bold, R.drawable.ic_alt_dock_left),
            NAME_RESIZE_ONEHANDED_KEY to listOf(R.drawable.ic_alt_arrow_expand_horizontal, R.drawable.ic_alt_resize_bottom_right, R.drawable.ic_alt_move_resize),
            NAME_TOOLBAR_KEY to listOf(R.drawable.ic_alt_dots_horizontal, R.drawable.ic_alt_menu, R.drawable.ic_alt_arrow_right_drop_circle_outline),
            NAME_BIN to listOf(R.drawable.ic_alt_delete_empty, R.drawable.ic_alt_delete_sweep),
        ).apply {
            mapOf(
                ToolbarKey.VOICE to listOf(R.drawable.ic_alt_microphone_variant, R.drawable.ic_alt_microphone_message, R.drawable.ic_alt_account_voice),
                ToolbarKey.CLIPBOARD to listOf(R.drawable.ic_alt_clipboard_text, R.drawable.ic_alt_clipboard_list_outline, R.drawable.ic_alt_clipboard_text_multiple_outline),
                ToolbarKey.NUMPAD to listOf(R.drawable.ic_alt_dialpad, R.drawable.ic_alt_numeric, R.drawable.ic_alt_calculator_variant_outline),
                ToolbarKey.DPAD to listOf(R.drawable.ic_alt_gamepad, R.drawable.ic_alt_arrow_all, R.drawable.ic_alt_gamepad_circle_outline),
                ToolbarKey.UNDO to listOf(R.drawable.ic_alt_rotate_left, R.drawable.ic_alt_arrow_left_top_bold),
                ToolbarKey.REDO to listOf(R.drawable.ic_alt_rotate_right, R.drawable.ic_alt_arrow_right_top_bold),
                ToolbarKey.SETTINGS to listOf(R.drawable.ic_alt_tune_variant, R.drawable.ic_alt_wrench_outline, R.drawable.ic_alt_cogs),
                ToolbarKey.SELECT_ALL to listOf(R.drawable.ic_alt_checkbox_multiple_marked_outline, R.drawable.ic_alt_check_all, R.drawable.ic_alt_select_group),
                ToolbarKey.SELECT_WORD to listOf(R.drawable.ic_alt_cursor_text, R.drawable.ic_alt_form_textbox, R.drawable.ic_alt_select_drag),
                ToolbarKey.COPY to listOf(R.drawable.ic_alt_copy_pages, R.drawable.ic_alt_copy_c, R.drawable.ic_alt_copy_c_filled, R.drawable.ic_alt_copy_plus),
                ToolbarKey.CUT to listOf(R.drawable.ic_alt_scissors_cutting, R.drawable.ic_alt_selection_remove, R.drawable.ic_alt_text_box_remove_outline),
                ToolbarKey.PASTE to listOf(R.drawable.ic_alt_paste_into, R.drawable.ic_alt_paste_p, R.drawable.ic_alt_paste_p_filled, R.drawable.ic_alt_paste_page),
                ToolbarKey.ONE_HANDED to listOf(R.drawable.ic_alt_hand_pointing_up, R.drawable.ic_alt_cellphone, R.drawable.ic_alt_dock_right),
                ToolbarKey.FLOATING to listOf(R.drawable.ic_alt_picture_in_picture_bottom_right_outline, R.drawable.ic_alt_cursor_move, R.drawable.ic_alt_dock_window),
                ToolbarKey.SPLIT to listOf(R.drawable.ic_alt_arrow_split_vertical, R.drawable.ic_alt_view_split_vertical),
                ToolbarKey.INCOGNITO to listOf(R.drawable.ic_alt_eye_off_outline, R.drawable.ic_alt_domino_mask),
                ToolbarKey.AUTOCORRECT to listOf(R.drawable.ic_alt_spellcheck, R.drawable.ic_alt_auto_fix, R.drawable.ic_alt_check_decagram_outline),
                ToolbarKey.CLEAR_CLIPBOARD to listOf(R.drawable.ic_alt_broom, R.drawable.ic_alt_clipboard_remove_outline),
                ToolbarKey.CLOSE_HISTORY to listOf(R.drawable.ic_alt_close_circle_outline, R.drawable.ic_alt_close_box_outline, R.drawable.ic_alt_keyboard_outline),
                ToolbarKey.EMOJI to listOf(R.drawable.ic_alt_emoticon_wink_outline, R.drawable.ic_alt_emoticon_cool_outline, R.drawable.ic_alt_sticker_emoji),
                ToolbarKey.LEFT to listOf(R.drawable.ic_alt_arrow_left, R.drawable.ic_alt_menu_left, R.drawable.ic_alt_arrow_left_circle_outline),
                ToolbarKey.RIGHT to listOf(R.drawable.ic_alt_arrow_right, R.drawable.ic_alt_menu_right, R.drawable.ic_alt_arrow_right_circle_outline),
                ToolbarKey.UP to listOf(R.drawable.ic_alt_arrow_up, R.drawable.ic_alt_menu_up, R.drawable.ic_alt_arrow_up_circle_outline),
                ToolbarKey.DOWN to listOf(R.drawable.ic_alt_arrow_down, R.drawable.ic_alt_menu_down, R.drawable.ic_alt_arrow_down_circle_outline),
                ToolbarKey.WORD_LEFT to listOf(R.drawable.ic_alt_rewind, R.drawable.ic_alt_arrow_left_bold_outline, R.drawable.ic_alt_chevron_left_box_outline),
                ToolbarKey.WORD_RIGHT to listOf(R.drawable.ic_alt_fast_forward, R.drawable.ic_alt_arrow_right_bold_outline, R.drawable.ic_alt_chevron_right_box_outline),
                ToolbarKey.PAGE_UP to listOf(R.drawable.ic_alt_chevron_triple_up, R.drawable.ic_alt_arrow_up_bold_outline, R.drawable.ic_alt_arrow_up_bold_box_outline),
                ToolbarKey.PAGE_DOWN to listOf(R.drawable.ic_alt_chevron_triple_down, R.drawable.ic_alt_arrow_down_bold_outline, R.drawable.ic_alt_arrow_down_bold_box_outline),
                ToolbarKey.FULL_LEFT to listOf(R.drawable.ic_alt_skip_previous, R.drawable.ic_alt_arrow_collapse_left, R.drawable.ic_alt_format_horizontal_align_left),
                ToolbarKey.FULL_RIGHT to listOf(R.drawable.ic_alt_skip_next, R.drawable.ic_alt_arrow_collapse_right, R.drawable.ic_alt_format_horizontal_align_right),
                ToolbarKey.PAGE_START to listOf(R.drawable.ic_alt_arrow_collapse_up, R.drawable.ic_alt_format_vertical_align_top, R.drawable.ic_alt_arrow_up_box),
                ToolbarKey.PAGE_END to listOf(R.drawable.ic_alt_arrow_collapse_down, R.drawable.ic_alt_format_vertical_align_bottom, R.drawable.ic_alt_arrow_down_box),
                ToolbarKey.BACKGROUND_GATHERING to listOf(R.drawable.ic_alt_gesture_swipe, R.drawable.ic_alt_draw, R.drawable.ic_alt_database_plus_outline),
                ToolbarKey.PROFILE to listOf(R.drawable.ic_alt_account, R.drawable.ic_alt_account_circle_outline, R.drawable.ic_alt_account_switch_outline),
                ToolbarKey.CHARACTER_SEARCH to listOf(R.drawable.ic_alt_omega, R.drawable.ic_alt_text_search, R.drawable.ic_alt_format_letter_matches),
                ToolbarKey.LANGUAGE_SWITCH to listOf(R.drawable.ic_alt_translate, R.drawable.ic_alt_ideogram_cjk_variant, R.drawable.ic_alt_flag_outline),
            ).forEach { put(it.key.name.lowercase(Locale.US), it.value) }
        } }

        /** all designs made for an icon, by icon name */
        fun getAllIcons(context: Context): Map<String, List<Int>> {
            // currently active style first
            val prefs = context.prefs()
            val current = getIconsForStyle(prefs.getString(Settings.PREF_THEME_STYLE, Defaults.PREF_THEME_STYLE))
            val iconsMap = keyboardIconsMaterial.keys.associateWithTo(HashMap()) { name ->
                (listOfNotNull(current[name], keyboardIconsMaterial[name], keyboardIconsRounded[name], keyboardIconsHolo[name])
                    + otherIcons[name].orEmpty() + alternativeIcons[name].orEmpty()).distinct()
            }

            // add legacy shift icons
            iconsMap[NAME_SHIFT_KEY] = iconsMap[NAME_SHIFT_KEY]!! + R.drawable.sym_keyboard_shift_legacy + R.drawable.sym_keyboard_shift_legacy_rounded
            iconsMap[NAME_SHIFT_KEY_SHIFTED] = iconsMap[NAME_SHIFT_KEY_SHIFTED]!! + R.drawable.sym_keyboard_shift_legacy + R.drawable.sym_keyboard_shift_legacy_rounded
            iconsMap[NAME_SHIFT_KEY_LOCKED] = iconsMap[NAME_SHIFT_KEY_LOCKED]!! + R.drawable.sym_keyboard_shift_lock_legacy + R.drawable.sym_keyboard_shift_lock_legacy_rounded
            return iconsMap
        }

        val instance = KeyboardIconsSet()
        var needsReload = false
    }
}
