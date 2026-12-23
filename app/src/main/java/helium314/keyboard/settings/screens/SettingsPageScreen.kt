// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens

import android.content.Context
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.profiles.Profiles
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.latin.utils.SubtypeLocaleUtils.displayName
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.previewDark
import helium314.keyboard.settings.Group
import helium314.keyboard.settings.Page
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.SettingsMap
import helium314.keyboard.settings.SettingsWithoutKey
import helium314.keyboard.settings.initPreview
import helium314.keyboard.settings.preferences.Preference
import kotlinx.coroutines.delay

/** Any page of [SettingsMap]. [show] is the key of a setting to scroll to and highlight. */
@Composable
fun SettingsPageScreen(page: Page, show: String?, onClickBack: () -> Unit) {
    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(page.title)) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding).padding(horizontal = 12.dp)) {
                SettingsPageContent(page, show)
            }
        }
    }
}

/** the settings of a page, to be used in a column that can be scrolled */
@Composable
fun SettingsPageContent(page: Page, show: String?) {
    val ctx = LocalContext.current
    val hasMore = page.more.any { group -> group.items.any { it.available(ctx) } }
    var showMore by rememberSaveable { mutableStateOf(show != null && SettingsMap.place(show)?.isMore == true) }
    val change = prefChangeCount()
    page.groups.forEach { SettingsGroup(it, show, change) }
    if (hasMore) {
        MoreOptions(showMore) { showMore = !showMore }
        AnimatedVisibility(showMore) {
            Column { page.more.forEach { SettingsGroup(it, show, change) } }
        }
    }
    Spacer(Modifier.height(24.dp))
}

/** changes with every changed setting: what depends on settings has to use it to be updated */
@Composable
fun prefChangeCount(): Int =
    (LocalContext.current.getActivity() as? SettingsActivity)?.prefChanged?.collectAsState()?.value ?: 0

@Composable
private fun SettingsGroup(group: Group, show: String?, change: Int) {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val items = remember(group, change) { group.items.filter { it.available(ctx) } }
    // change has to be used, or compose skips this group when a setting changes
    val visible = remember(group, change) { items.associateWith { it.firstUnmetNeed(prefs) == null } }
    AnimatedVisibility(visible.values.any { it }) {
        Column {
            Text(
                text = stringResource(group.title),
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 8.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    items.forEach { item ->
                        val setting = SettingsActivity.settingsContainer[item.key] ?: return@forEach
                        val belongsToOther = SettingsMap.place(item.key)?.let { SettingsMap.parentOnPage(it) } != null
                        AnimatedVisibility(visible[item] == true) {
                            Highlighted(item.key == show) {
                                Column(Modifier.padding(start = if (belongsToOther) 20.dp else 0.dp)) {
                                    setting.Preference()
                                    if (Profiles.all.size > 1 && isSharedByProfiles(item.key))
                                        Text(
                                            stringResource(R.string.profile_shared_setting),
                                            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** changing it changes it for all profiles */
private fun isSharedByProfiles(key: String) = Profiles.isGlobal(key) || key == SettingsWithoutKey.LOAD_GESTURE_LIB
        || key == SettingsWithoutKey.PROFILE_BUTTON

/** scrolls to the content and marks it for a moment */
@Composable
private fun Highlighted(highlight: Boolean, content: @Composable () -> Unit) {
    if (!highlight) {
        content()
        return
    }
    val requester = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val margin = with(LocalDensity.current) { 120.dp.toPx() } // or it may end up behind the navigation bar
    var done by rememberSaveable { mutableStateOf(false) }
    var marked by remember { mutableStateOf(false) }
    val color by animateColorAsState(if (marked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, tween(400))
    LaunchedEffect(Unit) {
        if (done) return@LaunchedEffect // e.g. coming back from another screen
        done = true
        delay(350) // the screen is still sliding in
        marked = true
        requester.bringIntoView(Rect(0f, -margin, size.width.toFloat(), size.height + margin))
        delay(1500)
        marked = false
    }
    Box(Modifier.onSizeChanged { size = it }.bringIntoViewRequester(requester).background(color)) { content() }
}

@Composable
private fun MoreOptions(open: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
    ) {
        Preference(
            name = stringResource(if (open) R.string.settings_fewer_options else R.string.settings_more_options),
            description = stringResource(R.string.settings_more_options_summary),
            onClick = onClick,
        ) { Icon(painterResource(R.drawable.ic_arrow_left), null, Modifier.rotate(if (open) 90f else -90f)) }
    }
}

/** A setting in the search results: it can be changed right there, and the line below tells where it lives. */
@Composable
fun SettingSearchResult(setting: Setting) {
    val change = prefChangeCount()
    val prefs = LocalContext.current.prefs()
    val place = SettingsMap.place(setting.key)
    val need = remember(setting, change) { place?.item?.firstUnmetNeed(prefs) }
    Column {
        setting.Preference()
        if (place != null) {
            val needed = need?.let { SettingsActivity.settingsContainer[it.key]?.title }
            Column(
                Modifier.fillMaxWidth()
                    .clickable { SettingsDestination.openSetting(need?.key ?: setting.key) }
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp)
            ) {
                if (needed != null)
                    Text(
                        stringResource(if (need.isSwitch) R.string.settings_needs_on else R.string.settings_needs_other, needed),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error
                    )
                Text(
                    "${stringResource(place.page.title)} › ${stringResource(place.group.title)}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary
                )
            }
        }
        HorizontalDivider()
    }
}

/** the settings that only lead to another screen */
fun createLinkSettings(context: Context) = listOf(
    Setting(context, SettingsWithoutKey.LANGUAGES, R.string.settings_languages, R.string.settings_languages_summary) { setting ->
        Preference(
            name = setting.title,
            description = SubtypeSettings.getEnabledSubtypes(true).joinToString(", ") { it.displayName() },
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Languages) }
        ) { NextScreenIcon() }
    },
    Setting(context, SettingsWithoutKey.DESIGNER, R.string.designer, R.string.designer_summary) {
        Preference(name = it.title, description = it.description,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Designer) }) { NextScreenIcon() }
    },
    Setting(context, SettingsWithoutKey.LAYOUTS, R.string.settings_screen_secondary_layouts, R.string.settings_layouts_summary) {
        Preference(name = it.title, description = it.description,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Page + SettingsMap.LAYOUTS) }) { NextScreenIcon() }
    },
    Setting(context, SettingsWithoutKey.DICTIONARIES, R.string.dictionary_settings_category, R.string.settings_dictionaries_summary) {
        Preference(name = it.title, description = it.description,
            onClick = { SettingsDestination.navigateTo(SettingsDestination.Dictionaries) }) { NextScreenIcon() }
    },
)

/** opens the page of the setting and shows it there */
fun SettingsDestination.openSetting(key: String) {
    val place = SettingsMap.place(key) ?: return
    val screen = if (place.page.id == SettingsMap.TOOLBAR) Designer else Page + place.page.id
    navigateTo(screen + "?show=" + Uri.encode(key))
}

@Preview
@Composable
private fun PreviewScreen() {
    initPreview(LocalContext.current)
    Theme(previewDark) {
        Surface {
            SettingsPageScreen(SettingsMap.page(SettingsMap.KEYS)!!, null) { }
        }
    }
}
