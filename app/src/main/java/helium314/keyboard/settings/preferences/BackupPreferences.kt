// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.keyboard.emoji.SupportedEmojis
import helium314.keyboard.latin.R
import helium314.keyboard.latin.profiles.Backup
import helium314.keyboard.latin.profiles.Profile
import helium314.keyboard.latin.profiles.Profiles
import helium314.keyboard.latin.utils.IntentUtils
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.filePicker
import helium314.keyboard.settings.screens.prefChangeCount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** not the one of the screen: this has to be completed when the screen is left, which also happens when the profile changes */
private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

@Composable
fun SaveBackupPreference(setting: Setting) {
    val ctx = LocalContext.current
    val change = prefChangeCount()
    var ask by rememberSaveable { mutableStateOf(false) }
    var error: String? by rememberSaveable { mutableStateOf(null) }
    val launcher = filePicker { uri ->
        val appContext = ctx.applicationContext
        scope.launch {
            try {
                Backup.save(appContext) { appContext.contentResolver.openOutputStream(uri) }
                Toast.makeText(appContext, R.string.backup_saved, Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Log.w("Backup", "error when saving", e)
                error = appContext.getString(R.string.backup_save_error, e.message ?: e.toString())
            }
        }
    }
    val last = remember(change) { ctx.prefs().getLong(Backup.PREF_LAST_SAVED, 0L) }
    Preference(
        name = setting.title,
        description = if (last == 0L) stringResource(R.string.backup_never_saved)
            else stringResource(R.string.backup_last_saved, date(last)),
        onClick = { ask = true }
    )
    if (ask)
        ConfirmationDialog(
            onDismissRequest = { ask = false },
            title = { Text(setting.title) },
            content = {
                Paragraphs(
                    stringResource(R.string.backup_save_message),
                    if (Profiles.all.size > 1) stringResource(R.string.backup_save_profiles, profileNames(ctx, Profiles.all)) else null,
                    stringResource(R.string.backup_save_private),
                )
            },
            confirmButtonText = stringResource(R.string.save),
            onConfirmed = {
                val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                launcher.launch(IntentUtils.getResolvableTypeIntent(ctx, "application/zip")
                    .setAction(Intent.ACTION_CREATE_DOCUMENT)
                    .putExtra(Intent.EXTRA_TITLE, ctx.getString(R.string.english_ime_name).replace(" ", "_") + "_backup_$day.zip"))
            }
        )
    error?.let { InfoDialog(it) { error = null } }
}

@Composable
fun LoadBackupPreference(setting: Setting) {
    val ctx = LocalContext.current
    var backup: Backup.Opened? by remember { mutableStateOf(null) }
    var error: String? by rememberSaveable { mutableStateOf(null) }
    val launcher = filePicker { uri ->
        scope.launch {
            try {
                backup = withContext(Dispatchers.IO) {
                    Backup.open(ctx, ctx.contentResolver.openInputStream(uri) ?: throw Exception("can't read the file"))
                }
            } catch (e: Exception) {
                error = errorText(ctx, e)
            }
        }
    }
    Preference(name = setting.title, description = setting.description, onClick = {
        launcher.launch(IntentUtils.getResolvableTypeIntent(ctx, "application/zip").setAction(Intent.ACTION_OPEN_DOCUMENT))
    })
    backup?.let { opened ->
        var confirmed by remember { mutableStateOf(false) }
        ConfirmationDialog(
            // also called after confirming
            onDismissRequest = { backup = null; if (!confirmed) opened.close() },
            title = { Text(stringResource(R.string.backup_load_title)) },
            content = {
                val profiles = opened.profiles
                Paragraphs(
                    stringResource(R.string.backup_from, date(opened.time)),
                    if (profiles != null && profiles.size > 1) stringResource(R.string.backup_profiles, profileNames(ctx, profiles)) else null,
                    when {
                        Profiles.all.size == 1 -> stringResource(R.string.backup_load_message)
                        profiles != null -> stringResource(R.string.backup_load_message_profiles, profileNames(ctx, Profiles.all))
                        else -> stringResource(R.string.backup_load_message_one_profile, Profiles.current.displayName(ctx))
                    },
                    stringResource(R.string.backup_load_undo),
                )
            },
            confirmButtonText = stringResource(R.string.load),
            onConfirmed = {
                confirmed = true
                val activity = ctx.getActivity() as? SettingsActivity
                val appContext = ctx.applicationContext
                scope.launch {
                    try {
                        Backup.load(appContext, opened)
                        SupportedEmojis.load(appContext)
                        activity?.prefChanged()
                        Toast.makeText(appContext, R.string.backup_loaded, Toast.LENGTH_LONG).show()
                    } catch (e: Exception) {
                        Log.w("Backup", "error when loading", e)
                        error = errorText(appContext, e)
                    } finally {
                        opened.close()
                    }
                }
            }
        )
    }
    error?.let { InfoDialog(it) { error = null } }
}

private fun errorText(ctx: Context, e: Exception) = when (e) {
    is Backup.NotABackupException -> ctx.getString(R.string.backup_not_valid)
    is Backup.NewerBackupException -> ctx.getString(R.string.backup_newer)
    else -> ctx.getString(R.string.backup_load_error, e.message ?: e.toString())
}

private fun date(time: Long) = DateFormat.getDateInstance(DateFormat.LONG).format(Date(time))

private fun profileNames(ctx: Context, profiles: List<Profile>) =
    profiles.joinToString(", ") { it.displayName(ctx) }

@Composable
private fun Paragraphs(vararg texts: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { texts.filterNotNull().forEach { Text(it) } }
}
