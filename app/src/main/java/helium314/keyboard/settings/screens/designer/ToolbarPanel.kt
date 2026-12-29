// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.designer.KeyAction
import helium314.keyboard.latin.designer.ToolbarButton
import helium314.keyboard.latin.designer.ToolbarDesign
import helium314.keyboard.latin.utils.ToolbarKey

/** what the picked toolbar button is for */
enum class ToolbarPick { ADD, CHANGE, HELD }

/** everything about the selected button of the toolbar, like the panel for keys */
@Composable
fun ToolbarPanel(
    buttons: List<ToolbarButton>,
    at: Int,
    /** whether there is a difference between buttons that are always visible and others */
    canPin: Boolean,
    /** if holding a button is used for something else */
    canChangeHeld: Boolean,
    onPick: (ToolbarPick) -> Unit,
    onChange: (List<ToolbarButton>, Int?) -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val button = buttons[at]
    fun change(new: ToolbarButton) = onChange(buttons.toMutableList().apply { set(at, new) }, at)
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ToolbarDesign.name(ctx, button.key), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FilledTonalButton({ onPick(ToolbarPick.CHANGE) }) { Text(stringResource(R.string.designer_toolbar_change)) }
            ClosePanelButton(onClose)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.designer_move), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            listOf(Triple(at > 0, "left", at - 1), Triple(at < buttons.lastIndex, "right", at + 2)).forEach { (enabled, icon, gap) ->
                val description = stringResource(if (icon == "left") R.string.designer_move_left else R.string.designer_move_right)
                IconButton({ ToolbarDesign.move(buttons, at, gap).let { onChange(it.first, it.second) } },
                    Modifier.semantics { contentDescription = description }, enabled) {
                    KeyContent(KeyAction(icon), false, LocalContentColor.current, 24.dp)
                }
            }
        }
        if (canChangeHeld) Line(R.string.designer_long_press) {
            TextButton({ onPick(ToolbarPick.HELD) }) { Text(ToolbarDesign.heldName(ctx, button), maxLines = 1) }
            if (button.held != null) IconButton({ change(button.copy(held = null)) }) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.designer_long_press_remove, ToolbarDesign.heldName(ctx, button)), Modifier.size(18.dp))
            }
        }
        if (canPin) Line(R.string.designer_toolbar_pinned) { Switch(button.isPinned, { change(button.copy(isPinned = it)) }) }
        TextButton({ onChange(buttons - button, null) }) {
            Text(stringResource(R.string.designer_toolbar_remove), color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Choose a button for the toolbar. [onNothing] is null if there has to be one. */
@Composable
fun ToolbarPicker(title: String, keys: List<ToolbarKey>, onDismissRequest: () -> Unit, onNothing: (() -> Unit)?, onPicked: (ToolbarKey) -> Unit) {
    val ctx = LocalContext.current
    BackHandler { onDismissRequest() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismissRequest) { Icon(painterResource(R.drawable.ic_close), stringResource(android.R.string.cancel)) }
                Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            LazyVerticalGrid(
                GridCells.Adaptive(160.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (onNothing != null) item { Choice(null, stringResource(R.string.designer_toolbar_held_nothing)) { onDismissRequest(); onNothing() } }
                items(keys) { key -> Choice(key, ToolbarDesign.name(ctx, key)) { onDismissRequest(); onPicked(key) } }
            }
        }
    }
}

@Composable
private fun Choice(key: ToolbarKey?, name: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Surface(Modifier.fillMaxWidth().clip(shape).clickable(onClick = onClick), shape, MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(24.dp), Alignment.Center) { if (key != null) ToolbarIcon(key, 22.dp, MaterialTheme.colorScheme.onSurface) }
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
