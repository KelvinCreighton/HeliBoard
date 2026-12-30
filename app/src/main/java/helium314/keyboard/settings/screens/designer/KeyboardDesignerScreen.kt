// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import android.widget.Toast
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.selection.toggleable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
import helium314.keyboard.latin.R
import helium314.keyboard.latin.designer.DesignKey
import helium314.keyboard.latin.designer.DesignPage
import helium314.keyboard.latin.designer.DesignStore
import helium314.keyboard.latin.designer.KeyAction
import helium314.keyboard.latin.designer.KeyCatalog
import helium314.keyboard.latin.designer.LayoutDesign
import helium314.keyboard.latin.designer.LayoutDesign.Direction
import helium314.keyboard.latin.designer.LayoutDesign.Position
import helium314.keyboard.latin.designer.QuickAdd
import helium314.keyboard.latin.designer.Rows
import helium314.keyboard.latin.designer.Section
import helium314.keyboard.latin.designer.Sections
import helium314.keyboard.latin.designer.ToolbarButton
import helium314.keyboard.latin.designer.ToolbarDesign
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.BackButton
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeLocaleUtils.ownDisplayNames
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.defaultCode
import helium314.keyboard.latin.utils.defaultLongClickCode
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.dialogs.TextInputDialog
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog
import helium314.keyboard.settings.screens.openSetting
import helium314.keyboard.settings.screens.prefChangeCount
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** what the picked key is for */
private enum class PickFor { CHANGE, SHIFT, HELD, LEFT, RIGHT, ROW_ABOVE, ROW_BELOW }

/** for the dialog that asks for the name of a section */
private enum class NameFor { NEW, RENAME }

