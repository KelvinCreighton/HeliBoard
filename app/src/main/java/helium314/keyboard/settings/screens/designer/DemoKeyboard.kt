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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyType
import helium314.keyboard.latin.R
import helium314.keyboard.latin.designer.DesignKey
import helium314.keyboard.latin.designer.KeyAction
import helium314.keyboard.latin.designer.KeyCatalog
import helium314.keyboard.latin.designer.LayoutDesign
import helium314.keyboard.latin.designer.LayoutDesign.Drop
import helium314.keyboard.latin.designer.LayoutDesign.Position
import helium314.keyboard.latin.designer.Rows

/** The keyboard as it is designed. Tap selects a key, hold and drag moves it. */
@Composable
fun DemoKeyboard(
    rows: Rows,
    selected: Position?,
    isLetters: Boolean,
    /** whether the first held key is shown on the keys */
    showHints: Boolean,
    maxRows: Int,
    rowHeight: Dp,
    onSelect: (Position?) -> Unit,
    onMove: (Position, Drop) -> Unit,
    onDragging: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragged: Position? by remember { mutableStateOf(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    val currentRows by rememberUpdatedState(rows)
    // the touch handling below is not restarted when something changes, so it must not keep the old functions
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnDragging by rememberUpdatedState(onDragging)
    val haptic = LocalHapticFeedback.current
    // keyboards are never mirrored
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
                .padding(horizontal = 4.dp, vertical = 6.dp)
                .height(rowHeight * rows.size)
        ) {
            val width = maxWidth
            val density = LocalDensity.current
            val widthPx = with(density) { width.toPx() }
            val rowPx = with(density) { rowHeight.toPx() }
            fun drop(): Drop? = dragged?.let { LayoutDesign.dropAt(currentRows, it, finger.x / widthPx, finger.y / rowPx, maxRows) }
            val target = drop()

            Box(Modifier.fillMaxSize().pointerInput(widthPx, rowPx) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { start ->
                        val r = (start.y / rowPx).toInt()
                        val i = currentRows.getOrNull(r)?.let { row ->
                            LayoutDesign.places(row).indexOfFirst { start.x / widthPx in it.x..(it.x + it.width) }
                        } ?: -1
                        if (i >= 0) {
                            finger = start
                            dragged = Position(r, i)
                            currentOnSelect(Position(r, i))
                            currentOnDragging(true)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    },
                    onDrag = { change, amount ->
                        if (dragged != null) {
                            change.consume()
                            finger += amount
                        }
                    },
                    onDragEnd = {
                        val from = dragged
                        val to = drop()
                        dragged = null
                        currentOnDragging(false)
                        if (from != null && to != null) currentOnMove(from, to)
                    },
                    onDragCancel = { dragged = null; currentOnDragging(false) }
                )
            }) {
                rows.forEachIndexed { r, row ->
                    val places = LayoutDesign.places(row)
                    row.forEachIndexed { i, key ->
                        val position = Position(r, i)
                        KeyView(
                            key = key,
                            isLetters = isLetters,
                            showHints = showHints,
                            border = when {
                                target == Drop.Swap(position) -> MaterialTheme.colorScheme.tertiary
                                selected == position -> MaterialTheme.colorScheme.primary
                                else -> null
                            },
                            modifier = Modifier
                                .offset(width * places[i].x, rowHeight * r)
                                .size(width * places[i].width, rowHeight)
                                .alpha(if (dragged == position) 0.25f else 1f),
                            onClick = { onSelect(if (selected == position) null else position) },
                            isSelected = selected == position
                        )
                    }
                }
                // where the key goes
                val markColor = MaterialTheme.colorScheme.tertiary
                if (target is Drop.Before) {
                    val places = LayoutDesign.places(rows[target.at.row])
                    val x = places.getOrNull(target.at.index)?.x ?: places.last().let { it.x + it.width }
                    Box(Modifier.offset(width * x - 2.dp, rowHeight * target.at.row).size(4.dp, rowHeight).background(markColor, RoundedCornerShape(2.dp)))
                } else if (target is Drop.NewRow) {
                    Box(Modifier.offset(0.dp, rowHeight * target.row - 2.dp).fillMaxWidth().height(4.dp).background(markColor, RoundedCornerShape(2.dp)))
                }
                dragged?.let { from ->
                    val key = LayoutDesign.key(rows, from) ?: return@let
                    val keyWidth = width * LayoutDesign.places(rows[from.row])[from.index].width.coerceAtMost(0.3f)
                    val (x, y) = with(density) { finger.x.toDp() to finger.y.toDp() }
                    KeyView(key, isLetters, showHints, MaterialTheme.colorScheme.tertiary,
                        Modifier.offset(x - keyWidth / 2, y - rowHeight).size(keyWidth, rowHeight).shadow(8.dp, RoundedCornerShape(8.dp)))
                }
            }
        }
    }
}

