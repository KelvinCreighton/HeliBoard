// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.screens.designer

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.designer.DesignVersion
import helium314.keyboard.latin.designer.ReadyMade

/** Earlier designs of a page or toolbar, each with a picture made by [preview] */
@Composable
fun VersionsScreen(versions: List<DesignVersion>, onDismissRequest: () -> Unit, onPicked: (DesignVersion) -> Unit,
                   preview: @Composable (DesignVersion) -> Unit) {
    val ctx = LocalContext.current
    PictureScreen(R.string.designer_versions, R.string.designer_versions_about, versions, { version ->
        val date = DateUtils.formatDateTime(ctx, version.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)
        ctx.getString(R.string.designer_versions_before, date) to null
    }, onDismissRequest, onPicked, preview)
}

/** Keyboards to start from, they are made by [ReadyMade] */
@Composable
fun ReadyMadeScreen(onDismissRequest: () -> Unit, onPicked: (ReadyMade) -> Unit, preview: @Composable (ReadyMade) -> Unit) {
    val ctx = LocalContext.current
    PictureScreen(R.string.designer_ready, R.string.designer_ready_about, ReadyMade.entries, { ctx.getString(it.title) to ctx.getString(it.about) },
        onDismissRequest, onPicked, preview)
}

/** [describe] gives the title and what is written below it */
@Composable
private fun <T> PictureScreen(title: Int, about: Int, choices: List<T>, describe: (T) -> Pair<String, String?>, onDismissRequest: () -> Unit,
                              onPicked: (T) -> Unit, preview: @Composable (T) -> Unit) {
    BackHandler { onDismissRequest() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismissRequest) { Icon(painterResource(R.drawable.ic_close), stringResource(android.R.string.cancel)) }
                Text(stringResource(title), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
            }
            LazyColumn(Modifier.widthIn(max = 720.dp), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(stringResource(about), Modifier.padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(choices) { choice ->
                    Panel {
                        val (name, detail) = remember(choice) { describe(choice) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(name, style = MaterialTheme.typography.titleSmall)
                                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            FilledTonalButton({ onPicked(choice) }) { Text(stringResource(R.string.designer_versions_use)) }
                        }
                        // only a picture: a tap anywhere on it is for the whole version, and its keys are not read out
                        Box(Modifier.clip(RoundedCornerShape(12.dp)).clearAndSetSemantics { }) {
                            preview(choice)
                            Box(Modifier.matchParentSize().clickable { onPicked(choice) })
                        }
                    }
                }
            }
        }
    }
}
