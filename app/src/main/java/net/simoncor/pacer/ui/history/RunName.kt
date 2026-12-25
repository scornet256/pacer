package net.simoncor.pacer.ui.history

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.data.RunEntity
import net.simoncor.pacer.data.RunRepository

/** What the user calls [run]; null for a run without a name. Changes along when it is renamed. */
@Composable
fun runName(run: RunEntity): String? {
    val app = LocalContext.current.applicationContext as PacerApplication
    val name by remember(run.id) { app.runs.name(run.id) }.collectAsStateWithLifecycle(run.name)
    return name
}

/** The [name] of a run, or else its schedule, with a button to change it. */
@Composable
fun RunTitle(run: RunEntity, name: String?) {
    val usual = run.schedule ?: stringResource(R.string.schedule_free)
    var renaming by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            name ?: usual,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f, fill = false),
        )
        IconButton(onClick = { renaming = true }) {
            Icon(
                Icons.Rounded.Edit,
                contentDescription = stringResource(R.string.run_rename),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (renaming) {
        val app = LocalContext.current.applicationContext as PacerApplication
        RenameDialog(name.orEmpty(), usual, onDismiss = { renaming = false }) { new ->
            renaming = false
            app.appScope.launch {
                app.runs.rename(run.id, new)
                app.syncRuns()
            }
        }
    }
}

@Composable
private fun RenameDialog(name: String, usual: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(name, TextRange(0, name.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.run_rename)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.text.length <= RunRepository.MAX_NAME) text = it },
                singleLine = true,
                placeholder = { Text(usual) },
                supportingText = { Text(stringResource(R.string.run_rename_hint, usual)) },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onSave(text.text) }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.text) }) { Text(stringResource(R.string.schedule_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.history_cancel)) }
        },
    )
}