@Composable
private fun KeyView(key: DesignKey, isLetters: Boolean, showHints: Boolean, border: Color?, modifier: Modifier, isSelected: Boolean = false, onClick: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(6.dp)
    val name = key.action?.let { KeyCatalog.name(ctx, it) } ?: stringResource(R.string.designer_gap)
    val (background, foreground) = when {
        key.isGap -> Color.Transparent to colors.outline
        key.action?.label == KeyLabel.ACTION || key.type == KeyType.ENTER_EDITING -> colors.primary to colors.onPrimary
        isFunctional(key) -> colors.surfaceDim to colors.onSurface
        else -> colors.surfaceBright to colors.onSurface
    }
    Box(modifier
        .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
        .clearAndSetSemantics {
            contentDescription = name
            selected = isSelected
            if (onClick != null) onClick { onClick(); true }
        }
        .padding(horizontal = 1.5.dp, vertical = 3.dp)
        .clip(shape)
        .background(background)
        .then(when {
            border != null -> Modifier.border(BorderStroke(2.5.dp, border), shape)
            key.isGap -> Modifier.border(BorderStroke(1.dp, colors.outlineVariant), shape)
            else -> Modifier
        }),
        contentAlignment = Alignment.Center
    ) {
        if (key.action == null) return@Box
        KeyContent(key.action, isLetters, foreground, 19.dp)
        // like on the keyboard, the functions of comma and so on are not shown, and none on the symbol pages
        val hint = key.popups.firstOrNull()?.let { KeyAction(it) }
        if (hint != null && showHints && !isFunctional(key))
            KeyContent(hint, isLetters, colors.onSurfaceVariant, 9.dp, Modifier.align(Alignment.TopEnd).padding(horizontal = 3.dp, vertical = 1.dp))
    }
}

private fun isFunctional(key: DesignKey) = when (key.type) {
    KeyType.FUNCTION, KeyType.MODIFIER, KeyType.SYSTEM_GUI, KeyType.LOCK -> true
    null -> key.action?.let { it.text == null && it.label != KeyLabel.SPACE && !it.label.startsWith(KeyLabel.CURRENCY) } == true
    else -> false
}

/** icon or text of a key. [size] is that of a single letter, it does not depend on the font size because keys don't get bigger */
@Composable
fun KeyContent(action: KeyAction, isLetters: Boolean, color: Color, size: Dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val iconName = remember(action) { KeyCatalog.iconName(action) }
    val icon = remember(iconName) {
        // not all icon styles have all icons
        iconName?.let { KeyboardIconsSet.instance.getNewDrawable(it, ctx) }?.let { if (it.intrinsicWidth > 0) it.toBitmap().asImageBitmap() else null }
    }
    if (icon != null) {
        Image(icon, null, modifier.size(size * 1.05f), colorFilter = ColorFilter.tint(color))
        return
    }
    val text = remember(action, isLetters) { if (iconName != null) KeyCatalog.name(ctx, action) else KeyCatalog.shownText(action, isLetters) }
    val length = text.codePointCount(0, text.length)
    val textSize = size * when {
        length <= 1 || text.length > 1 && Character.isSupplementaryCodePoint(text.codePointAt(0)) -> 1f
        length <= 3 -> 0.75f
        length <= 5 -> 0.6f
        else -> 0.52f
    }
    val fontSize = with(LocalDensity.current) { textSize.toSp() }
    Text(text, modifier, color = color, fontSize = fontSize, lineHeight = fontSize, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}
