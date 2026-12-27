package net.simoncor.pacer.ui

import android.content.ClipData
import android.content.ClipDescription
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.seal.ProfileKey
import net.simoncor.pacer.tracking.Tracking
import net.simoncor.pacer.ui.theme.JetBrainsMono

/** Shows a code that this phone just made, until the user says to have it. Not during a run. */
@Composable
fun NewRecoveryCode() {
    val app = LocalContext.current.applicationContext as PacerApplication
    val server by app.server.server.collectAsStateWithLifecycle(null)
    val live by Tracking.live.collectAsStateWithLifecycle()
    val code = server?.takeIf { it.codeIsNew }?.code
    if (code != null && live == null) RecoveryCodeDialog(code) { app.appScope.launch { app.server.setCodeSeen() } }
}

/** Shows the recovery [code] of the profile. */
@Composable
fun RecoveryCodeDialog(code: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.recovery_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.recovery_text))
                Text(
                    // Four groups and three, so that no group is cut in two.
                    code.split('-').chunked(4).joinToString("\n") { it.joinToString(" ") },
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.background)
                        .padding(vertical = 14.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.recovery_done)) } },
        dismissButton = {
            TextButton(onClick = {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(secret(code)))
                    copied = true
                }
            }) { Text(stringResource(if (copied) R.string.recovery_copied else R.string.recovery_copy)) }
        },
    )
}

/** Android does not show what it is on the screen then. */
private fun secret(code: String) = ClipData.newPlainText("Pacer", code).apply {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    }
}

/** Asks for the recovery code. [onCode] tells whether it is the one of this profile, null when nobody could say. */
@Composable
fun EnterRecoveryCodeDialog(onDismiss: () -> Unit, onCode: suspend (ProfileKey) -> Boolean?) {
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.recovery_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.recovery_enter_text))
                OutlinedTextField(
                    value = typed,
                    onValueChange = {
                        typed = it
                        problem = null
                    },
                    readOnly = busy,
                    isError = problem != null,
                    supportingText = problem?.let { { Text(stringResource(it)) } },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMono),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && typed.isNotBlank(), onClick = {
                val key = ProfileKey.of(typed)
                if (key == null) {
                    problem = R.string.recovery_typo
                    return@TextButton
                }
                busy = true
                scope.launch {
                    when (onCode(key)) {
                        true -> onDismiss()
                        false -> problem = R.string.recovery_other
                        null -> problem = R.string.server_unreachable
                    }
                    busy = false
                }
            }) { Text(stringResource(R.string.recovery_use)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.history_cancel)) } },
    )
}
