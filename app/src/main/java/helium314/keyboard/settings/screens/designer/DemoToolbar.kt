// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.getEnabledToolbarKeys
import helium314.keyboard.latin.utils.getPinnedToolbarKeys
import helium314.keyboard.latin.utils.getStringResourceOrName
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.screens.prefChangeCount

/** the buttons of the toolbar in their order, as they are set now */
@Composable
fun DemoToolbar(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val change = prefChangeCount()
    val keys = remember(change) {
        val prefs = ctx.prefs()
        when (Settings.readToolbarMode(prefs)) {
            ToolbarMode.EXPANDABLE, ToolbarMode.TOOLBAR_KEYS -> getEnabledToolbarKeys(prefs)
            ToolbarMode.SUGGESTION_STRIP -> getPinnedToolbarKeys(prefs)
            ToolbarMode.HIDDEN -> emptyList()
        }
    }
    if (keys.isEmpty()) return
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).height(44.dp).padding(horizontal = 10.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            keys.forEach { key ->
                val icon = remember(key, change) {
                    KeyboardIconsSet.instance.getNewDrawable(key.name, ctx)?.let { if (it.intrinsicWidth > 0) it.toBitmap().asImageBitmap() else null }
                } ?: return@forEach
                Image(icon, key.name.lowercase().getStringResourceOrName("", ctx), Modifier.size(24.dp),
                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface))
            }
        }
    }
}
