// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.getStringResourceOrName
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.dialogs.ThreeButtonAlertDialog

/** Choose one of [KeyboardTheme.STYLES], every style is shown with some keys. */
@Composable
fun KeyStylePreference(setting: Setting, onChanged: (String) -> Unit) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val selected = prefs.getString(setting.key, Defaults.PREF_THEME_STYLE)!!
    Preference(
        name = setting.title,
        description = selected.getStringResourceOrName("style_name_", ctx),
        onClick = { showDialog = true }
    )
    if (!showDialog) return
    var hasBorders by remember { mutableStateOf(prefs.getBoolean(Settings.PREF_THEME_KEY_BORDERS, Defaults.PREF_THEME_KEY_BORDERS)) }
    val colors = remember { KeyboardTheme.getColorsForCurrentTheme(ctx) }
    ThreeButtonAlertDialog(
        onDismissRequest = { showDialog = false },
        onConfirmed = { },
        confirmButtonText = null,
        title = { Text(setting.title) },
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                KeyboardTheme.STYLES.forEach { style ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(style == selected, role = Role.RadioButton) {
                            showDialog = false
                            if (style == selected) return@selectable
                            prefs.edit { putString(setting.key, style) }
                            onChanged(style)
                        },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(style == selected, null)
                        Text(style.getStringResourceOrName("style_name_", ctx), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        StyleSample(style, colors)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).toggleable(hasBorders, role = Role.Switch) {
                        hasBorders = it
                        prefs.edit { putBoolean(Settings.PREF_THEME_KEY_BORDERS, it) }
                        KeyboardSwitcher.getInstance().setThemeNeedsReload()
                    },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.key_borders), style = MaterialTheme.typography.bodyLarge)
                        if (!hasBorders)
                            Text(stringResource(R.string.key_style_needs_borders), style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(hasBorders, null)
                }
            }
        }
    )
}

/** some keys with borders, should look like the drawables used for the style */
@Composable
private fun StyleSample(style: String, colors: Colors) {
    fun color(type: ColorType) = Color(colors.get(type))
    val isHolo = style == KeyboardTheme.STYLE_HOLO
    val radius: Dp = when (style) {
        KeyboardTheme.STYLE_ROUNDED -> 8.dp
        KeyboardTheme.STYLE_PILL -> 50.dp
        KeyboardTheme.STYLE_SQUARE -> 0.dp
        KeyboardTheme.STYLE_OUTLINE -> 6.dp
        KeyboardTheme.STYLE_RAISED -> 5.dp
        KeyboardTheme.STYLE_HOLO -> 1.dp
        else -> 4.dp
    }
    val edge = when (style) {
        KeyboardTheme.STYLE_RAISED -> 3.dp
        KeyboardTheme.STYLE_SQUARE, KeyboardTheme.STYLE_OUTLINE, KeyboardTheme.STYLE_HOLO -> 0.dp
        else -> 1.dp
    }
    val isRoundIcon = style == KeyboardTheme.STYLE_ROUNDED || style == KeyboardTheme.STYLE_PILL || style == KeyboardTheme.STYLE_OUTLINE
    val shape = RoundedCornerShape(radius)

    @Composable
    fun Key(background: ColorType, content: @Composable () -> Unit) {
        val isLine = style == KeyboardTheme.STYLE_OUTLINE && background != ColorType.ACTION_KEY_BACKGROUND
        val face = if (isHolo && background == ColorType.ACTION_KEY_BACKGROUND) color(ColorType.FUNCTIONAL_KEY_BACKGROUND) else color(background)
        val modifier = when {
            isLine -> Modifier.border(1.dp, color(ColorType.KEY_TEXT).copy(alpha = if (background == ColorType.KEY_BACKGROUND) 0.33f else 0.7f), shape)
            edge == 0.dp -> Modifier.background(face, shape)
            else -> Modifier.background(Color(face.red * 0.6f, face.green * 0.6f, face.blue * 0.6f), shape).padding(bottom = edge).background(face, shape)
        }
        Box(Modifier.size(25.dp, 32.dp).then(modifier), contentAlignment = Alignment.Center) { content() }
    }

    val brush = color(ColorType.MAIN_BACKGROUND).let {
        if (isHolo) Brush.verticalGradient(listOf(it, Color(it.red * 0.75f, it.green * 0.75f, it.blue * 0.75f)))
        else Brush.verticalGradient(listOf(it, it))
    }
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(brush).padding(5.dp).clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        listOf("a", "b").forEach {
            Key(ColorType.KEY_BACKGROUND) {
                Text(it, color = color(ColorType.KEY_TEXT), fontSize = 15.sp, fontWeight = if (isHolo) FontWeight.Bold else null)
            }
        }
        Key(ColorType.FUNCTIONAL_KEY_BACKGROUND) {
            Icon(painterResource(if (isRoundIcon) R.drawable.sym_keyboard_shift_rounded else R.drawable.sym_keyboard_shift_lxx),
                null, Modifier.size(16.dp), color(ColorType.KEY_TEXT))
        }
        Key(ColorType.ACTION_KEY_BACKGROUND) {
            Icon(painterResource(if (isRoundIcon) R.drawable.sym_keyboard_return_rounded else R.drawable.sym_keyboard_return_lxx),
                null, Modifier.size(16.dp), if (isHolo) color(ColorType.KEY_TEXT) else color(ColorType.ACTION_KEY_ICON))
        }
    }
}
