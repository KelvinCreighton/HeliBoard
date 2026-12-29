// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.common.LocaleUtils.localizedDisplayName
import helium314.keyboard.latin.profiles.PersonalWord
import helium314.keyboard.latin.profiles.PersonalWords
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.dialogs.TextInputDialog

/**
 * The words the user added (Android's personal dictionary, or the one of the profile), of all languages in one list.
 * New ones are for all languages. A word that was added for one language, or with a shortcut, keeps that.
 */
@Composable
fun MyWordsScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    // bumped after every change, so the list is read again
    var version by remember { mutableIntStateOf(0) }
    val words = remember(version) { PersonalWords.getAll(ctx).distinct().sortedBy { it.word.lowercase() } }
    var add by rememberSaveable { mutableStateOf(false) }
    var edit: PersonalWord? by remember { mutableStateOf(null) }
    var delete: PersonalWord? by remember { mutableStateOf(null) }
    var failed by remember { mutableStateOf(false) }
    fun isNew(text: String) = text.isNotBlank() && words.none { it.word == text.trim() }
    fun changed(ok: Boolean) { failed = !ok; version++ }

    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.my_words)) },
        filteredItems = { term ->
            // null is the explanation when there are none
            if (words.isEmpty()) listOf<PersonalWord?>(null)
            else words.filter { it.word.contains(term.trim(), true) || it.shortcut?.contains(term.trim(), true) == true }
        },
        itemContent = { item ->
            if (item == null)
                Text(stringResource(R.string.my_words_empty), style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            else Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { edit = item }
                    .heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.word, style = MaterialTheme.typography.bodyLarge)
                    val language = item.locale?.takeIf { it.isNotEmpty() }?.constructLocale()?.localizedDisplayName(LocalResources.current)
                    val details = listOfNotNull(
                        language?.let { stringResource(R.string.my_words_only_language, it) },
                        item.shortcut?.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.my_words_shortcut, it) },
                    )
                    if (details.isNotEmpty())
                        Text(details.joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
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
        text = { Text(stringResource(R.string.user_dict_add_word_button)) },
        icon = { Icon(painterResource(R.drawable.ic_plus), null) },
        modifier = Modifier.wrapContentSize(Alignment.BottomEnd).padding(all = 12.dp).then(Modifier.safeDrawingPadding())
    )

    if (add)
        TextInputDialog(
            onDismissRequest = { add = false },
            onConfirmed = { changed(PersonalWords.add(ctx, PersonalWord(it.trim()))) },
            title = { Text(stringResource(R.string.user_dict_add_word_button)) },
            description = { Text(stringResource(R.string.my_words_add_description)) },
            checkTextValid = ::isNew,
        )
    edit?.let { old ->
        TextInputDialog(
            onDismissRequest = { edit = null },
            // the old one goes only when the new one is there
            onConfirmed = { changed(PersonalWords.add(ctx, old.copy(word = it.trim())) && PersonalWords.delete(ctx, old)) },
            title = { Text(stringResource(R.string.user_dict_settings_edit_dialog_title)) },
            initialText = old.word,
            checkTextValid = ::isNew,
        )
    }
    delete?.let {
        ConfirmationDialog(
            onDismissRequest = { delete = null },
            onConfirmed = { changed(PersonalWords.delete(ctx, it)) },
            confirmButtonText = stringResource(R.string.delete),
            content = { Text(stringResource(R.string.my_words_delete, it.word)) },
        )
    }
    if (failed) InfoDialog(stringResource(R.string.my_words_failed)) { failed = false }
}
