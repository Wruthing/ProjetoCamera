package br.com.projetocamera.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight

/** "?" of each screen (P4.6): one line of help, no navigation. */
@Composable
fun HelpButton(text: String, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val desc = stringResource(R.string.ui_help)
    IconButton(onClick = { open = true }, modifier = modifier.semantics { contentDescription = desc }) {
        Text("?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.ui_close)) } })
}

/** Marks the single primary action / highlight of a screen (P4.1); the emulator test counts them. */
val IsPrimaryAction = SemanticsPropertyKey<Boolean>("PrimaryAction")
var SemanticsPropertyReceiver.isPrimaryAction by IsPrimaryAction

fun Modifier.primaryAction(): Modifier = semantics { isPrimaryAction = true }
