// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.latin.R
import helium314.keyboard.latin.designer.ToolbarButton
import helium314.keyboard.latin.designer.ToolbarDesign
import helium314.keyboard.latin.utils.ToolbarKey

private val lineHeight = 42.dp
private val minButtonWidth = 40.dp

private fun buttonsPerLine(width: Dp) = (width / minButtonWidth).toInt().coerceAtLeast(4)

/** The buttons of the toolbar. All are shown, in several lines if necessary. Works like [DemoKeyboard]: tap selects, hold and drag moves. */
@Composable
fun DemoToolbar(
    buttons: List<ToolbarButton>,
    selected: Int?,
    /** mark those that are always visible */
    showPinned: Boolean,
    onSelect: (Int?) -> Unit,
    onMove: (from: Int, gap: Int) -> Unit,
    /** null: only a picture, without a button to add more */
    onAdd: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var dragged: Int? by remember { mutableStateOf(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    // the touch handling is not restarted when something changes
    val currentButtons by rememberUpdatedState(buttons)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnMove by rememberUpdatedState(onMove)
    val haptic = LocalHapticFeedback.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(4.dp)) {
            val perLine = buttonsPerLine(maxWidth)
            val width = maxWidth / perLine
            val (widthPx, linePx) = with(LocalDensity.current) { width.toPx() to lineHeight.toPx() }
            fun lineAt(y: Float) = (y / linePx).toInt().coerceIn(0, currentButtons.size / perLine)
            /** the button is put before the one with this index */
            fun gap(): Int = (lineAt(finger.y) * perLine + (finger.x / widthPx + 0.5f).toInt().coerceIn(0, perLine)).coerceAtMost(currentButtons.size)

            Box(Modifier.fillMaxWidth().height(lineHeight * (buttons.size / perLine + 1)).pointerInput(widthPx, linePx) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { start ->
                        val i = lineAt(start.y) * perLine + (start.x / widthPx).toInt().coerceIn(0, perLine - 1)
                        if (i in currentButtons.indices) {
                            finger = start
                            dragged = i
                            currentOnSelect(i)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onDrag = { change, amount -> if (dragged != null) { change.consume(); finger += amount } },
                    onDragEnd = { dragged?.let { currentOnMove(it, gap()) }; dragged = null },
                    onDragCancel = { dragged = null }
                )
            }) {
                fun place(i: Int) = Modifier.offset(width * (i % perLine), lineHeight * (i / perLine)).size(width, lineHeight)
                buttons.forEachIndexed { i, button ->
                    val name = ToolbarDesign.name(ctx, button.key)
                    val pinned = if (showPinned && button.isPinned) stringResource(R.string.designer_toolbar_pinned) else ""
                    val shape = RoundedCornerShape(8.dp)
                    val select = { onSelect(if (selected == i) null else i) }
                    Box(
                        place(i).padding(2.dp).clip(shape).clickable(onClick = select)
                            .clearAndSetSemantics {
                                contentDescription = name
                                stateDescription = pinned
                                this.selected = selected == i
                                onClick { select(); true }
                            }
                            .background(colors.surfaceBright)
                            .then(if (selected == i) Modifier.border(BorderStroke(2.5.dp, colors.primary), shape) else Modifier)
                            .alpha(if (dragged == i) 0.25f else 1f),
                        Alignment.Center
                    ) {
                        ToolbarIcon(button.key, 22.dp, colors.onSurface)
                        if (pinned.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(6.dp).background(colors.primary, CircleShape))
                    }
                }
                if (onAdd != null) Box(place(buttons.size).padding(2.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onAdd), Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_plus), stringResource(R.string.designer_toolbar_add), Modifier.size(20.dp), colors.primary)
                }
                dragged?.let { from ->
                    val gap = gap()
                    // at the end of a line, not at the start of the next, if that's where the finger is
                    val line = lineAt(finger.y)
                    Box(Modifier.offset(width * (gap - line * perLine) - 2.dp, lineHeight * line).size(4.dp, lineHeight).background(colors.tertiary, RoundedCornerShape(2.dp)))
                    val (x, y) = with(LocalDensity.current) { finger.x.toDp() to finger.y.toDp() }
                    Box(Modifier.offset(x - width / 2, y - lineHeight).size(width, lineHeight).shadow(8.dp, RoundedCornerShape(8.dp)).background(colors.surfaceBright), Alignment.Center) {
                        buttons.getOrNull(from)?.let { ToolbarIcon(it.key, 22.dp, colors.onSurface) }
                    }
                }
            }
        }
    }
}

@Composable
fun ToolbarIcon(key: ToolbarKey, size: Dp, color: Color) {
    val ctx = LocalContext.current
    val icon = remember(key) {
        // not all icon styles have all icons
        KeyboardIconsSet.instance.getNewDrawable(key.name, ctx)?.let { if (it.intrinsicWidth > 0) it.toBitmap().asImageBitmap() else null }
    }
    if (icon != null) Image(icon, null, Modifier.size(size), colorFilter = ColorFilter.tint(color))
    else Text(ToolbarDesign.name(ctx, key), color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