/** Edit the whole keyboard on a picture of it */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeyboardDesignerScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val model: DesignerModel = viewModel()
    remember(model) { KeyboardIconsSet.instance.loadIcons(ctx); model.start(ctx) }
    val edit = model.edit(ctx)
    val rows = edit.rows
    val isLetters = model.page == DesignPage.LETTERS
    val isToolbar = model.isToolbarShown
    val isOther = model.page.isOther

    var pickFor: PickFor? by rememberSaveable { mutableStateOf(null) }
    var pickButton: ToolbarPick? by rememberSaveable { mutableStateOf(null) }
    val toolbar = model.toolbar
    val prefChange = prefChangeCount()
    val toolbarMode = remember(prefChange) { Settings.readToolbarMode(ctx.prefs()) }
    // the clipboard has its toolbar even if the other is hidden, unless that's hidden everywhere
    val isToolbarHidden = remember(prefChange, toolbar.isClipboard) {
        toolbarMode == ToolbarMode.HIDDEN
            && (!toolbar.isClipboard || ctx.prefs().getBoolean(Settings.PREF_TOOLBAR_HIDING_GLOBAL, Defaults.PREF_TOOLBAR_HIDING_GLOBAL))
    }
    val canPin = !toolbar.isClipboard && toolbarMode != ToolbarMode.TOOLBAR_KEYS
    var showVersions by rememberSaveable { mutableStateOf(false) }
    var showReadyMade by rememberSaveable { mutableStateOf(false) }
    var askCopyTo by rememberSaveable { mutableStateOf(false) }
    // a finger moves whole rows, not keys
    var isMovingRows by rememberSaveable { mutableStateOf(false) }
    if (isMovingRows && (isToolbar || edit.selected != null || rows.size < 2)) isMovingRows = false
    // only if saving failed
    var askUnsaved by rememberSaveable { mutableStateOf(false) }
    var askReset by rememberSaveable { mutableStateOf(false) }
    var askName: NameFor? by rememberSaveable { mutableStateOf(null) }
    var askRemove by rememberSaveable { mutableStateOf(false) }
    val pageName = KeyCatalog.pageName(ctx, model.page, model.sections)
    // not inside of the scaffold, so it stays when a key was picked
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var isDragging by remember { mutableStateOf(false) }
    // where the keyboard is when nothing is scrolled
    var keyboardTop by remember { mutableIntStateOf(0) }
    var tapCount by remember { mutableIntStateOf(0) }

    fun run(action: () -> Unit): Boolean = try {
        action()
        (ctx.getActivity() as? SettingsActivity)?.prefChanged()
        true
    } catch (e: Exception) {
        Log.e("KeyboardDesigner", "error when saving", e)
        Toast.makeText(ctx, ctx.getString(R.string.designer_save_error, e.message ?: e.toString()), Toast.LENGTH_LONG).show()
        false
    }
    var showSaved by remember { mutableStateOf(false) }
    /** @return whether everything is saved now */
    fun save() = !model.hasChanges || run { model.save(ctx) }
    fun back() { if (save()) onClickBack() else askUnsaved = true }
    // Shortly after a change, so that moving a slider is only one. If this fails, the next change or leaving tries it again.
    LaunchedEffect(edit.rows, toolbar.toolbars) {
        if (!model.hasChanges) return@LaunchedEffect
        delay(500)
        if (save()) showSaved = true
    }
    LaunchedEffect(showSaved) { if (showSaved) { delay(2500); showSaved = false } }
    // also when something else is opened, or the app is left
    val currentSave by rememberUpdatedState(::save)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { currentSave() }
    DisposableEffect(Unit) { onDispose { currentSave() } }

    val isSelected = if (isToolbar) !isToolbarHidden && toolbar.selected != null else edit.selected != null
    /** closes what belongs to the key or button, and shows the top of the page again */
    fun closePanel() {
        model.showToolbars(isToolbar)
        scope.launch { scroll.animateScrollTo(0) }
    }
    BackHandler { if (isMovingRows) isMovingRows = false else if (isSelected) closePanel() else back() }

    if (pickFor == null && pickButton == null && !showVersions && !showReadyMade) Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.designer_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(::back) },
                actions = {
                    IconButton(model::undo, enabled = model.canUndo) { Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.designer_undo)) }
                    IconButton(model::redo, enabled = model.canRedo) { Icon(painterResource(R.drawable.ic_redo), stringResource(R.string.designer_redo)) }
                    Box {
                        var showMenu by remember { mutableStateOf(false) }
                        IconButton({ showMenu = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.settings_more_options)) }
                        DropdownMenu(showMenu, { showMenu = false }) {
                            // what is there now is not saved yet, or was just saved
                            val hasVersions = remember { save(); model.versions(ctx).isNotEmpty() }
                            DropdownMenuItem({ Text(stringResource(R.string.designer_versions)) }, { showMenu = false; showVersions = true }, enabled = hasVersions)
                            // can be undone, so there is no need to ask
                            if (isToolbar) DropdownMenuItem(
                                { Text(stringResource(if (toolbar.isClipboard) R.string.designer_toolbar_clipboard_reset else R.string.designer_toolbar_reset)) },
                                { showMenu = false; model.resetToolbar(ctx) },
                                enabled = !isToolbarHidden && model.canResetToolbar(ctx)
                            )
                            else if (!model.page.isOwn)
                                DropdownMenuItem({ Text(stringResource(R.string.designer_reset)) }, { showMenu = false; askReset = true }, enabled = edit.canReset)
                        }
                    }
                }
            )
        },
        bottomBar = {
            // only pages that can be opened by a text field
            val fieldType = when {
                isToolbar || !isOther -> KeyboardType.Text
                model.page.type == LayoutType.NUMBER -> KeyboardType.Decimal
                model.page.type == LayoutType.PHONE || model.page.type == LayoutType.PHONE_SYMBOLS -> KeyboardType.Phone
                else -> null
            }
            // here it's above the real keyboard when that opens. That one gets changes only when it's opened.
            if (fieldType != null && !isSelected) key(fieldType) {
                var text by remember { mutableStateOf("") }
                val focusManager = LocalFocusManager.current
                LaunchedEffect(edit.rows, toolbar.toolbars) { focusManager.clearFocus() }
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) save() },
                        placeholder = { Text(stringResource(R.string.designer_try)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_edit), null) }, shape = RoundedCornerShape(16.dp), maxLines = 3,
                        keyboardOptions = KeyboardOptions(keyboardType = fieldType))
                }
            }
        }
    ) { padding ->
        // not from the free height, which changes when the keyboard opens
        val screenHeight = LocalConfiguration.current.screenHeightDp
        val screenWidth = LocalConfiguration.current.screenWidthDp
        val rowHeight = if (screenHeight < 700 || rows.size > 6) 42.dp else if (screenHeight < 800) 48.dp else 52.dp
        // everything is scrolled, but the keyboard stays at the top if there is enough space for what belongs to the key
        val keepVisible = screenHeight > rowHeight.value * rows.size + 400
        // Only for another key, the buttons to move a key have to stay where they are. And not while it's dragged.
        LaunchedEffect(tapCount, isDragging) {
            if (tapCount == 0 || isDragging || !keepVisible) return@LaunchedEffect
            repeat(2) { withFrameNanos { } } // until there is something to scroll
            scroll.animateScrollTo(keyboardTop)
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
                listOf(false to R.string.settings_page_keys, true to R.string.settings_screen_toolbar).forEachIndexed { i, (toolbars, name) ->
                    SegmentedButton(isToolbar == toolbars, { if (isToolbar != toolbars) model.showToolbars(toolbars) }, SegmentedButtonDefaults.itemShape(i, 2)) {
                        Text(stringResource(name), maxLines = 1)
                    }
                }
            }
            FlowRow(Modifier.fillMaxWidth().widthIn(max = 720.dp).padding(horizontal = 12.dp).padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                if (isToolbar) listOf(false to R.string.designer_toolbar_main, true to R.string.designer_toolbar_clipboard).forEach { (isClipboard, name) ->
                    FilterChip(toolbar.isClipboard == isClipboard, { model.showToolbar(isClipboard) }, { Text(stringResource(name)) })
                }
                else PageChips(model, onAdd = { askName = NameFor.NEW }, onRestore = { section ->
                    if (run { model.save(ctx); model.restoreSection(ctx, section.id) }) model.page = DesignPage(section.id)
                })
            }
            Text(
                stringResource(if (isMovingRows) R.string.designer_hint_rows else if (isDragging) R.string.designer_hint_dragging else if (showSaved) R.string.designer_saved else R.string.designer_hint),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (isToolbar) {
              if (isToolbarHidden)
                TextButton({ SettingsDestination.openSetting(Settings.PREF_TOOLBAR_MODE) }) { Text(stringResource(R.string.designer_toolbar_hidden)) }
              else DemoToolbar(
                toolbar.buttons, toolbar.selected, showPinned = canPin,
                onSelect = { if (it == null) closePanel() else model.selectButton(it) },
                onMove = { from, gap -> ToolbarDesign.move(toolbar.buttons, from, gap).let { model.changeToolbar(it.first, it.second) } },
                onAdd = { pickButton = ToolbarPick.ADD },
                modifier = Modifier.padding(horizontal = 6.dp).widthIn(max = 720.dp)
              )
            val button = toolbar.selected?.takeIf { it in toolbar.buttons.indices && !isToolbarHidden }
            if (button != null) Box(Modifier.widthIn(max = 720.dp).padding(horizontal = 12.dp, vertical = 12.dp)) {
                ToolbarPanel(toolbar.buttons, button, canPin = canPin,
                    canChangeHeld = toolbar.isClipboard || toolbarMode != ToolbarMode.EXPANDABLE
                        || !ctx.prefs().getBoolean(Settings.PREF_QUICK_PIN_TOOLBAR_KEYS, Defaults.PREF_QUICK_PIN_TOOLBAR_KEYS),
                    onPick = { pickButton = it }, onChange = model::changeToolbar, onClose = ::closePanel)
            }
              return@Column
            }
            val canChangeRows = model.page.maxRows > 1
            if (isMovingRows) {
                RowMover(rows, isLetters, rowHeight, onMove = { row, gap -> model.moveRow(row, gap, select = false) },
                    modifier = Modifier.padding(horizontal = 6.dp).widthIn(max = 720.dp))
                FilledTonalButton({ isMovingRows = false }, Modifier.padding(12.dp)) { Text(stringResource(R.string.designer_drag_rows_done)) }
                return@Column
            }
            if (canChangeRows) AddRowButton(R.string.designer_add_row_top, rows) { model.addRow(ctx, true) }
            Row(Modifier.onPlaced { keyboardTop = it.positionInParent().y.roundToInt() }
                .offset { IntOffset(0, if (keepVisible) (scroll.value - keyboardTop).coerceAtLeast(0) else 0) }
                .zIndex(1f).background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 6.dp).widthIn(max = 720.dp)) {
              DemoKeyboard(
                rows = rows, selected = edit.selected, isLetters = isLetters, showHints = isLetters || isOther, maxRows = model.page.maxRows, rowHeight = rowHeight,
                onSelect = {
                    if (it == null) closePanel()
                    else { model.select(it); tapCount++ }
                },
                onMove = { from, to -> LayoutDesign.move(rows, from, to).let { (new, at) -> model.change(new, at) } },
                onDragging = { isDragging = it },
                modifier = Modifier.weight(1f)
              )
            }
            if (canChangeRows) AddRowButton(R.string.designer_add_row_bottom, rows) { model.addRow(ctx, false) }
            Column(
                Modifier.fillMaxWidth().widthIn(max = 720.dp)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val selected = edit.selected
                val key = selected?.let { LayoutDesign.key(rows, it) }
                if (key != null)
                    KeyPanel(rows, selected, key, isLetters, model.page.maxRows, onPick = { pickFor = it }, onChange = model::change,
                        onRemoveRow = { model.removeRow(selected.row) }, onCopyRow = { model.copyRow(selected.row) },
                        onMoveRow = { gap -> model.moveRow(selected.row, gap, select = true) }, onClose = ::closePanel)
                else {
                    val canBeOpened = remember(model.page, model.language, model.sections) { model.canBeOpened(ctx) }
                    if (!canBeOpened) Panel {
                        Text(stringResource(R.string.designer_section_no_key), style = MaterialTheme.typography.bodyLarge)
                        FilledTonalButton({
                            if (!model.addKeyToMain(ctx)) Toast.makeText(ctx, R.string.designer_section_no_space, Toast.LENGTH_LONG).show()
                        }) { Text(stringResource(R.string.designer_section_add_key)) }
                    }
                    val missing = remember(rows, model.page, model.sections) {
                        if (isOther) LayoutDesign.missingKeys(rows, model.page) else LayoutDesign.missingKeys(rows, isLetters, model.sections)
                    }
                    if (missing.isNotEmpty())
                        Text(stringResource(R.string.designer_missing, missing.joinToString(", ") { KeyCatalog.name(ctx, KeyAction(it)) }),
                            Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    if (!isOther) {
                        val missingExtras = remember(rows) { QuickAdd.entries.filterNot { it.isIn(rows) } }
                        if (missingExtras.isNotEmpty()) Panel {
                            Text(stringResource(R.string.designer_quick), style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                missingExtras.forEach { extra ->
                                    FilterChip(false, {
                                        if (!model.quickAdd(ctx, extra)) Toast.makeText(ctx, R.string.designer_quick_no_space, Toast.LENGTH_LONG).show()
                                    }, { Text(stringResource(extra.title)) }, leadingIcon = { Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(18.dp)) })
                                }
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isLetters) OutlinedButton({ showReadyMade = true }) { Text(stringResource(R.string.designer_ready)) }
                        if (canChangeRows && rows.size > 1) OutlinedButton({ isMovingRows = true }) { Text(stringResource(R.string.designer_drag_rows)) }
                        if (isLetters && model.languages.size > 1) OutlinedButton({ askCopyTo = true }) { Text(stringResource(R.string.designer_copy_to)) }
                    }
                    if (!isLetters && !isOther) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (model.page.isOwn) OutlinedButton({ askName = NameFor.RENAME }) { Text(stringResource(R.string.designer_section_rename)) }
                        TextButton({ askRemove = true }) {
                            Text(stringResource(R.string.designer_section_remove), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    val sharedNote = if (isOther) R.string.designer_note_page else R.string.designer_note_symbols
                    Text((if (isOther) KeyCatalog.pageDescription(ctx, model.page) else stringResource(R.string.designer_note))
                            + if (model.isShared() && model.languages.size > 1) " " + stringResource(sharedNote) else "",
                        Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    pickFor?.let { purpose ->
        val at = edit.selected
        val present = remember(rows) { rows.flatten().flatMapTo(HashSet()) { k -> listOfNotNull(k.action) + k.popups.map { KeyAction(it) } } }
        val missing = remember(rows) {
            val usual = edit.atStart.flatten().mapNotNull { it.action } + if (isLetters) ('a'..'z').map { KeyAction(it.toString()) } else emptyList()
            // other languages don't need the latin letters
            val isLatin = edit.atStart.flatten().any { it.action?.label == "e" }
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
        val oldName = at?.let { LayoutDesign.key(rows, it) }?.action?.let { KeyCatalog.name(ctx, it) }
        KeyPicker(
            title = stringResource(when (purpose) {
                PickFor.SHIFT -> R.string.designer_choose_shift
                PickFor.HELD -> R.string.designer_choose_long_press
                PickFor.CHANGE -> if (oldName != null) R.string.designer_choose_change else R.string.designer_choose
                else -> R.string.designer_choose
            }, oldName.orEmpty()),
            missing = missing, present = remember(rows) { rows.flatten().mapNotNullTo(HashSet()) { it.action } }, isLetters = isLetters, forLongPress = purpose == PickFor.HELD, section = model.page.sectionId,
            onDismissRequest = { pickFor = null },
            onGap = if (purpose == PickFor.SHIFT || purpose == PickFor.HELD) null else { { add(DesignKey(null)) } },
            onPicked = { add(DesignKey(KeyAction("a"), type = if (model.page.isNumbers) KeyType.NUMERIC else null).withAction(it)) }
        )
    }
    pickButton?.let { purpose ->
        val buttons = toolbar.buttons
        val at = toolbar.selected
        val used = buttons.map { it.key }
        fun change(change: (ToolbarButton) -> ToolbarButton) {
            if (at != null) model.changeToolbar(buttons.mapIndexed { i, old -> if (i == at) change(old) else old }, at)
        }
        val available = remember(purpose) { 
            if (purpose == ToolbarPick.HELD) ToolbarDesign.available(ctx.prefs(), false)
            else ToolbarDesign.available(ctx.prefs(), toolbar.isClipboard).filter { it !in used }
        }
        ToolbarPicker(
            title = stringResource(if (purpose == ToolbarPick.HELD) R.string.designer_choose_long_press else R.string.designer_toolbar_choose),
            keys = available,
            onDismissRequest = { pickButton = null },
            onNothing = if (purpose == ToolbarPick.HELD) { { change { it.copy(held = KeyCode.UNSPECIFIED) } } } else null,
            onPicked = { key ->
                when (purpose) {
                    // with suggestions only, others would not be shown at all
                    ToolbarPick.ADD -> model.changeToolbar(buttons + ToolbarButton(key, isPinned = canPin && toolbarMode == ToolbarMode.SUGGESTION_STRIP), buttons.size)
                    ToolbarPick.CHANGE -> change { ToolbarButton(key, it.isPinned) }
                    ToolbarPick.HELD -> change { it.copy(held = key.defaultCode.takeIf { code -> code != it.key.defaultLongClickCode }) }
                }
            }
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
    if (showVersions) {
        val versions = remember { model.versions(ctx) }
        VersionsScreen(versions, onDismissRequest = { showVersions = false }, onPicked = { showVersions = false; model.useVersion(ctx, it) }) { version ->
            if (isToolbar) DemoToolbar(remember(version) { ToolbarDesign.readVersion(ctx.prefs(), version, toolbar.isClipboard) }, null, showPinned = canPin,
                onSelect = { }, onMove = { _, _ -> }, onAdd = null)
            else remember(version) { DesignStore.readVersion(version, model.page) }?.let { old ->
                DemoKeyboard(old, null, isLetters, showHints = false, model.page.maxRows, rowHeight = 34.dp, onSelect = { }, onMove = { _, _ -> }, onDragging = { })
            }
        }
    }
    if (showReadyMade) {
        val standard = remember { DesignStore.loadStandard(ctx, model.subtype) }
        ReadyMadeScreen({ showReadyMade = false }, onPicked = { showReadyMade = false; model.useReadyMade(ctx, it.make(standard)) }) { choice ->
            DemoKeyboard(remember(choice) { choice.make(standard) }, null, isLetters, showHints = true, model.page.maxRows, rowHeight = 34.dp,
                onSelect = { }, onMove = { _, _ -> }, onDragging = { })
        }
    }
    if (askCopyTo) {
        val names = remember(model.languages) { model.languages.ownDisplayNames() }
        val others = names.indices.filter { it != model.language }
        // with only one there is nothing to choose
        var chosen by rememberSaveable { mutableStateOf(if (others.size == 1) others else emptyList()) }
        ThreeButtonAlertDialog(
            onDismissRequest = { askCopyTo = false },
            onConfirmed = {
                var failed = emptyList<Int>()
                if (run { failed = model.copyToLanguages(ctx, chosen) }) {
                    val message = if (failed.isEmpty()) ctx.getString(R.string.designer_copy_to_done)
                        else ctx.getString(R.string.designer_copy_to_failed, failed.joinToString(", ") { names[it] })
                    Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
                }
            },
            title = { Text(stringResource(R.string.designer_copy_to)) },
            content = {
                Column {
                    Text(stringResource(R.string.designer_copy_to_about, names[model.language]), Modifier.padding(bottom = 8.dp))
                    others.forEach { i ->
                        val isChosen = i in chosen
                        Row(Modifier.fillMaxWidth().toggleable(isChosen, role = Role.Checkbox) { chosen = if (it) chosen + i else chosen - i }
                            .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(isChosen, null)
                            Text(names[i], Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            scrollContent = true,
            checkOk = { chosen.isNotEmpty() },
            confirmButtonText = stringResource(R.string.designer_copy_to_confirm),
        )
    }
    if (askReset)
        ConfirmationDialog(
            onDismissRequest = { askReset = false },
            onConfirmed = { run { model.save(ctx); model.reset(ctx) } },
            title = { Text(stringResource(R.string.designer_reset)) },
            content = { Text(stringResource(if (isOther) R.string.designer_reset_message_page else R.string.designer_reset_message, pageName)) },
        )
    if (askRemove)
        ConfirmationDialog(
            onDismissRequest = { askRemove = false },
            onConfirmed = { run { model.save(ctx); model.removeSection(ctx) } },
            title = { Text(stringResource(R.string.designer_section_remove_title, pageName)) },
            content = { Text(stringResource(if (model.page.isOwn) R.string.designer_section_remove_message else R.string.designer_section_remove_message_standard)) },
            confirmButtonText = stringResource(R.string.designer_section_remove),
        )
    askName?.let { purpose ->
        val isNew = purpose == NameFor.NEW
        val otherNames = model.sections.filter { isNew || it.id != model.page.section }.map { KeyCatalog.sectionName(ctx, it).lowercase() }
        fun isFree(name: String) = name.trim().lowercase() !in otherNames
        val numbered = stringResource(R.string.designer_section)
        TextInputDialog(
            onDismissRequest = { askName = null },
            onConfirmed = { name ->
                if (isNew) run { model.save(ctx); model.addSection(ctx, name.trim()) }
                else run { model.save(ctx); model.renameSection(ctx, name.trim()) }
            },
            title = { Text(stringResource(if (isNew) R.string.designer_section_new else R.string.designer_section_rename)) },
            textInputLabel = { Text(stringResource(R.string.designer_section_name)) },
            initialText = if (!isNew) pageName else generateSequence(model.sections.size + 1) { it + 1 }.map { "$numbered $it" }.first(::isFree),
            checkTextValid = { it.isNotBlank() && it.trim().length <= Sections.MAX_NAME_LENGTH && isFree(it) },
        )
    }
}

/** everything about the selected key */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyPanel(rows: Rows, at: Position, key: DesignKey, isLetters: Boolean, maxRows: Int, onPick: (PickFor) -> Unit,
                     onChange: (Rows, Position?, String?) -> Unit, onRemoveRow: () -> Unit, onCopyRow: () -> Unit, onMoveRow: (Int) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val text = key.action?.text
    var editShown by rememberSaveable(at) { mutableStateOf(false) }
    fun changeKey(name: String? = null, change: (DesignKey) -> DesignKey) = onChange(LayoutDesign.change(rows, at, change), at, name)

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(key.action?.let { KeyCatalog.name(ctx, it) } ?: stringResource(R.string.designer_gap), Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FilledTonalButton({ onPick(PickFor.CHANGE) }) { Text(stringResource(R.string.designer_change)) }
            ClosePanelButton(onClose)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.designer_move), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            listOf(
                Triple(Direction.LEFT, "left", R.string.designer_move_left),
                Triple(Direction.UP, "up", R.string.designer_move_up),
                Triple(Direction.DOWN, "down", R.string.designer_move_down),
                Triple(Direction.RIGHT, "right", R.string.designer_move_right),
            ).forEach { (direction, icon, name) ->
                val new = LayoutDesign.step(rows, at, direction, maxRows)
                val description = stringResource(name)
                IconButton({ new?.let { onChange(it.first, it.second, null) } }, Modifier.semantics { contentDescription = description }, enabled = new != null) {
                    // same icons as on the keyboard, painterResource can't load them
                    KeyContent(KeyAction(icon), isLetters, LocalContentColor.current, 24.dp)
                }
            }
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
    if (maxRows > 1) Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.designer_row), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            // the gap above the row before, or below the next one
            listOf(Triple(at.row - 1, "up", R.string.designer_row_up), Triple(at.row + 2, "down", R.string.designer_row_down)).forEach { (gap, icon, name) ->
                val description = stringResource(name)
                IconButton({ onMoveRow(gap) }, Modifier.semantics { contentDescription = description }, enabled = gap in 0..rows.size) {
                    KeyContent(KeyAction(icon), isLetters, LocalContentColor.current, 24.dp)
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onCopyRow, enabled = rows.size < maxRows) { Text(stringResource(R.string.designer_copy_row)) }
            TextButton(onRemoveRow, enabled = rows.size > 1) {
                Text(stringResource(R.string.designer_remove_row), color = if (rows.size > 1) MaterialTheme.colorScheme.error else Color.Unspecified)
            }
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
        Text(stringResource(R.string.designer_add), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val canAddKey = LayoutDesign.canAddKey(rows, at.row)
            val canAddRow = rows.size < maxRows
            OutlinedButton({ onPick(PickFor.LEFT) }, enabled = canAddKey) { Text(stringResource(R.string.designer_add_left)) }
            OutlinedButton({ onPick(PickFor.RIGHT) }, enabled = canAddKey) { Text(stringResource(R.string.designer_add_right)) }
            OutlinedButton({ onPick(PickFor.ROW_ABOVE) }, enabled = canAddRow) { Text(stringResource(R.string.designer_add_row_above)) }
            OutlinedButton({ onPick(PickFor.ROW_BELOW) }, enabled = canAddRow) { Text(stringResource(R.string.designer_add_row_below)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ onChange(LayoutDesign.remove(rows, at), null, null) }, enabled = rows.sumOf { it.size } > 1) {
                Text(stringResource(R.string.designer_delete_key), color = MaterialTheme.colorScheme.error)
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
private fun AddRowButton(name: Int, rows: Rows, onClick: () -> Unit) {
    TextButton(onClick, enabled = rows.size < LayoutDesign.MAX_ROWS) {
        Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
        Text(stringResource(name))
    }
}

/** to choose what is shown: the language, a section, or one of the other pages */
@Composable
private fun PageChips(model: DesignerModel, onAdd: () -> Unit, onRestore: (Section) -> Unit) {
    val ctx = LocalContext.current
    if (model.languages.size > 1) {
        val names = remember(model.languages) { model.languages.ownDisplayNames() }
        MenuChip(names[model.language], false, names.mapIndexed { i, name -> name to { model.language = i } }, R.drawable.ic_settings_languages)
    }
    model.sections.forEach { section ->
        val page = DesignPage(section.id)
        FilterChip(model.page == page, { model.page = page }, { Text(KeyCatalog.sectionName(ctx, section), maxLines = 1) })
    }
    val isOther = model.page.isOther
    MenuChip(if (isOther) KeyCatalog.pageName(ctx, model.page, model.sections) else stringResource(R.string.designer_pages), isOther,
        DesignPage.others.map { page -> KeyCatalog.pageName(ctx, page, model.sections) to { model.page = page } })
    val removed = Sections.standard.filter { standard -> model.sections.none { it.id == standard.id } }
    val add = stringResource(R.string.designer_section_add)
    if (removed.isEmpty()) FilterChip(false, onAdd, { Text(add) }, leadingIcon = { Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(18.dp)) })
    else MenuChip(add, false, removed.map { KeyCatalog.sectionName(ctx, it) to { onRestore(it) } } + (stringResource(R.string.designer_section_new) to onAdd), R.drawable.ic_plus)
}

@Composable
private fun MenuChip(name: String, selected: Boolean, choices: List<Pair<String, () -> Unit>>, icon: Int? = null) {
    var showMenu by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected, { showMenu = true }, { Text("$name ▾", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = icon?.let { { Icon(painterResource(it), null, Modifier.size(18.dp)) } })
        DropdownMenu(showMenu, { showMenu = false }) {
            choices.forEach { (choice, onClick) -> DropdownMenuItem({ Text(choice) }, { showMenu = false; onClick() }) }
        }
    }
}

@Composable
internal fun ClosePanelButton(onClick: () -> Unit) =
    IconButton(onClick) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.dialog_close)) }

@Composable
internal fun Panel(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
internal fun Line(name: Int, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(name), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        content()
    }
}
