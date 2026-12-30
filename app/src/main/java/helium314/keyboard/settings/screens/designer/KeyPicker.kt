// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.key
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridScope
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
import androidx.compose.material3.ExperimentalMaterial3Api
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
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.designer.RecentKeys
import helium314.keyboard.latin.designer.KeyTab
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

/**
 *  Choose what a key does. [missing] are keys that were removed, shown first, and [present] those on the keyboard.
 *  [onGap] is null if a gap can't be chosen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyPicker(
    title: String,
    missing: List<KeyAction>,
    present: Set<KeyAction>,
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
    var tab by rememberSaveable { mutableStateOf(KeyTab.COMMON) }
    var showMore by rememberSaveable { mutableStateOf(false) }
    var writeOwn by rememberSaveable { mutableStateOf(false) }
    // functions are there immediately, all characters take a moment
    val catalog by produceState<List<CatalogGroup>?>(null) { value = withContext(Dispatchers.Default) { KeyCatalog.all(ctx) } }
    fun canUse(key: CatalogKey) = (forLongPress || !key.onlyLongPress) && !Sections.isDead(key.action.label, section)
        && (if (section == null) key.action.label != KeyLabel.SHIFT else key.action.label != Sections.label(section))
    val isLoading = catalog == null && tab in listOf(KeyTab.LETTERS, KeyTab.SYMBOLS, KeyTab.EMOJIS)
    val groups = remember(catalog, missing, tab) {
        val sections = KeyCatalog.sections(ctx)
        val shown = if (tab != KeyTab.COMMON) listOf(sections).filter { it.tab == tab } + KeyCatalog.forTab(catalog ?: KeyCatalog.functions, tab)
            else listOf(
                CatalogGroup(R.string.designer_group_missing, missing.map { action -> sections.keys.firstOrNull { it.action == action } ?: KeyCatalog.find(action) ?: CatalogKey(action) }),
                KeyCatalog.common, KeyCatalog.recent(ctx.prefs()), sections
            )
        shown.map { group -> group.withKeys(group.keys.filter(::canUse)) }.filter { it.keys.isNotEmpty() }
    }
    var found: List<CatalogKey> by remember { mutableStateOf(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    LaunchedEffect(term, catalog) {
        if (term.isBlank()) { found = emptyList(); isSearching = false; return@LaunchedEffect }
        isSearching = true
        found = withContext(Dispatchers.Default) { KeyCatalog.searchFunctions(ctx, term).filter(::canUse) }
        val all = catalog ?: return@LaunchedEffect // starts again when it's there
        delay(150)
        found = withContext(Dispatchers.Default) { KeyCatalog.search(ctx, term, all).filter(::canUse) }
        isSearching = false
    }
    fun pick(action: KeyAction) { RecentKeys.add(ctx.prefs(), action); onDismissRequest(); onPicked(action) }

    BackHandler { onDismissRequest() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismissRequest) { Icon(painterResource(R.drawable.ic_close), stringResource(android.R.string.cancel)) }
                Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            if (term.isNotBlank()) {
                if (isSearching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp))
                val text = term.trim()
                // keys with a name come first, or a few characters if there are none
                val first = found.takeWhile { it.name != null || it.meaning != null }.ifEmpty { found.take(8) }
                KeyGrid(rememberLazyGridState()) {
                    keys(first, isLetters, present, ::pick)
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        WideKey(null, stringResource(R.string.designer_write, text), isLetters) { pick(ownText(text, null)) }
                    }
                    keys(found.drop(first.size), isLetters, present, ::pick)
                }
                return@Column
            }
            PrimaryScrollableTabRow(tab.ordinal, edgePadding = 8.dp) {
                KeyTab.entries.forEach { choice ->
                    Tab(tab == choice, { tab = choice }, text = { Text(stringResource(choice.title), maxLines = 1) })
                }
            }
            if (isLoading) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            key(tab) {
                val state = rememberLazyGridState()
                val scope = rememberCoroutineScope()
                val shown = groups.filter { showMore || !it.isMore }
                // to jump to a group, only where there is a lot to scroll
                val hasMore = shown.size < groups.size
                if (shown.size > 5 || hasMore) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(shown) { i, group ->
                        SuggestionChip(
                            onClick = { scope.launch { state.scrollToItem(shown.take(i).sumOf { it.keys.size + 1 }) } },
                            label = { Text(group.title(ctx)) }
                        )
                    }
                    if (hasMore) item { SuggestionChip({ showMore = true }, { Text(stringResource(R.string.designer_more_alphabets)) }) }
                }
                KeyGrid(state) {
                    if (tab == KeyTab.COMMON) {
                        item(span = { GridItemSpan(maxLineSpan) }) { WideKey(null, stringResource(R.string.designer_own_text), isLetters) { writeOwn = true } }
                        if (onGap != null) item(span = { GridItemSpan(maxLineSpan) }) {
                            WideKey(null, stringResource(R.string.designer_gap), isLetters) { onDismissRequest(); onGap() }
                        }
                    }
                    shown.forEach { group ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(group.title(ctx), Modifier.padding(start = 4.dp, top = 12.dp).semantics { heading() },
                                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                        }
                        keys(group.keys, isLetters, present, ::pick)
                    }
                    if (hasMore) item(span = { GridItemSpan(maxLineSpan) }) {
                        OutlinedButton({ showMore = true }, Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.designer_more_alphabets)) }
                    }
                }
            }
        }
    }
    if (writeOwn) OwnTextDialog({ writeOwn = false }) { text, shown -> pick(ownText(text, shown)) }
}

/** a long text is shortened on the key, if there is nothing else to show */
private fun ownText(text: String, shown: String?) =
    KeyAction.ofText(text, shown ?: if (text.codePointCount(0, text.length) > 8) text.take(text.offsetByCodePoints(0, 8)) + "…" else null)

