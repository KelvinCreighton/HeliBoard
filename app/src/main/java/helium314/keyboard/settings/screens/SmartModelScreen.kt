// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.smartcorrect.CorrectionMemory
import helium314.keyboard.latin.profiles.Profiles
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.utils.IntentUtils
import helium314.keyboard.settings.SearchScreen
import helium314.keyboard.settings.dialogs.InfoDialog
import helium314.keyboard.settings.filePicker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.TextInputDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import helium314.keyboard.latin.utils.prefs
import kotlin.math.roundToInt

/** how the learned words and corrections are listed; remembered between visits */
private enum class SortOrder(val label: Int) {
    MOST_WRITTEN(R.string.smart_model_sort_most), LEAST_WRITTEN(R.string.smart_model_sort_least), A_TO_Z(R.string.smart_model_sort_az), Z_TO_A(R.string.smart_model_sort_za)
}
private const val PREF_SORT = "smart_model_sort"

private sealed interface ModelItem {
    data object Overview : ModelItem
    data class Header(val text: String, val sortable: Boolean = false) : ModelItem
    data class Word(val word: String, val count: Float) : ModelItem
    data class Correction(val entry: CorrectionMemory.Entry) : ModelItem
    data class Note(val text: String) : ModelItem
}

/** Everything about the smart autocorrect's language model: its state, the words it learned and the corrections it remembers. */
@Composable
fun SmartModelScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    // bumped after every change, so the lists are read again
    var version by remember { mutableIntStateOf(0) }
    var sort by remember {
        mutableStateOf(SortOrder.entries.firstOrNull { it.name == ctx.prefs().getString(PREF_SORT, null) } ?: SortOrder.MOST_WRITTEN)
    }
    fun setSort(s: SortOrder) { sort = s; ctx.prefs().edit().putString(PREF_SORT, s.name).apply() }
    val words = remember(version, sort) {
        val all = SmartCorrect.learnedWords(ctx)
        when (sort) {
            SortOrder.MOST_WRITTEN -> all.sortedWith(compareByDescending<Pair<String, Float>> { it.second }.thenBy { it.first })
            SortOrder.LEAST_WRITTEN -> all.sortedWith(compareBy<Pair<String, Float>> { it.second }.thenBy { it.first })
            SortOrder.A_TO_Z -> all.sortedBy { it.first.lowercase() }
            SortOrder.Z_TO_A -> all.sortedByDescending { it.first.lowercase() }
        }
    }
    val corrections = remember(version, sort) {
        val all = SmartCorrect.corrections(ctx)
        val alphabetical = compareBy<CorrectionMemory.Entry>({ it.typed.lowercase() }, { it.corrected.lowercase() })
        when (sort) {
            SortOrder.MOST_WRITTEN -> all.sortedWith(compareByDescending<CorrectionMemory.Entry> { it.accepted + it.rejected + it.picked }.then(alphabetical))
            SortOrder.LEAST_WRITTEN -> all.sortedWith(compareBy<CorrectionMemory.Entry> { it.accepted + it.rejected + it.picked }.then(alphabetical))
            SortOrder.A_TO_Z -> all.sortedWith(alphabetical)
            SortOrder.Z_TO_A -> all.sortedWith(alphabetical.reversed())
        }
    }
    var deleteWord: String? by remember { mutableStateOf(null) }
    var deleteCorrection: CorrectionMemory.Entry? by remember { mutableStateOf(null) }
    var addWord by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var importUri: Uri? by remember { mutableStateOf(null) }
    var message: String? by remember { mutableStateOf(null) }
    val saveLauncher = filePicker { uri ->
        message = runCatching {
            ctx.contentResolver.openOutputStream(uri)!!.use { SmartCorrect.exportLearned(ctx, it) }
            ctx.getString(R.string.smart_model_saved)
        }.getOrElse { ctx.getString(R.string.smart_model_save_failed, it.message) }
    }
    val loadLauncher = filePicker { uri -> importUri = uri }

    SearchScreen(
        onClickBack = onClickBack,
        title = { Text(stringResource(R.string.smart_model_title)) },
        menu = listOf(
            stringResource(R.string.smart_model_save) to {
                val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                saveLauncher.launch(IntentUtils.getResolvableTypeIntent(ctx, "application/zip")
                    .setAction(Intent.ACTION_CREATE_DOCUMENT)
                    .putExtra(Intent.EXTRA_TITLE, "HeliBoard_Smart_learned_words${Profiles.fileNamePart(ctx)}_$date.zip"))
            },
            stringResource(R.string.smart_model_load) to {
                loadLauncher.launch(IntentUtils.getResolvableTypeIntent(ctx, "application/zip")
                    .setAction(Intent.ACTION_OPEN_DOCUMENT))
            },
            stringResource(R.string.smart_correct_reset) to { reset = true },
        ),
        filteredItems = { term ->
            val t = term.trim()
            buildList {
                if (t.isEmpty()) add(ModelItem.Overview)
                val w = if (t.isEmpty()) words else words.filter { it.first.contains(t, ignoreCase = true) }
                add(ModelItem.Header(ctx.getString(R.string.smart_model_words, w.size), sortable = true))
                if (w.isEmpty()) add(ModelItem.Note(ctx.getString(
                    if (t.isEmpty()) R.string.smart_model_no_words else R.string.smart_model_nothing_found)))
                w.forEach { add(ModelItem.Word(it.first, it.second)) }
                val c = if (t.isEmpty()) corrections
                    else corrections.filter { it.typed.contains(t, true) || it.corrected.contains(t, true) }
                add(ModelItem.Header(ctx.getString(R.string.smart_model_corrections, c.size)))
                if (c.isEmpty()) add(ModelItem.Note(ctx.getString(
                    if (t.isEmpty()) R.string.smart_model_no_corrections else R.string.smart_model_nothing_found)))
                c.forEach { add(ModelItem.Correction(it)) }
            }
        },
        itemContent = { item ->
            when (item) {
                ModelItem.Overview -> Overview(version)
                is ModelItem.Header -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp)
                ) {
                    Text(item.text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 8.dp))
                    if (item.sortable) Box {
                        var open by remember { mutableStateOf(false) }
                        TextButton(onClick = { open = true }) {
                            Text(stringResource(R.string.smart_model_sort, stringResource(sort.label)) + " ▾")
                        }
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            SortOrder.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(s.label)) },
                                    onClick = { open = false; setSort(s) },
                                )
                            }
                        }
                    }
                }
                is ModelItem.Note -> Text(item.text, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                is ModelItem.Word -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.word, style = MaterialTheme.typography.bodyLarge)
                        val times = item.count.roundToInt().coerceAtLeast(1)
                        val detail = ctx.resources.getQuantityString(R.plurals.smart_model_written, times, times)
                        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { deleteWord = item.word }) {
                        Icon(painterResource(R.drawable.ic_bin), stringResource(R.string.delete))
                    }
                }
                is ModelItem.Correction -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                ) {
                    val e = item.entry
                    Column(Modifier.weight(1f)) {
                        Text("${e.typed} → ${e.corrected}", style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.smart_model_correction_detail, e.accepted, e.rejected, e.picked),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { deleteCorrection = e }) {
                        Icon(painterResource(R.drawable.ic_bin), stringResource(R.string.delete))
                    }
                }
            }
        }
    )
    ExtendedFloatingActionButton(
        onClick = { addWord = true },
        text = { Text(stringResource(R.string.smart_model_add_word)) },
        icon = { Icon(painterResource(R.drawable.ic_plus), null) },
        modifier = Modifier.wrapContentSize(Alignment.BottomEnd).padding(all = 12.dp).then(Modifier.safeDrawingPadding())
    )

    deleteWord?.let { w ->
        ConfirmationDialog(
            onDismissRequest = { deleteWord = null },
            onConfirmed = { SmartCorrect.forgetWord(w); version++ },
            confirmButtonText = stringResource(R.string.delete),
            content = { Text(stringResource(R.string.smart_model_delete_word, w)) },
        )
    }
    deleteCorrection?.let { e ->
        ConfirmationDialog(
            onDismissRequest = { deleteCorrection = null },
            onConfirmed = { SmartCorrect.forgetCorrection(e.typed, e.corrected); version++ },
            confirmButtonText = stringResource(R.string.delete),
            content = { Text(stringResource(R.string.smart_model_delete_correction, e.typed, e.corrected)) },
        )
    }
    if (addWord)
        TextInputDialog(
            onDismissRequest = { addWord = false },
            onConfirmed = { SmartCorrect.addWord(ctx, it); version++ },
            title = { Text(stringResource(R.string.smart_model_add_word)) },
            description = { Text(stringResource(R.string.smart_model_add_word_description)) },
            checkTextValid = { it.isNotBlank() && !it.trim().contains(' ') },
        )
    importUri?.let { uri ->
        ConfirmationDialog(
            onDismissRequest = { importUri = null },
            onConfirmed = {
                val ok = runCatching {
                    ctx.contentResolver.openInputStream(uri)!!.use { SmartCorrect.importLearned(ctx, it) }
                }.getOrDefault(false)
                message = ctx.getString(if (ok) R.string.smart_model_loaded else R.string.smart_model_load_failed)
                version++
            },
            confirmButtonText = stringResource(R.string.smart_model_load_confirm_button),
            content = { Text(stringResource(R.string.smart_model_load_confirm)) },
        )
    }
    message?.let { InfoDialog(it) { message = null } }
    if (reset)
        ConfirmationDialog(
            onDismissRequest = { reset = false },
            onConfirmed = { SmartCorrect.resetAll(); version++ },
            content = { Text(stringResource(R.string.smart_correct_reset_confirm)) },
        )
}

@Composable
private fun Overview(version: Int) {
    val ctx = LocalContext.current
    val s = remember(version) { SmartCorrect.stats(ctx) }
    val model = when {
        !s.neuralOn -> stringResource(R.string.smart_model_state_off)
        s.modelFailed -> stringResource(R.string.smart_model_state_failed)
        s.modelLoaded -> s.modelName ?: stringResource(R.string.smart_model_state_ready)
        s.modelLoading -> stringResource(R.string.smart_model_state_loading)
        else -> stringResource(R.string.smart_model_state_waiting)
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Line(stringResource(R.string.smart_model_label_model), model)
        if (s.checks > 0)
            Line(stringResource(R.string.smart_model_label_speed),
                stringResource(R.string.smart_model_speed, s.avgMs.roundToInt(), s.maxMs, s.checks))
        Line(stringResource(R.string.smart_model_label_learning),
            if (s.personalActive) stringResource(R.string.smart_model_learning_active)
            else stringResource(R.string.smart_model_learning_soon))
        Line(stringResource(R.string.smart_model_label_words), s.wordsLearned.toString())
        Line(stringResource(R.string.smart_model_label_sequences), s.sequences.toString())
        Line(stringResource(R.string.smart_model_label_corrections), s.corrections.toString())
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}
