// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import helium314.keyboard.latin.utils.prefs
import kotlin.math.roundToInt

/** how the learned words and corrections are listed; remembered between visits */
private enum class SortOrder(private val wordLabel: Int, private val correctionLabel: Int = wordLabel) {
    MOST_WRITTEN(R.string.smart_model_sort_most, R.string.smart_model_sort_most_used),
    LEAST_WRITTEN(R.string.smart_model_sort_least, R.string.smart_model_sort_least_used),
    A_TO_Z(R.string.smart_model_sort_az),
    Z_TO_A(R.string.smart_model_sort_za);

    fun label(tab: ModelTab) = if (tab == ModelTab.WORDS) wordLabel else correctionLabel
}
private const val PREF_SORT = "smart_model_sort"

/** Corrections come first: there are far fewer of them than words. */
private enum class ModelTab { CORRECTIONS, WORDS }

private sealed interface ModelItem {
    data object Sort : ModelItem
    data class Word(val word: String, val count: Float) : ModelItem
    data class Correction(val entry: CorrectionMemory.Entry) : ModelItem
    data class Note(val text: String) : ModelItem
}

/** What the keyboard learned from typing: words and corrections. Technical details of the language model are in the menu. */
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
    fun findWords(term: String) = if (term.isBlank()) words else words.filter { it.first.contains(term.trim(), true) }
    fun findCorrections(term: String) = if (term.isBlank()) corrections
        else corrections.filter { it.typed.contains(term.trim(), true) || it.corrected.contains(term.trim(), true) }
    var selectedTab by rememberSaveable { mutableStateOf(ModelTab.CORRECTIONS) }
    var deleteWord: String? by remember { mutableStateOf(null) }
    var deleteCorrection: CorrectionMemory.Entry? by remember { mutableStateOf(null) }
    var details by remember { mutableStateOf(false) }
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
        title = { Text(stringResource(R.string.smart_correct_status)) },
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
            stringResource(R.string.smart_model_details) to { details = true },
            stringResource(R.string.smart_correct_reset) to { reset = true },
        ),
        listKey = selectedTab,
        header = { term ->
            PrimaryTabRow(selectedTab.ordinal) {
                ModelTab.entries.forEach { tab ->
                    val name = when (tab) {
                        ModelTab.CORRECTIONS -> stringResource(R.string.smart_model_corrections, findCorrections(term).size)
                        ModelTab.WORDS -> stringResource(R.string.smart_model_words, findWords(term).size)
                    }
                    Tab(tab == selectedTab, { selectedTab = tab },
                        text = { Text(name, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) })
                }
            }
        },
        filteredItems = { term ->
            val items = when (selectedTab) {
                ModelTab.CORRECTIONS -> findCorrections(term).map { ModelItem.Correction(it) }
                ModelTab.WORDS -> findWords(term).map { ModelItem.Word(it.first, it.second) }
            }
            when {
                items.isNotEmpty() -> listOf(ModelItem.Sort) + items
                term.isNotBlank() -> listOf(ModelItem.Note(ctx.getString(R.string.smart_model_nothing_found)))
                selectedTab == ModelTab.WORDS -> listOf(ModelItem.Note(ctx.getString(R.string.smart_model_no_words)))
                else -> listOf(ModelItem.Note(ctx.getString(R.string.smart_model_no_corrections)))
            }
        },
        itemContent = { item ->
            when (item) {
                ModelItem.Sort -> Box(Modifier.fillMaxWidth().wrapContentSize(Alignment.CenterEnd).padding(end = 4.dp)) {
                    var open by remember { mutableStateOf(false) }
                    TextButton(onClick = { open = true }) {
                        Text(stringResource(R.string.smart_model_sort, stringResource(sort.label(selectedTab))) + " ▾")
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        SortOrder.entries.forEach { s ->
                            DropdownMenuItem(
                                text = { Text(stringResource(s.label(selectedTab))) },
                                onClick = { open = false; setSort(s) },
                            )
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
    if (details)
        ThreeButtonAlertDialog(
            onDismissRequest = { details = false },
            onConfirmed = { },
            confirmButtonText = null,
            cancelButtonText = stringResource(android.R.string.ok),
            title = { Text(stringResource(R.string.smart_model_details)) },
            content = { Overview(version) },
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
            onConfirmed = { SmartCorrect.forgetEverything(ctx); version++ },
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
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Line(stringResource(R.string.smart_model_label_model), model)
        if (s.neuralOn) {
            Line(stringResource(R.string.smart_model_label_speed),
                if (s.checks > 0) stringResource(R.string.smart_model_speed, s.avgMs.roundToInt().coerceAtLeast(1))
                else stringResource(R.string.smart_model_speed_unknown))
            if (s.checks > 0)
                Line(stringResource(R.string.smart_model_label_slowest), stringResource(R.string.smart_model_slowest, s.maxMs))
        }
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
    }
}
