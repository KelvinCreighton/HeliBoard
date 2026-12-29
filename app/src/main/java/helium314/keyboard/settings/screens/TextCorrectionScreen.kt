// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.permissions.PermissionsUtil
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.SettingsWithoutKey
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.SwitchPreference
import helium314.keyboard.settings.preferences.SwitchPreferenceWithEmojiDictWarning
import androidx.core.content.edit
import helium314.keyboard.settings.preferences.SliderPreference

fun createCorrectionSettings(context: Context) = listOf(
    Setting(context, SettingsWithoutKey.TEXT_SHORTCUTS, R.string.text_shortcuts, R.string.text_shortcuts_summary) {
        Preference(name = it.title, description = it.description,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.TextShortcuts) }) { NextScreenIcon() }
    },
    Setting(context, SettingsWithoutKey.MY_WORDS, R.string.my_words, R.string.my_words_summary) {
        Preference(name = it.title, description = it.description,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.MyWords) }) { NextScreenIcon() }
    },
    Setting(context, Settings.PREF_BLOCK_POTENTIALLY_OFFENSIVE,
        R.string.prefs_block_potentially_offensive_title, R.string.prefs_block_potentially_offensive_summary
    ) {
        SwitchPreference(it, Defaults.PREF_BLOCK_POTENTIALLY_OFFENSIVE)
    },
    Setting(context, Settings.PREF_AUTO_CORRECTION,
        R.string.autocorrect, R.string.auto_correction_summary
    ) {
        SwitchPreference(it, Defaults.PREF_AUTO_CORRECTION)
    },
    Setting(context, SmartCorrect.PREF_AGGRESSIVENESS, R.string.smart_correct_aggressiveness) { setting ->
        SliderPreference(
            name = setting.title,
            key = setting.key,
            default = SmartCorrect.DEFAULT_AGGRESSIVENESS,
            range = 0f..1f,
            description = {
                stringResource(when (it) {
                    in 0f..0.30f -> R.string.smart_correct_cautious
                    in 0f..0.70f -> R.string.smart_correct_balanced
                    else -> R.string.smart_correct_eager
                })
            }
        )
    },
    Setting(context, SmartCorrect.PREF_NEURAL, R.string.smart_correct_neural, R.string.smart_correct_neural_summary) {
        SwitchPreference(it, true)
    },
    Setting(context, SmartCorrect.PREF_REVISE, R.string.smart_correct_previous_word, R.string.smart_correct_previous_word_summary) {
        SwitchPreference(it, true)
    },
    Setting(context, SettingsWithoutKey.SMART_CORRECT_STATUS, R.string.smart_correct_status) { setting ->
        Preference(name = setting.title, description = learnedSummary(),
            onClick = { SettingsDestination.navigateTo(SettingsDestination.SmartModel) }) { NextScreenIcon() }
    },
    Setting(context, SettingsWithoutKey.SMART_CORRECT_RESET, R.string.smart_correct_reset, R.string.smart_correct_reset_summary) { setting ->
        var confirm by remember { mutableStateOf(false) }
        Preference(name = setting.title, description = setting.description, onClick = { confirm = true })
        if (confirm)
            ConfirmationDialog(
                onDismissRequest = { confirm = false },
                onConfirmed = { SmartCorrect.forgetEverything(context); learnedVersion++ },
                content = { Text(stringResource(R.string.smart_correct_reset_confirm)) },
            )
    },
    Setting(context, Settings.PREF_MORE_AUTO_CORRECTION,
        R.string.more_autocorrect, R.string.more_autocorrect_summary
    ) {
        SwitchPreference(it, Defaults.PREF_MORE_AUTO_CORRECTION)
    },
    Setting(context, Settings.PREF_BACKSPACE_REVERTS_AUTOCORRECT, R.string.backspace_reverts_autocorrect, R.string.backspace_reverts_autocorrect_summary) {
        SwitchPreference(it, Defaults.PREF_BACKSPACE_REVERTS_AUTOCORRECT)
    },
    Setting(context, Settings.PREF_AUTO_CAP,
        R.string.auto_cap, R.string.auto_cap_summary
    ) {
        SwitchPreference(it, Defaults.PREF_AUTO_CAP)
    },
    Setting(context, Settings.PREF_KEY_USE_DOUBLE_SPACE_PERIOD,
        R.string.use_double_space_period, R.string.use_double_space_period_summary
    ) {
        SwitchPreference(it, Defaults.PREF_KEY_USE_DOUBLE_SPACE_PERIOD)
    },
    Setting(context, Settings.PREF_AUTOSPACE_AFTER_PUNCTUATION,
        R.string.autospace_after_punctuation, R.string.autospace_after_punctuation_summary
    ) {
        SwitchPreference(it, Defaults.PREF_AUTOSPACE_AFTER_PUNCTUATION)
    },
    Setting(context, Settings.PREF_PUNCTUATION_BEFORE_SPACE,
        R.string.punctuation_before_space, R.string.punctuation_before_space_summary
    ) {
        SwitchPreference(it, Defaults.PREF_PUNCTUATION_BEFORE_SPACE)
    },
    Setting(context, Settings.PREF_AUTOSPACE_AFTER_SUGGESTION, R.string.autospace_after_suggestion) {
        SwitchPreference(it, Defaults.PREF_AUTOSPACE_AFTER_SUGGESTION)
    },
    Setting(context, Settings.PREF_SHOW_SUGGESTIONS,
        R.string.prefs_show_suggestions, R.string.prefs_show_suggestions_summary
    ) {
        SwitchPreference(it, Defaults.PREF_SHOW_SUGGESTIONS)
    },
    Setting(context, Settings.PREF_ALWAYS_SHOW_SUGGESTIONS,
        R.string.prefs_always_show_suggestions, R.string.prefs_always_show_suggestions_summary
    ) {
        SwitchPreference(it, Defaults.PREF_ALWAYS_SHOW_SUGGESTIONS)
    },
    Setting(context, Settings.PREF_KEY_USE_PERSONALIZED_DICTS,
        R.string.use_personalized_dicts, R.string.use_personalized_dicts_summary
    ) { setting ->
        var showConfirmDialog by rememberSaveable { mutableStateOf(false) }
        SwitchPreference(setting, Defaults.PREF_KEY_USE_PERSONALIZED_DICTS,
            allowCheckedChange = {
                showConfirmDialog = !it
                it
            }
        )
        if (showConfirmDialog) {
            val prefs = LocalContext.current.prefs()
            ConfirmationDialog(
                onDismissRequest = { showConfirmDialog = false },
                onConfirmed = {
                    prefs.edit { putBoolean(setting.key, false) }
                    SmartCorrect.forgetEverything(context)
                    learnedVersion++
                },
                content = { Text(stringResource(R.string.disable_personalized_dicts_message)) }
            )
        }

    },
    Setting(context, Settings.PREF_BIGRAM_PREDICTIONS,
        R.string.bigram_prediction, R.string.bigram_prediction_summary
    ) {
        SwitchPreference(it, Defaults.PREF_BIGRAM_PREDICTIONS) { KeyboardSwitcher.getInstance().setThemeNeedsReload() }
    },
    Setting(context, Settings.PREF_SUGGEST_CLIPBOARD_CONTENT,
        R.string.suggest_clipboard_content, R.string.suggest_clipboard_content_summary
    ) {
        SwitchPreference(it, Defaults.PREF_SUGGEST_CLIPBOARD_CONTENT)
    },
    Setting(context, Settings.PREF_USE_CONTACTS,
        R.string.use_contacts_dict, R.string.use_contacts_dict_summary
    ) { setting ->
        val activity = LocalContext.current.getActivity() ?: return@Setting
        var granted by remember { mutableStateOf(PermissionsUtil.checkAllPermissionsGranted(activity, Manifest.permission.READ_CONTACTS)) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            granted = it
            if (granted)
                activity.prefs().edit { putBoolean(setting.key, true) }
        }
        SwitchPreference(setting, Defaults.PREF_USE_CONTACTS,
            allowCheckedChange = {
                if (it && !granted) {
                    launcher.launch(Manifest.permission.READ_CONTACTS)
                    false
                } else true
            }
        )
    },
    Setting(context, Settings.PREF_USE_APPS,
        R.string.use_apps_dict, R.string.use_apps_dict_summary
    ) { setting ->
        SwitchPreference(setting, Defaults.PREF_USE_APPS)
    },
    Setting(
        context, Settings.PREF_SUGGEST_EMOJIS, R.string.suggest_emojis, R.string.suggest_emojis_summary
    ) {
        SwitchPreferenceWithEmojiDictWarning(it, Defaults.PREF_SUGGEST_EMOJIS)
    },
    Setting(
        context, Settings.PREF_INLINE_EMOJI_SEARCH, R.string.inline_emoji_search, R.string.inline_emoji_search_summary) {
        SwitchPreferenceWithEmojiDictWarning(it, Defaults.PREF_INLINE_EMOJI_SEARCH)
    },
    Setting(context, Settings.PREF_SPELLCHECK_SUGGEST,
        R.string.spell_check_suggestions, R.string.spell_check_suggestions_summary
    ) {
        SwitchPreference(it, Defaults.PREF_SPELLCHECK_SUGGEST)
    },
)

/** bumped when something was forgotten here, so the counts are read again */
private var learnedVersion by mutableIntStateOf(0)

/** "214 words, 12 corrections" */
@Composable
private fun learnedSummary(): String {
    val context = LocalContext.current
    val stats = remember(learnedVersion) { SmartCorrect.stats(context) }
    if (stats.wordsLearned == 0 && stats.corrections == 0) return stringResource(R.string.smart_correct_status_empty)
    return pluralStringResource(R.plurals.smart_correct_words, stats.wordsLearned, stats.wordsLearned) + ", " +
        pluralStringResource(R.plurals.smart_correct_corrections, stats.corrections, stats.corrections)
}
