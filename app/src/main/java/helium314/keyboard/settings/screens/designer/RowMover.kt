// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.designer.Rows
import kotlin.math.roundToInt

/** The keyboard, but a finger moves whole rows. [onMove] gets the row and the gap it goes to, see LayoutDesign.moveRow */
@Composable
fun RowMover(rows: Rows, isLetters: Boolean, rowHeight: Dp, onMove: (Int, Int) -> Unit, modifier: Modifier = Modifier) {
    var dragged: Int? by remember { mutableStateOf(null) }
    var distance by remember { mutableFloatStateOf(0f) }
    var pressedAt by remember { mutableFloatStateOf(0f) }
    val currentRows by rememberUpdatedState(rows)
    val currentOnMove by rememberUpdatedState(onMove)
    val density = LocalDensity.current
    val rowPx = with(density) { rowHeight.toPx() }
    val topPx = with(density) { padding.toPx() }
    /** the gap nearest to the middle of the row, null if it would stay where it is */
    fun target(): Int? = dragged?.let { from ->
        (from + 0.5f + distance / rowPx).roundToInt().coerceIn(0, currentRows.size).takeIf { it != from && it != from + 1 }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        // a screen reader has the buttons for the whole row in the panel of a key
        Box(modifier.fillMaxWidth().clearAndSetSemantics { }.pointerInput(Unit) {
            // a drag starts only after some distance, a fast finger can be on another row by then
            awaitEachGesture { pressedAt = awaitFirstDown(requireUnconsumed = false).position.y }
        }.pointerInput(rowPx) {
            detectVerticalDragGestures(
                onDragStart = { start ->
                    dragged = ((pressedAt - topPx) / rowPx).toInt().coerceIn(currentRows.indices)
                    distance = start.y - pressedAt
                },
                onDragEnd = {
                    val from = dragged
                    val to = target()
                    dragged = null
                    if (from != null && to != null) currentOnMove(from, to)
                },
                onDragCancel = { dragged = null },
                onVerticalDrag = { change, amount -> change.consume(); distance += amount }
            )
        }) {
            Row {
                Column(Modifier.padding(vertical = padding)) {
                    rows.forEach { _ -> Box(Modifier.size(handleWidth, rowHeight), Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_drag_indicator), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                }
                Picture(rows, isLetters, rowHeight, Modifier.weight(1f))
            }
            target()?.let { gap ->
                Box(Modifier.offset(handleWidth, padding + rowHeight * gap - 2.dp).padding(end = handleWidth).fillMaxWidth().height(4.dp)
                    .background(MaterialTheme.colorScheme.tertiary, RoundedCornerShape(2.dp)))
            }
            dragged?.let { from ->
                val row = rows.getOrNull(from) ?: return@let
                // the row where it was
                Box(Modifier.offset(handleWidth, padding + rowHeight * from).padding(end = handleWidth).fillMaxWidth().height(rowHeight)
                    .alpha(0.6f).background(MaterialTheme.colorScheme.surfaceContainerHigh))
                Row(Modifier.offset(0.dp, rowHeight * from + with(density) { distance.toDp() })) {
                    Box(Modifier.width(handleWidth))
                    Picture(listOf(row), isLetters, rowHeight, Modifier.weight(1f).shadow(8.dp, RoundedCornerShape(12.dp))
                        .border(2.dp, MaterialTheme.colorScheme.tertiary, RoundedCornerShape(12.dp)))
                }
            }
        }
    }
}

/** same as in DemoKeyboard */
private val padding = 6.dp
private val handleWidth = 32.dp

@Composable
private fun Picture(rows: Rows, isLetters: Boolean, rowHeight: Dp, modifier: Modifier) = Box(modifier) {
    DemoKeyboard(rows, null, isLetters, showHints = false, maxRows = rows.size, rowHeight = rowHeight, onSelect = { }, onMove = { _, _ -> }, onDragging = { })
    // the keys below would take the touch
    Box(Modifier.matchParentSize().pointerInput(Unit) { })
}
