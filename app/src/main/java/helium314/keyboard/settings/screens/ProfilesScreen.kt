// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.profiles.Profile
import helium314.keyboard.latin.profiles.ProfileSwitcher
import helium314.keyboard.latin.profiles.Profiles
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.SettingsWithoutKey
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.settings.preferences.Preference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All profiles, to switch, add, copy, rename and delete them. */
@Composable
fun ProfilesScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Profiles.flow.collectAsState()
    var add by rememberSaveable { mutableStateOf(false) }
    var rename: Profile? by remember { mutableStateOf(null) }
    var duplicate: Profile? by remember { mutableStateOf(null) }
    var delete: Profile? by remember { mutableStateOf(null) }
    var error: String? by rememberSaveable { mutableStateOf(null) }
    var busy by remember { mutableStateOf(false) }

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: Exception) {
                Log.e("ProfilesScreen", "error when changing profiles", e)
                error = e.message ?: e.toString()
            } finally {
                busy = false
            }
        }
    }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.profiles)) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding).padding(horizontal = 12.dp)) {
                Text(
                    stringResource(R.string.profiles_explanation),
                    Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Card {
                    Column(Modifier.selectableGroup()) {
                        state.all.forEach { profile ->
                            ProfileRow(
                                profile = profile,
                                isCurrent = profile.id == state.currentId,
                                canDelete = state.all.size > 1,
                                onClick = { run { ProfileSwitcher.switchTo(ctx, profile.id) } },
                                onRename = { rename = profile },
                                onDuplicate = { duplicate = profile },
                                onDelete = { delete = profile },
                            )
                        }
                    }
                    Preference(
                        name = stringResource(R.string.profile_add),
                        onClick = { add = true },
                        icon = R.drawable.ic_plus,
                        description = stringResource(R.string.profile_add_summary)
                    )
                }
                Spacer(Modifier.height(20.dp))
                Card { ProfileButtonPreference(stringResource(R.string.profile_button), stringResource(R.string.profile_button_summary)) }
                Text(
                    stringResource(R.string.profiles_shared_title),
                    Modifier.padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    stringResource(R.string.profiles_shared),
                    Modifier.padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (add)
        ProfileNameDialog(R.string.profile_add, stringResource(R.string.profile_add_summary), "", null, { add = false }) {
            run { Profiles.add(ctx, it) }
        }
    rename?.let { profile ->
        ProfileNameDialog(R.string.profile_rename, null, profile.displayName(ctx), profile, { rename = null }) {
            Profiles.rename(profile, it)
        }
    }
    duplicate?.let { profile ->
        val name = profile.displayName(ctx)
        ProfileNameDialog(R.string.profile_duplicate, stringResource(R.string.profile_duplicate_summary, name),
            freeCopyName(ctx, name), null, { duplicate = null }
        ) { newName ->
            run {
                if (profile.id == Profiles.currentId) Profiles.saveCurrent()
                withContext(Dispatchers.IO) { Profiles.duplicate(ctx, profile, newName) }
            }
        }
    }
    delete?.let { profile ->
        val next = state.all.firstOrNull { it.id != profile.id }
        val isCurrent = profile.id == state.currentId
        ConfirmationDialog(
            onDismissRequest = { delete = null },
            onConfirmed = {
                run {
                    if (profile.id == Profiles.currentId && next != null) ProfileSwitcher.switchTo(ctx, next.id)
                    withContext(Dispatchers.IO) { Profiles.delete(ctx, profile) }
                }
            },
            confirmButtonText = stringResource(R.string.delete),
            title = { Text(stringResource(R.string.profile_delete, profile.displayName(ctx))) },
            content = {
                var text = stringResource(R.string.profile_delete_message)
                if (isCurrent && next != null)
                    text += " " + stringResource(R.string.profile_delete_message_current, next.displayName(ctx))
                Text(text)
            },
        )
    }
    if (error != null)
        InfoDialog(stringResource(R.string.profile_error, error!!)) { error = null }
    var showBusy by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) delay(300) // only shown if it takes a moment, i.e. when copying a lot
        showBusy = busy
    }
    if (showBusy) {
        AlertDialog(onDismissRequest = { }, confirmButton = { }, text = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        })
    }
}

