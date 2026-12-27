package net.simoncor.pacer.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.io.IOException
import kotlinx.coroutines.launch
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.settings.Server
import net.simoncor.pacer.sync.Backup
import net.simoncor.pacer.sync.ServerJob
import net.simoncor.pacer.sync.ServerLinking
import net.simoncor.pacer.sync.ServerSync
import net.simoncor.pacer.ui.EnterRecoveryCodeDialog
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.RecoveryCodeDialog
import net.simoncor.pacer.ui.common.TileButton
import net.simoncor.pacer.ui.mayUseLocalNetwork
import net.simoncor.pacer.ui.rememberLocalNetwork

/**
 * Google's scanner: it shows its own screen, so Pacer itself never needs the camera. It is a separate download, which only
 * the Play Store gets along with an app, so the first time it may have to be fetched here.
 */
private fun scanCode(context: Context, app: PacerApplication) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    val scanner = GmsBarcodeScanning.getClient(context, options)
    val modules = ModuleInstall.getClient(context)

    fun failed(error: Exception) {
        Log.w("Pacer", "The code scanner failed", error)
        Toast.makeText(context, R.string.server_no_scanner, Toast.LENGTH_LONG).show()
    }

    fun start() {
        // Who went on to something else while it was fetched does not get a camera in front of it.
        if ((context as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == false) return
        scanner.startScan()
            .addOnSuccessListener { ServerLinking.open(app, it.rawValue.orEmpty()) }
            .addOnFailureListener(::failed)
    }

    val listener = object : InstallStatusListener {
        override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
            when (update.installState) {
                InstallState.STATE_COMPLETED -> start()
                InstallState.STATE_FAILED, InstallState.STATE_CANCELED ->
                    failed(IOException("fetching it ended with error ${update.errorCode}"))
                else -> return
            }
            modules.unregisterListener(this)
        }
    }
    modules.installModules(ModuleInstallRequest.newBuilder().addApi(scanner).setListener(listener).build())
        .addOnSuccessListener {
            if (it.areModulesAlreadyInstalled()) {
                modules.unregisterListener(listener)
                start()
            } else {
                Toast.makeText(context, R.string.server_getting_scanner, Toast.LENGTH_LONG).show()
            }
        }
        .addOnFailureListener(::failed)
}

/** The Pacer server: pair with it, or see how the sync is doing. */
@Composable
internal fun ServerRows(busy: Boolean) {
    val context = LocalContext.current
    val app = context.applicationContext as PacerApplication
    val server = app.server.server.collectAsStateWithLifecycle(null).value
    val scan = rememberLocalNetwork { scanCode(context, app) }

    Text(server?.name ?: stringResource(R.string.server), style = MaterialTheme.typography.bodyLarge)
    if (server == null || server.refused) {
        Text(
            stringResource(if (server == null) R.string.server_hint else R.string.server_refused),
            style = MaterialTheme.typography.bodyMedium,
            color = if (server == null) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
        )
        TileButton(stringResource(R.string.server_scan), scan, primary = true)
        return
    }
    Paired(server, busy, app, scan)
}

@Composable
private fun Paired(server: Server, busy: Boolean, app: PacerApplication, onScan: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val waiting by app.runs.waitingCount.collectAsStateWithLifecycle(0)
    var local by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        local = mayUseLocalNetwork(context)
        onPauseOrDispose {}
    }
    var missing by remember { mutableStateOf<Int?>(null) }
    var disconnecting by remember { mutableStateOf(false) }
    var recovery by remember { mutableStateOf(false) }

    Column {
        Text(
            lastSync(server, waiting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!local) {
            Text(
                stringResource(R.string.server_local_network),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
                )
            }) { Text(stringResource(R.string.open_app_settings)) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TileButton(stringResource(R.string.server_sync_now), {
                Backup.sync(app)
            }, Modifier.weight(1f), enabled = !busy)
            TileButton(
                stringResource(R.string.server_restore),
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        try {
                            val count = ServerSync.missing(app).size
                            if (count > 0) {
                                missing = count
                            } else {
                                Toast.makeText(context, R.string.server_nothing_missing, Toast.LENGTH_LONG).show()
                            }
                        } catch (e: IOException) {
                            Log.w("Pacer", "Looking for runs to restore failed", e)
                            Toast.makeText(context, R.string.server_unreachable, Toast.LENGTH_LONG).show()
                        }
                    }
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TileButton(stringResource(R.string.server_login), onScan, Modifier.weight(1f))
            TileButton(
                stringResource(R.string.server_disconnect),
                enabled = !busy,
                danger = true,
                modifier = Modifier.weight(1f),
                onClick = { disconnecting = true },
            )
        }
        if (server.code == null) {
            Text(
                stringResource(R.string.server_no_key),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        TileButton(
            stringResource(if (server.code == null) R.string.recovery_enter else R.string.recovery_show),
            { recovery = true },
            Modifier.fillMaxWidth(),
            enabled = !busy,
        )
    }

    if (recovery && server.code != null) RecoveryCodeDialog(server.code) { recovery = false }
    if (recovery && server.code == null) {
        EnterRecoveryCodeDialog({ recovery = false }) { key ->
            try {
                ServerSync.recover(app, key)
            } catch (e: IOException) {
                Log.w("Pacer", "Checking a recovery code failed", e)
                null
            }
        }
    }

    missing?.let { count ->
        Confirm(
            title = pluralStringResource(R.plurals.server_restore_title, count, count),
            text = stringResource(R.string.server_restore_text),
            button = stringResource(R.string.server_restore),
            onDismiss = { missing = null },
        ) { Backup.restore(app) }
    }
    if (disconnecting) {
        Confirm(
            title = stringResource(R.string.server_disconnect_title, server.name),
            text = stringResource(R.string.server_disconnect_text),
            button = stringResource(R.string.server_disconnect),
            onDismiss = { disconnecting = false },
        ) {
            ServerJob.cancel(app)
            app.appScope.launch { ServerSync.disconnect(app) }
        }
    }
}

@Composable
internal fun Confirm(title: String, text: String, button: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(button) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.history_cancel)) } },
    )
}

@Composable
private fun lastSync(server: Server, waiting: Int): String {
    if (waiting > 0) return pluralStringResource(R.plurals.server_waiting, waiting, waiting)
    val at = server.lastSync ?: return stringResource(R.string.server_never)
    val format = LocalFormatter.current
    return stringResource(R.string.server_last_sync, format.shortDate(at), format.timeOfDay(at))
}
