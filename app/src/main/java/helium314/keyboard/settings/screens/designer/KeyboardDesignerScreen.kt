// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.latin.R
import helium314.keyboard.latin.designer.DesignKey
import helium314.keyboard.latin.designer.DesignPage
import helium314.keyboard.latin.designer.KeyAction
import helium314.keyboard.latin.designer.KeyCatalog
import helium314.keyboard.latin.designer.LayoutDesign
import helium314.keyboard.latin.designer.LayoutDesign.Direction
import helium314.keyboard.latin.designer.LayoutDesign.Position
import helium314.keyboard.latin.designer.Rows
import helium314.keyboard.latin.utils.BackButton
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeLocaleUtils.displayName
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsMap
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.settings.screens.SettingsPageContent
import kotlin.math.roundToInt

/** what the picked key is for */
private enum class PickFor { CHANGE, SHIFT, HELD, LEFT, RIGHT, ROW_ABOVE, ROW_BELOW }

private val pageNames = mapOf(
    DesignPage.LETTERS to R.string.designer_page_letters,
    DesignPage.SYMBOLS to R.string.designer_page_symbols,
    DesignPage.MORE_SYMBOLS to R.string.designer_page_more_symbols,
)

/** Edit the whole keyboard on a picture of it */
@OptIn(ExperimentalMaterial3Api::class)
/** [show] is the key of a toolbar setting to scroll to */
@Composable
fun KeyboardDesignerScreen(show: String?, onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val model: DesignerModel = viewModel()
    remember(model) { KeyboardIconsSet.instance.loadIcons(ctx); model.start(ctx) }
    val edit = model.edit(ctx)
    val rows = edit.rows
    val isLetters = model.page == DesignPage.LETTERS

    var pickFor: PickFor? by rememberSaveable { mutableStateOf(null) }
    var isToolbar by rememberSaveable { mutableStateOf(show != null) }
    var showSetting by rememberSaveable { mutableStateOf(show) } // only once
    var askUnsaved by rememberSaveable { mutableStateOf(false) }
    var askReset by rememberSaveable { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }

    fun run(action: () -> Unit): Boolean = try {
        action()
        (ctx.getActivity() as? SettingsActivity)?.prefChanged()
        true
    } catch (e: Exception) {
        Log.e("KeyboardDesigner", "error when saving", e)
        Toast.makeText(ctx, ctx.getString(R.string.designer_save_error, e.message ?: e.toString()), Toast.LENGTH_LONG).show()
        false
    }
    fun save() = run { model.save(ctx) }.also { if (it) Toast.makeText(ctx, R.string.designer_saved, Toast.LENGTH_SHORT).show() }
    fun back() { if (model.hasChanges) askUnsaved = true else onClickBack() }
    BackHandler { back() }

    if (pickFor == null) Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.designer_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(::back) },
                actions = {
                    // the toolbar settings are used immediately, there is nothing to undo or save
                    if (!isToolbar) IconButton(model::undo, enabled = edit.undo.isNotEmpty()) { Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.designer_undo)) }
                    if (!isToolbar) IconButton(model::redo, enabled = edit.redo.isNotEmpty()) { Icon(painterResource(R.drawable.ic_redo), stringResource(R.string.designer_redo)) }
                    if (!isToolbar || model.hasChanges) TextButton({ save() }, enabled = model.hasChanges) { Text(stringResource(R.string.save)) }
                    if (edit.isDesigned && !isToolbar) Box {
                        var showMenu by remember { mutableStateOf(false) }
                        IconButton({ showMenu = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.settings_more_options)) }
                        DropdownMenu(showMenu, { showMenu = false }) {
                            DropdownMenuItem({ Text(stringResource(R.string.designer_reset)) }, { showMenu = false; askReset = true })
                        }
                    }
                }
            )
        }
    ) { padding ->
        // not from the free height, which changes when the keyboard opens
        val screenHeight = LocalConfiguration.current.screenHeightDp
        val rowHeight = if (screenHeight < 700 || rows.size > 6) 42.dp else 48.dp
        val keepVisible = !isToolbar && screenHeight > rowHeight.value * rows.size + 380
        val scroll = rememberScrollState()
        LaunchedEffect(edit.selected) { if (keepVisible) scroll.scrollTo(0) }
        Column(
            Modifier.fillMaxSize().padding(padding).then(if (keepVisible) Modifier else Modifier.verticalScroll(scroll)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (model.languages.size > 1 && !isToolbar)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                    model.languages.forEachIndexed { i, subtype ->
                        FilterChip(model.language == i, { model.language = i }, { Text(subtype.displayName()) })
                    }
                }
            PrimaryTabRow(if (isToolbar) DesignPage.entries.size else model.page.ordinal) {
                @Composable fun PageTab(name: Int, selected: Boolean, onClick: () -> Unit) =
                    Tab(selected, onClick, text = { Text(stringResource(name), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) })
                DesignPage.entries.forEach { page ->
                    PageTab(pageNames[page]!!, !isToolbar && model.page == page) { model.page = page; isToolbar = false; showSetting = null }
                }
                PageTab(R.string.settings_screen_toolbar, isToolbar) { isToolbar = true }
            }
            if (isToolbar) {
                Column(Modifier.fillMaxWidth().widthIn(max = 720.dp).padding(horizontal = 12.dp)) {
                    DemoToolbar(Modifier.padding(top = 12.dp))
                    SettingsPageContent(SettingsMap.page(SettingsMap.TOOLBAR)!!, showSetting)
                }
                return@Column
            }
            Text(
                stringResource(if (isDragging) R.string.designer_hint_dragging else R.string.designer_hint),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2
            )
            DemoKeyboard(
                rows = rows, selected = edit.selected, isLetters = isLetters, rowHeight = rowHeight,
                onSelect = model::select,
                onMove = { from, to -> LayoutDesign.move(rows, from, to).let { (new, at) -> model.change(new, at) } },
                onDragging = { isDragging = it },
                modifier = Modifier.padding(horizontal = 6.dp).widthIn(max = 720.dp)
            )
            Column(
                Modifier.fillMaxWidth().widthIn(max = 720.dp)
                    .then(if (keepVisible) Modifier.weight(1f).verticalScroll(scroll) else Modifier)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val selected = edit.selected
                val key = selected?.let { LayoutDesign.key(rows, it) }
                if (key != null)
                    KeyPanel(rows, selected, key, isLetters, onPick = { pickFor = it }, onChange = model::change)
                else {
                    if (edit.isDesigned && !edit.isChanged) {
                        var text by remember { mutableStateOf("") }
                        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(R.string.designer_try)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_edit), null) }, shape = RoundedCornerShape(16.dp), maxLines = 3)
                    }
                    val missing = remember(rows, isLetters) { LayoutDesign.missingKeys(rows, isLetters) }
                    if (missing.isNotEmpty())
                        Text(stringResource(R.string.designer_missing, missing.joinToString(", ") { KeyCatalog.name(ctx, KeyAction(it)) }),
                            Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    if (isLetters) Panel {
                        val hasNumberRow = LayoutDesign.numberRow(rows) >= 0
                        Line(R.string.number_row) {
                            Switch(hasNumberRow, { model.showNumberRow(ctx, it) }, enabled = if (hasNumberRow) rows.size > 1 else rows.size < LayoutDesign.MAX_ROWS)
                        }
                    }
                    OutlinedButton({ pickFor = PickFor.ROW_BELOW }, enabled = rows.size < LayoutDesign.MAX_ROWS) {
                        Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.designer_add_row))
                    }
                    Text(stringResource(R.string.designer_note) + if (model.isShared() && model.languages.size > 1) " " + stringResource(R.string.designer_note_symbols) else "",
                        Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    pickFor?.let { purpose ->
        val at = edit.selected
        val present = remember(rows) { rows.flatten().flatMapTo(HashSet()) { k -> listOfNotNull(k.action) + k.popups.map { KeyAction(it) } } }
        val missing = remember(rows) {
            val usual = edit.saved.flatten().mapNotNull { it.action } + if (isLetters) ('a'..'z').map { KeyAction(it.toString()) } else emptyList()
            // other languages don't need the latin letters
            val isLatin = edit.saved.flatten().any { it.action?.label == "e" }
            usual.distinct().filter { it !in present && (isLatin || it.label.singleOrNull() !in 'a'..'z') }
        }
        val rowForNew = when {
            at == null -> rows.size
            purpose == PickFor.ROW_ABOVE -> at.row
            else -> at.row + 1
        }
        fun add(key: DesignKey) = when (purpose) {
            PickFor.CHANGE -> at?.let { model.change(LayoutDesign.change(rows, it) { old -> if (key.isGap) DesignKey(null, old.width) else old.withAction(key.action!!) }) }
            PickFor.SHIFT -> at?.let { model.change(LayoutDesign.change(rows, it) { old ->
                old.copy(shifted = key.action?.takeIf { a -> a != old.action || old.action?.text != null }, shiftedWhen = null, shiftedPopups = null) }) }
            PickFor.HELD -> at?.let { model.change(LayoutDesign.change(rows, it) { old ->
                old.copy(popups = (old.popups + key.action!!.spec).distinct().take(LayoutDesign.MAX_POPUPS), shiftedPopups = null) }) }
            PickFor.LEFT, PickFor.RIGHT -> at?.let {
                val position = if (purpose == PickFor.LEFT) it else Position(it.row, it.index + 1)
                val neighbour = LayoutDesign.key(rows, it)?.width?.takeIf { w -> w != DesignKey.FILL } ?: DesignKey.DEFAULT_WIDTH
                model.change(LayoutDesign.insert(rows, position, key.copy(width = neighbour)), position)
            }
            PickFor.ROW_ABOVE, PickFor.ROW_BELOW -> model.change(LayoutDesign.insertRow(rows, rowForNew, listOf(key)), Position(rowForNew, 0))
        }
        KeyPicker(
            title = stringResource(when (purpose) {
                PickFor.SHIFT -> R.string.designer_choose_shift
                PickFor.HELD -> R.string.designer_choose_long_press
                else -> R.string.designer_choose
            }),
            missing = missing, isLetters = isLetters, forLongPress = purpose == PickFor.HELD,
            onDismissRequest = { pickFor = null },
            onGap = if (purpose == PickFor.SHIFT || purpose == PickFor.HELD) null else { { add(DesignKey(null)) } },
            onPicked = { add(DesignKey(KeyAction("a")).withAction(it)) }
        )
    }
    if (askUnsaved)
        ConfirmationDialog(
            onDismissRequest = { askUnsaved = false },
            onConfirmed = { if (save()) onClickBack() },
            title = { Text(stringResource(R.string.designer_unsaved_title)) },
            content = { Text(stringResource(R.string.designer_unsaved)) },
            confirmButtonText = stringResource(R.string.save),
            neutralButtonText = stringResource(R.string.designer_discard),
            onNeutral = { askUnsaved = false; onClickBack() }
        )
    if (askReset)
        ConfirmationDialog(
            onDismissRequest = { askReset = false },
            onConfirmed = { run { model.reset(ctx) } },
            title = { Text(stringResource(R.string.designer_reset)) },
            content = { Text(stringResource(R.string.designer_reset_message, stringResource(pageNames[model.page]!!))) },
        )
}