@Composable
private fun OwnTextDialog(onDismissRequest: () -> Unit, onDone: (String, String?) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var shown by rememberSaveable { mutableStateOf("") }
    val options = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false)
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { onDone(text.trim(), shown.trim().ifEmpty { null }) },
        title = { Text(stringResource(R.string.designer_own_text)) },
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.designer_own_text_types)) },
                    supportingText = { Text(stringResource(R.string.designer_own_text_example)) }, singleLine = true, keyboardOptions = options)
                OutlinedTextField(shown, { shown = it.take(12) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.designer_shown)) },
                    supportingText = { Text(stringResource(R.string.designer_own_text_shown)) }, singleLine = true, keyboardOptions = options)
            }
        },
        checkOk = { text.isNotBlank() },
    )
}

@Composable
private fun KeyGrid(state: LazyGridState, content: LazyGridScope.() -> Unit) = LazyVerticalGrid(
    columns = fourColumns,
    state = state,
    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
    modifier = Modifier.fillMaxSize(),
    content = content
)

/** functions are as wide as 4 characters, so the number of columns is a multiple of 4 */
private val fourColumns = object : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = ((availableSize + spacing) / (36.dp.roundToPx() + spacing) / 4 * 4).coerceAtLeast(4)
        val free = availableSize - spacing * (count - 1)
        return List(count) { free / count + if (it < free % count) 1 else 0 }
    }
}

private fun LazyGridScope.keys(keys: List<CatalogKey>, isLetters: Boolean, present: Set<KeyAction>, onPicked: (KeyAction) -> Unit) {
    // emojis can be long too, but show only one sign
    fun isLongText(key: CatalogKey) = key.name == null && key.action.text.let { it != null && it.length > 4 && it[0] < '\u0080' }
    fun isWide(key: CatalogKey) = !key.isSmall && (key.name != null || key.meaning != null) || isLongText(key)
    items(keys, span = { GridItemSpan(if (isWide(it)) 4 else 1) }) { key ->
        val isPresent = key.action in present
        val name = (key.name ?: key.meaning)?.let { stringResource(it, key.nameArg) } ?: key.action.text.takeIf { isLongText(key) }
        if (name != null && isWide(key)) WideKey(key.action, name, isLetters, isPresent) { onPicked(key.action) }
        else {
            val description = name ?: remember(key) { KeyCatalog.characterName(key.action.text.orEmpty()) ?: key.action.text.orEmpty() }
            val state = stringResource(R.string.designer_present)
            Surface(
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable { onPicked(key.action) }
                    .semantics { contentDescription = description; if (isPresent) stateDescription = state },
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(Modifier.heightIn(min = 48.dp), Alignment.Center) {
                    KeyContent(key.action, isLetters, MaterialTheme.colorScheme.onSurface, 22.dp)
                    if (isPresent) PresentMark(null, Modifier.align(Alignment.TopEnd).padding(3.dp))
                }
            }
        }
    }
}

/** the key is on the keyboard already */
@Composable
private fun PresentMark(description: String?, modifier: Modifier = Modifier) =
    Icon(painterResource(R.drawable.ic_setup_check), description, modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)

@Composable
private fun WideKey(action: KeyAction?, name: String, isLetters: Boolean, isPresent: Boolean = false, onClick: () -> Unit) {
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
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (isPresent) PresentMark(stringResource(R.string.designer_present))
        }
    }
}
