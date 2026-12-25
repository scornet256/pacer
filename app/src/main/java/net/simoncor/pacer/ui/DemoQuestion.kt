package net.simoncor.pacer.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R

/** Asks once, in an app without runs, whether to start with demo runs. */
@Composable
fun DemoQuestion() {
    val app = LocalContext.current.applicationContext as PacerApplication
    val ask by remember {
        combine(app.settings.demoUnasked, app.runs.runs) { unasked, runs -> unasked && runs.isEmpty() }
    }.collectAsStateWithLifecycle(false)
    if (!ask) return

    fun answer(demo: Boolean) {
        app.appScope.launch {
            app.settings.setDemoAsked()
            if (demo) app.setDemoRuns(true)
        }
    }
    AlertDialog(
        onDismissRequest = { answer(false) },
        // Next to the dialog is easily touched by accident, and this is asked only once.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.demo_ask_title)) },
        text = { Text(stringResource(R.string.demo_ask_text)) },
        confirmButton = {
            TextButton(onClick = { answer(true) }) { Text(stringResource(R.string.demo_add)) }
        },
        dismissButton = {
            TextButton(onClick = { answer(false) }) { Text(stringResource(R.string.demo_ask_no)) }
        },
    )
}
