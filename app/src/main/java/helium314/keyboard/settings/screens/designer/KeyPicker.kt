// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.latin.R
import helium314.keyboard.latin.designer.CatalogGroup
import helium314.keyboard.latin.designer.CatalogKey
import helium314.keyboard.latin.designer.KeyAction
import helium314.keyboard.latin.designer.KeyCatalog
import helium314.keyboard.latin.designer.Sections
import helium314.keyboard.latin.utils.SearchIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Choose what a key does. [missing] are keys that were removed, shown first. [onGap] is null if a gap can't be chosen */
@Composable
fun KeyPicker(
    title: String,
    missing: List<KeyAction>,
    isLetters: Boolean,
    forLongPress: Boolean,
    /** id of the section the key is for, null for other pages */
    section: Int?,
    onDismissRequest: () -> Unit,
    onGap: (() -> Unit)?,
    onPicked: (KeyAction) -> Unit,
) {
    val ctx = LocalContext.current
    var term by rememberSaveable { mutableStateOf("") }
    val catalog by produceState<List<CatalogGroup>?>(null) { value = withContext(Dispatchers.Default) { KeyCatalog.all(ctx) } }
    fun canUse(key: CatalogKey) = (forLongPress || !key.onlyLongPress) && !Sections.isDead(key.action.label, section)
        && (if (section == null) key.action.label != KeyLabel.SHIFT else key.action.label != Sections.label(section))
    val groups = remember(catalog, missing) {
        val sections = KeyCatalog.sections(ctx)
        val all = catalog?.let { listOf(sections) + it }?.map { group -> group.withKeys(group.keys.filter(::canUse)) }?.filter { it.keys.isNotEmpty() }
            ?: return@remember null
        if (missing.isEmpty()) all
        else listOf(CatalogGroup(R.string.designer_group_missing, missing.map { action -> sections.keys.firstOrNull { it.action == action } ?: KeyCatalog.find(action) ?: CatalogKey(action) })) + all
    }
    var found: List<CatalogKey>? by remember { mutableStateOf(null) }
    LaunchedEffect(term) {
        if (term.isBlank()) { found = null; return@LaunchedEffect }
        delay(150)
        found = withContext(Dispatchers.Default) { KeyCatalog.search(ctx, term).filter(::canUse) }
    }
    fun pick(action: KeyAction) { onDismissRequest(); onPicked(action) }

    BackHandler { onDismissRequest() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismissRequest) { Icon(painterResource(R.drawable.ic_close), stringResource(android.R.string.cancel)) }
                Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            OutlinedTextField(
                value = term,
                onValueChange = { term = it.take(1000) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text(stringResource(R.string.designer_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { SearchIcon() },
                trailingIcon = if (term.isEmpty()) null else { {
                    IconButton({ term = "" }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.delete)) }
                } },
                singleLine = true,
                shape = CircleShape,
                // what is typed can become the text of a key, so it must stay as it is
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false),
            )
            val state = rememberLazyGridState()
            val scope = rememberCoroutineScope()
            if (groups == null) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            if (term.isBlank())
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(groups) { i, group ->
                        SuggestionChip(
                            onClick = {
                                val index = groups.take(i).sumOf { it.keys.size + 1 } + (if (onGap != null) 1 else 0)
                                scope.launch { state.scrollToItem(index) }
                            },
                            label = { Text(group.title(ctx)) }
                        )
                    }
                }
            LazyVerticalGrid(
                columns = fourColumns,
                state = state,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (term.isNotBlank()) {
                    val text = term.trim()
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        WideKey(null, stringResource(R.string.designer_write, text), isLetters) {
                            val shown = if (text.codePointCount(0, text.length) > 8) text.take(text.offsetByCodePoints(0, 8)) + "…" else null
                            pick(KeyAction.ofText(text, shown))
                        }
                    }
                    keys(found.orEmpty(), isLetters, ::pick)
                } else {
                    if (onGap != null) item(span = { GridItemSpan(maxLineSpan) }) {
                        WideKey(null, stringResource(R.string.designer_gap), isLetters) { onDismissRequest(); onGap() }
                    }
                    groups.forEach { group ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(group.title(ctx), Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() },
                                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                        }
                        keys(group.keys, isLetters, ::pick)
                    }
                }
            }
        }
    }
}

/** functions are as wide as 4 characters, so the number of columns is a multiple of 4 */
private val fourColumns = object : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = ((availableSize + spacing) / (36.dp.roundToPx() + spacing) / 4 * 4).coerceAtLeast(4)
        val free = availableSize - spacing * (count - 1)
        return List(count) { free / count + if (it < free % count) 1 else 0 }
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.keys(keys: List<CatalogKey>, isLetters: Boolean, onPicked: (KeyAction) -> Unit) {
    items(keys, span = { GridItemSpan(if (it.name == null && it.meaning == null) 1 else 4) }) { key ->
        val name = key.name ?: key.meaning
        if (name != null) WideKey(key.action, stringResource(name, key.nameArg), isLetters) { onPicked(key.action) }
        else {
            val description = remember(key) { KeyCatalog.characterName(key.action.text.orEmpty()) ?: key.action.text.orEmpty() }
            Surface(
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable { onPicked(key.action) }.semantics { contentDescription = description },
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(Modifier.heightIn(min = 48.dp), Alignment.Center) { KeyContent(key.action, isLetters, MaterialTheme.colorScheme.onSurface, 22.dp) }
            }
        }
    }
}

@Composable
private fun WideKey(action: KeyAction?, name: String, isLetters: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (action != null) {
                Box(Modifier.widthIn(min = 32.dp), Alignment.Center) { KeyContent(action, isLetters, MaterialTheme.colorScheme.onSurface, 20.dp) }
                Box(Modifier.width(8.dp).size(8.dp))
            }
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
