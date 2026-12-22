// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.shortcuts.TextShortcut
import helium314.keyboard.latin.shortcuts.TextShortcuts
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog

/** List of the shortcuts the user added, to add, change and delete them. */
@Composable
fun TextShortcutsScreen(onClickBack: () -> Unit) {
    val prefs = LocalContext.current.prefs()
    var shortcuts by remember { mutableStateOf(TextShortcuts.read(prefs).all) }
    fun change(old: TextShortcut?, new: TextShortcut?) {
        TextShortcuts.change(prefs, old, new)
        shortcuts = TextShortcuts.read(prefs).all
    }
    var add by rememberSaveable { mutableStateOf(false) }
    var edit: TextShortcut? by remember { mutableStateOf(null) }
    var delete: TextShortcut? by remember { mutableStateOf(null) }

    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.text_shortcuts)) },
        filteredItems = { term ->
            // null is the explanation when there are none
            if (shortcuts.isEmpty()) listOf<TextShortcut?>(null)
            else shortcuts.filter { it.shortcut.contains(term.trim(), true) || it.text.contains(term.trim(), true) }
                .sortedBy { it.shortcut.lowercase() }
        },
        itemContent = { item ->
            if (item == null)
                Text(stringResource(R.string.text_shortcuts_empty), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            else Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { edit = item }
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.shortcut, style = MaterialTheme.typography.bodyLarge)
                    Text(item.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { delete = item }) {
                    Icon(painterResource(R.drawable.ic_bin), stringResource(R.string.delete))
                }
            }
        }
    )
    ExtendedFloatingActionButton(
        onClick = { add = true },
        text = { Text(stringResource(R.string.text_shortcuts_add)) },
        icon = { Icon(painterResource(R.drawable.ic_plus), null) },
        modifier = Modifier.wrapContentSize(Alignment.BottomEnd).padding(all = 12.dp).then(Modifier.safeDrawingPadding())
    )

    if (add)
        ShortcutDialog(null, shortcuts, { add = false }) { change(null, it) }
    edit?.let { old ->
        ShortcutDialog(old, shortcuts, { edit = null }) { change(old, it) }
    }
    delete?.let {
        ConfirmationDialog(
            onDismissRequest = { delete = null },
            onConfirmed = { change(it, null) },
            confirmButtonText = stringResource(R.string.delete),
            content = { Text(stringResource(R.string.text_shortcuts_delete, it.shortcut)) },
        )
    }
}

@Composable
private fun ShortcutDialog(old: TextShortcut?, all: List<TextShortcut>, onDismissRequest: () -> Unit, onConfirmed: (TextShortcut) -> Unit) {
    var shortcut by rememberSaveable { mutableStateOf(old?.shortcut ?: "") }
    var text by rememberSaveable { mutableStateOf(old?.text ?: "") }
    val new = TextShortcut(shortcut.trim(), text.trim())
    val error = when {
        new.shortcut.any { it.isWhitespace() } -> R.string.text_shortcuts_no_spaces
        all.any { it != old && TextShortcuts.isSame(it.shortcut, new.shortcut) } -> R.string.text_shortcuts_exists
        else -> null
    }
    val focusRequester = remember { FocusRequester() }
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { onConfirmed(new) },
        checkOk = { error == null && new.shortcut.isNotEmpty() && new.text.isNotEmpty() && new.shortcut != new.text },
        title = { Text(stringResource(if (old == null) R.string.text_shortcuts_add else R.string.text_shortcuts_edit)) },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = shortcut,
                    onValueChange = { shortcut = it.take(TextShortcuts.MAX_SHORTCUT_LENGTH) },
                    label = { Text(stringResource(R.string.text_shortcuts_shortcut)) },
                    isError = error != null,
                    supportingText = error?.let { { Text(stringResource(it)) } },
                    singleLine = true,
                    // no autocorrect or shortcuts while entering one
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.text_shortcuts_text)) },
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Text),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
        },
    )
}
