// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.smartcorrect.SmartCorrect

/** Lists the user's own replacements (tjo -> tho), lets them remove one or add a new one. */
@Composable
fun ReplacementsDialog(onDismissRequest: () -> Unit) {
    var pairs by remember { mutableStateOf(SmartCorrect.replacements.all().sortedBy { it.first }) }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    val valid = from.isNotBlank() && to.isNotBlank() && !from.trim().contains(' ') && !from.trim().equals(to.trim(), true)
    ThreeButtonAlertDialog(
        onDismissRequest = onDismissRequest,
        onConfirmed = { },
        confirmButtonText = null,
        cancelButtonText = stringResource(R.string.dialog_close),
        title = { Text(stringResource(R.string.custom_replacements)) },
        content = {
            Column {
                if (pairs.isEmpty()) Text(stringResource(R.string.custom_replacements_empty), Modifier.padding(bottom = 12.dp))
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(pairs, key = { it.first }) { (f, t) ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("$f  →  $t", Modifier.weight(1f))
                            TextButton(onClick = {
                                SmartCorrect.replacements.remove(f)
                                pairs = SmartCorrect.replacements.all().sortedBy { it.first }
                            }) { Text(stringResource(R.string.remove)) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(from, { from = it }, Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.replacement_typed)) })
                    OutlinedTextField(to, { to = it }, Modifier.weight(1f), singleLine = true,
                        label = { Text(stringResource(R.string.replacement_becomes)) })
                }
                TextButton(enabled = valid, modifier = Modifier.align(Alignment.End), onClick = {
                    SmartCorrect.replacements.add(from.trim(), to.trim())
                    pairs = SmartCorrect.replacements.all().sortedBy { it.first }
                    from = ""; to = ""
                }) { Text(stringResource(R.string.add)) }
            }
        },
    )
}