private fun freeCopyName(context: Context, name: String): String {
    val copy = context.getString(R.string.profile_copy_name, name)
    return (sequenceOf(copy) + generateSequence(2) { it + 1 }.map { "$copy $it" })
        .first { Profiles.nameError(context, it) == null }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
    ) { Column(Modifier.padding(vertical = 4.dp)) { content() } }
}

@Composable
private fun ProfileRow(
    profile: Profile,
    isCurrent: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val name = profile.displayName(LocalContext.current)
    var showMenu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
            .selectable(isCurrent, role = Role.RadioButton, onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
    ) {
        RadioButton(isCurrent, null)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (isCurrent)
                Text(stringResource(R.string.profile_in_use), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary)
        }
        Box {
            IconButton(onClick = { showMenu = true }) {
                Icon(painterResource(R.drawable.ic_more), stringResource(R.string.profile_options, name))
            }
            DropdownMenu(showMenu, { showMenu = false }) {
                @Composable fun item(text: Int, action: () -> Unit) = DropdownMenuItem(
                    text = { Text(stringResource(text)) },
                    onClick = { showMenu = false; action() }
                )
                item(R.string.profile_rename, onRename)
                item(R.string.profile_duplicate, onDuplicate)
                if (canDelete) item(R.string.delete, onDelete)
            }
        }
    }
}

@Composable
private fun ProfileNameDialog(title: Int, description: String?, name: String, renamed: Profile?, onDismissRequest: () -> Unit, onConfirmed: (String) -> Unit) {
    val ctx = LocalContext.current
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(name, TextRange(0, name.length))) }
    val error = Profiles.nameError(ctx, text.text, renamed)
    val focusRequester = remember { FocusRequester() }
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { onConfirmed(text.text) },
        checkOk = { text.text.isNotBlank() && error == null },
        title = { Text(stringResource(title)) },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (description != null) Text(description)
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.text.length <= 40) text = it },
                    label = { Text(stringResource(R.string.profile_name)) },
                    isError = error != null,
                    supportingText = error?.let { { Text(stringResource(it)) } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                )
            }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
        },
    )
}

/** on top of the settings: which profile they belong to, and the way to the others */
@Composable
fun ProfileCard() {
    val state by Profiles.flow.collectAsState()
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.clickable { SettingsDestination.navigateTo(SettingsDestination.Profiles) }.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(painterResource(R.drawable.ic_profile), null, Modifier.padding(4.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.profile_current), style = MaterialTheme.typography.bodyMedium)
                Text(state.current.displayName(LocalContext.current), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(stringResource(R.string.profile_switch), style = MaterialTheme.typography.labelLarge)
            NextScreenIcon()
        }
    }
}

@Composable
private fun ProfileButtonPreference(name: String, description: String?) {
    val ctx = LocalContext.current
    val change = prefChangeCount()
    val profile = Profiles.flow.collectAsState().value.currentId
    var shown by remember(change, profile) { mutableStateOf(Profiles.isToolbarButtonShown()) }
    fun set(show: Boolean) {
        Profiles.showToolbarButton(ctx, show)
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        shown = show
    }
    Preference(name = name, onClick = { set(!shown) }, description = description) {
        Switch(checked = shown, onCheckedChange = ::set)
    }
}

fun createProfileSettings(context: Context) = listOf(
    Setting(context, SettingsWithoutKey.PROFILES, R.string.profiles, R.string.profiles_summary) {
        Preference(name = it.title, description = it.description,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Profiles) }) { NextScreenIcon() }
    },
    Setting(context, SettingsWithoutKey.PROFILE_BUTTON, R.string.profile_button, R.string.profile_button_summary) {
        ProfileButtonPreference(it.title, it.description)
    },
)
