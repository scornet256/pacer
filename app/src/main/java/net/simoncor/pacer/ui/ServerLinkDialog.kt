package net.simoncor.pacer.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.sync.ServerLinking

private const val DIGITS = 6

/** From Android 17 on, an address inside the home network needs a permission of its own. */
fun mayUseLocalNetwork(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
    context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

/**
 * Runs an action after asking for the local network, when that is needed. It also runs after a no: a server that is
 * reached over the internet works without.
 */
@Composable
fun rememberLocalNetwork(action: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val current by rememberUpdatedState(action)
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { current() }
    return {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN || mayUseLocalNetwork(context)) {
            current()
        } else {
            request.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }
}

/** Asks for the digits that the website shows after its QR code was scanned. */
@Composable
fun ServerLinkDialog() {
    val app = LocalContext.current.applicationContext as PacerApplication
    val incoming by ServerLinking.incoming.collectAsStateWithLifecycle()
    val open = rememberLocalNetwork {
        ServerLinking.incoming.value?.let { ServerLinking.open(app, it) }
        ServerLinking.incoming.value = null
    }
    LaunchedEffect(incoming) { if (incoming != null) open() }

    val connecting by ServerLinking.connecting.collectAsStateWithLifecycle()
    if (connecting) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.server_connecting))
                }
            },
        )
    }

    val ask = ServerLinking.ask.collectAsStateWithLifecycle().value ?: return
    var warned by remember(ask.scan.ticket) { mutableStateOf(false) }
    if (ask.scan.move && !warned) {
        MoveWarning(ask.scan.browser) { warned = true }
        return
    }
    var code by remember(ask.scan.ticket, ask.mistakes) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val server = ask.scan.server
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                when {
                    ask.scan.isLogin -> stringResource(R.string.server_login_title)
                    ask.scan.move -> stringResource(R.string.server_move_title)
                    else -> stringResource(R.string.server_pair_title, server)
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    when {
                        ask.scan.isLogin -> stringResource(R.string.server_login_text, ask.scan.browser, server)
                        else -> stringResource(R.string.server_pair_text)
                    },
                )
                if (!ask.scan.isLogin && !ask.link.encrypted) {
                    Text(stringResource(R.string.server_http), color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { typed ->
                        code = typed.filter { it in '0'..'9' }.take(DIGITS)
                        if (code.length == DIGITS) ServerLinking.type(app, code)
                    },
                    // Not disabled: that would put the keyboard away.
                    readOnly = ask.busy,
                    singleLine = true,
                    isError = ask.mistakes > 0,
                    label = { Text(stringResource(R.string.server_code)) },
                    supportingText = if (ask.mistakes > 0) {
                        { Text(stringResource(R.string.server_wrong_code)) }
                    } else {
                        null
                    },
                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                        textAlign = TextAlign.Center,
                        letterSpacing = 6.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = ServerLinking::cancel) { Text(stringResource(R.string.history_cancel)) }
        },
    )
}

/** What it means to go to another profile, before the digits are asked for. */
@Composable
private fun MoveWarning(browser: String, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.server_move_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(stringResource(R.string.server_move_text, browser))
                listOf(
                    R.string.server_move_runs,
                    R.string.server_move_old,
                    R.string.server_move_access,
                ).forEach { point ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•")
                        Text(stringResource(point))
                    }
                }
                Text(stringResource(R.string.server_move_instead))
            }
        },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.server_move_continue)) } },
        dismissButton = {
            TextButton(onClick = ServerLinking::cancel) { Text(stringResource(R.string.history_cancel)) }
        },
    )
}