/** everything about the selected key */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyPanel(rows: Rows, at: Position, key: DesignKey, isLetters: Boolean, onPick: (PickFor) -> Unit, onChange: (Rows, Position?, String?) -> Unit) {
    val ctx = LocalContext.current
    val text = key.action?.text
    var editShown by rememberSaveable(at) { mutableStateOf(false) }
    fun changeKey(name: String? = null, change: (DesignKey) -> DesignKey) = onChange(LayoutDesign.change(rows, at, change), at, name)

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(key.action?.let { KeyCatalog.name(ctx, it) } ?: stringResource(R.string.designer_gap), Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FilledTonalButton({ onPick(PickFor.CHANGE) }) { Text(stringResource(R.string.designer_change)) }
        }
        if (text != null) Line(R.string.designer_shown) {
            TextButton({ editShown = true }) { Text(KeyCatalog.shownText(key.action, isLetters), maxLines = 1) }
        }
        if (isLetters && text != null) Line(R.string.designer_with_shift) {
            val isLetter = Character.isLetter(text.codePointAt(0)) && text.codePointCount(0, text.length) == 1
            TextButton({ onPick(PickFor.SHIFT) }) {
                Text(key.shifted?.let { KeyCatalog.name(ctx, it) }
                    ?: stringResource(if (isLetter) R.string.designer_with_shift_default else R.string.designer_with_shift_same), maxLines = 1)
            }
            if (key.shifted != null)
                IconButton({ changeKey { it.copy(shifted = null, shiftedWhen = null, shiftedPopups = null) } }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.designer_long_press_remove, KeyCatalog.name(ctx, key.shifted)), Modifier.size(18.dp))
                }
        }
        if (key.action != null) {
            Text(stringResource(R.string.designer_long_press), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                key.popups.forEach { popup ->
                    val name = KeyCatalog.name(ctx, KeyAction(popup))
                    InputChip(
                        selected = false,
                        onClick = { changeKey { it.copy(popups = listOf(popup) + (it.popups - popup), shiftedPopups = null) } },
                        label = { Text(name, maxLines = 1) },
                        trailingIcon = {
                            IconButton({ changeKey { it.copy(popups = it.popups - popup, shiftedPopups = null) } }, Modifier.size(28.dp)) {
                                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.designer_long_press_remove, name), Modifier.size(16.dp))
                            }
                        }
                    )
                }
                FilterChip(false, { onPick(PickFor.HELD) }, { Text(stringResource(R.string.designer_long_press_add)) }, enabled = key.popups.size < LayoutDesign.MAX_POPUPS,
                    leadingIcon = { Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(16.dp)) })
            }
            if (key.popups.isNotEmpty() && isLetters)
                Text(stringResource(R.string.designer_long_press_explanation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Panel {
        val shownWidth = LayoutDesign.places(rows[at.row])[at.index].width
        val isFill = key.width == DesignKey.FILL
        fun setWidth(width: Float) = changeKey("width $at") { it.copy(width = ((width * 200).roundToInt() / 200f).coerceIn(DesignKey.MIN_WIDTH, 1f)) }
        Text("${stringResource(R.string.designer_width)}: ${((if (isFill) shownWidth else key.width) * 100).let { if (it % 1f < 0.05f || it % 1f > 0.95f) it.roundToInt().toString() else "%.1f".format(it) }} %",
            style = MaterialTheme.typography.titleSmall)
        if (!isFill) Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton({ setWidth(key.width - 0.005f) }) { Text("−") }
            Slider(key.width, ::setWidth, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = DesignKey.MIN_WIDTH..0.8f)
            OutlinedButton({ setWidth(key.width + 0.005f) }) { Text("+") }
        }
        Line(R.string.designer_width_fill) {
            Switch(isFill, { fill -> if (fill) changeKey { it.copy(width = DesignKey.FILL) } else setWidth(shownWidth) })
        }
        TextButton({ onChange(LayoutDesign.sameWidth(rows, at.row), at, null) }) { Text(stringResource(R.string.designer_width_even)) }
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.designer_move), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            listOf(
                Triple(Direction.LEFT, "left", R.string.designer_move_left),
                Triple(Direction.UP, "up", R.string.designer_move_up),
                Triple(Direction.DOWN, "down", R.string.designer_move_down),
                Triple(Direction.RIGHT, "right", R.string.designer_move_right),
            ).forEach { (direction, icon, name) ->
                val new = LayoutDesign.step(rows, at, direction)
                val description = stringResource(name)
                IconButton({ new?.let { onChange(it.first, it.second, null) } }, Modifier.semantics { contentDescription = description }, enabled = new != null) {
                    // same icons as on the keyboard, painterResource can't load them
                    KeyContent(KeyAction(icon), isLetters, LocalContentColor.current, 24.dp)
                }
            }
        }
        Text(stringResource(R.string.designer_add), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val canAddKey = LayoutDesign.canAddKey(rows, at.row)
            val canAddRow = rows.size < LayoutDesign.MAX_ROWS
            OutlinedButton({ onPick(PickFor.LEFT) }, enabled = canAddKey) { Text(stringResource(R.string.designer_add_left)) }
            OutlinedButton({ onPick(PickFor.RIGHT) }, enabled = canAddKey) { Text(stringResource(R.string.designer_add_right)) }
            OutlinedButton({ onPick(PickFor.ROW_ABOVE) }, enabled = canAddRow) { Text(stringResource(R.string.designer_add_row_above)) }
            OutlinedButton({ onPick(PickFor.ROW_BELOW) }, enabled = canAddRow) { Text(stringResource(R.string.designer_add_row_below)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ onChange(LayoutDesign.remove(rows, at), null, null) }, enabled = rows.sumOf { it.size } > 1) {
                Text(stringResource(R.string.designer_delete_key), color = MaterialTheme.colorScheme.error)
            }
            TextButton({ onChange(LayoutDesign.removeRow(rows, at.row), null, null) }, enabled = rows.size > 1) {
                Text(stringResource(R.string.designer_delete_row), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (editShown && text != null) {
        var shown by rememberSaveable { mutableStateOf(KeyCatalog.shownText(key.action, isLetters)) }
        ThreeButtonAlertDialog(
            onDismissRequest = { editShown = false },
            onConfirmed = { changeKey { it.copy(action = KeyAction.ofText(text, shown.trim().ifEmpty { null })) } },
            title = { Text(stringResource(R.string.designer_shown)) },
            content = {
                OutlinedTextField(shown, { shown = it.take(12) }, Modifier.fillMaxWidth(), singleLine = true,
                    supportingText = { Text(stringResource(R.string.designer_shown_explanation, text)) })
            },
        )
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
private fun Line(name: Int, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        content()
    }
}
