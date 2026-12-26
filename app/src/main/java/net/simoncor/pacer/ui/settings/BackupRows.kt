package net.simoncor.pacer.ui.settings

import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.settings.AutoBackup
import net.simoncor.pacer.settings.Keep
import net.simoncor.pacer.sync.Backup
import net.simoncor.pacer.sync.FolderBackup
import net.simoncor.pacer.sync.PickedFolder
import net.simoncor.pacer.sync.text
import net.simoncor.pacer.ui.LocalFormatter

/** The automatic backup to a folder: on or off, where to, and how much of it stays. */
@Composable
internal fun BackupRows(busy: Boolean) {
    val context = LocalContext.current
    val app = context.applicationContext as PacerApplication
    val scope = rememberCoroutineScope()
    val state = app.backup.state.collectAsStateWithLifecycle(AutoBackup()).value
    // A folder that was picked while it holds a backup with runs this phone does not have.
    var found by remember { mutableStateOf<Pair<Uri, FolderBackup.Found>?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        FolderBackup.hold(app, uri)
        scope.launch {
            try {
                val there = FolderBackup.find(app, uri)
                if (there != null) {
                    found = uri to there
                } else {
                    FolderBackup.use(app, uri)
                    Backup.toFolder(app)
                }
            } catch (e: IOException) {
                Log.w("Pacer", "The picked folder does not work", e)
                Toast.makeText(context, R.string.auto_backup_no_folder, Toast.LENGTH_LONG).show()
            }
        }
    }
    LifecycleResumeEffect(state.folder) {
        val check = scope.launch { FolderBackup.check(app) }
        onPauseOrDispose { check.cancel() }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.auto_backup), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.auto_backup_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = state.folder != null,
            onCheckedChange = { on ->
                if (on) picker.launch(PickedFolder.start) else app.appScope.launch { FolderBackup.turnOff(app) }
            },
        )
    }
    if (state.folder != null) Details(state, state.folder, busy, app) { picker.launch(state.folder.toUri()) }

    found?.let { (folder, backup) ->
        Found(
            backup.runs,
            onDismiss = {
                found = null
                if (folder.toString() != state.folder) FolderBackup.release(app, folder)
            },
            onSkip = {
                found = null
                app.appScope.launch {
                    FolderBackup.use(app, folder)
                    Backup.toFolder(app)
                }
            },
            onImport = {
                found = null
                Backup.import(app, backup.file) {
                    FolderBackup.use(app, folder)
                    try {
                        FolderBackup.run(app)
                    } catch (e: IOException) {
                        // The import did work; the backup shows its own trouble.
                        Log.w("Pacer", "No backup after the import", e)
                    }
                }
            },
        )
    }
}

@Composable
private fun Details(state: AutoBackup, folder: String, busy: Boolean, app: PacerApplication, onPick: () -> Unit) {
    val scope = rememberCoroutineScope()
    val title by produceState("", folder) {
        value = withContext(Dispatchers.IO) { PickedFolder(app, folder.toUri()).title() }
    }
    // The choice that would remove files, and how many.
    var fewer by remember { mutableStateOf<Pair<Keep, Int>?>(null) }
    fun keep(value: Keep) = app.appScope.launch {
        app.backup.setKeep(value)
        Backup.toFolder(app)
    }

    Column {
        Text(
            stringResource(R.string.auto_backup_folder, title),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            lastBackup(state.lastAt),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.problem?.let {
            Text(
                stringResource(it.text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    Text(
        stringResource(R.string.auto_backup_keep),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Choice(
        options = Keep.entries,
        selected = state.keep,
        label = {
            when (it) {
                Keep.LATEST -> stringResource(R.string.auto_backup_latest)
                Keep.ALL -> stringResource(R.string.auto_backup_all)
                else -> it.count.toString()
            }
        },
        onSelect = { choice ->
            if (choice != state.keep && !busy) {
                scope.launch {
                    val count = try {
                        FolderBackup.outdated(app, choice)
                    } catch (e: IOException) {
                        Log.w("Pacer", "Looking in the backup folder failed", e)
                        0
                    }
                    if (count > 0) fewer = choice to count else keep(choice)
                }
            }
        },
    )
    Text(
        when (state.keep) {
            Keep.LATEST -> stringResource(R.string.auto_backup_latest_hint)
            Keep.ALL -> stringResource(R.string.auto_backup_all_hint)
            else -> stringResource(R.string.auto_backup_count_hint, state.keep.count ?: 0)
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalButton(enabled = !busy, modifier = Modifier.weight(1f), onClick = { Backup.toFolder(app) }) {
            Text(stringResource(R.string.auto_backup_now))
        }
        FilledTonalButton(enabled = !busy, modifier = Modifier.weight(1f), onClick = onPick) {
            Text(stringResource(R.string.auto_backup_change))
        }
    }

    fewer?.let { (choice, count) ->
        Confirm(
            title = pluralStringResource(R.plurals.auto_backup_fewer_title, count, count),
            text = stringResource(R.string.auto_backup_fewer_text),
            button = stringResource(R.string.auto_backup_fewer),
            onDismiss = { fewer = null },
        ) { keep(choice) }
    }
}

@Composable
private fun Found(runs: Int, onDismiss: () -> Unit, onSkip: () -> Unit, onImport: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.auto_backup_found_title)) },
        text = { Text(pluralStringResource(R.plurals.auto_backup_found_text, runs, runs)) },
        confirmButton = { TextButton(onClick = onImport) { Text(stringResource(R.string.auto_backup_found_import)) } },
        dismissButton = { TextButton(onClick = onSkip) { Text(stringResource(R.string.auto_backup_found_skip)) } },
    )
}

@Composable
private fun lastBackup(at: Long?): String {
    if (at == null) return stringResource(R.string.auto_backup_never)
    val format = LocalFormatter.current
    return stringResource(R.string.auto_backup_last, format.shortDate(at), format.timeOfDay(at))
}
