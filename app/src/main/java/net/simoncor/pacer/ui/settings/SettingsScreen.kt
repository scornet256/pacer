package net.simoncor.pacer.ui.settings

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.health.HealthConnect
import net.simoncor.pacer.sensors.sensorReport
import net.simoncor.pacer.settings.Settings
import net.simoncor.pacer.stretch.StretchPager
import net.simoncor.pacer.sync.Backup
import net.simoncor.pacer.tracking.DebugTrace
import net.simoncor.pacer.ui.FloatingBarClearance
import net.simoncor.pacer.ui.common.Tile
import net.simoncor.pacer.ui.common.TileButton
import net.simoncor.pacer.ui.common.TileFocus
import net.simoncor.pacer.ui.common.TileGap

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as PacerApplication
    val scope = rememberCoroutineScope()
    val save: Save = { change -> scope.launch { app.settings.change() } }
    val settings by app.settings.settings.collectAsStateWithLifecycle(Settings())
    val demoCount by app.runs.demoCount.collectAsStateWithLifecycle(0)
    val demoBusy by app.demoBusy.collectAsStateWithLifecycle()
    // Pull to refresh re-runs the version check and re-reads permissions and sensors.
    var refreshes by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var latest by remember { mutableStateOf<Release?>(null) }
    var checked by remember { mutableStateOf(false) }
    LaunchedEffect(refreshes) {
        latest = latestRelease()
        checked = true
        refreshing = false
    }
    val sensors = remember(refreshes) { sensorReport(context) }
    var showStretches by rememberSaveable { mutableStateOf(false) }
    val exporter =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) Backup.export(app, uri)
        }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Backup.import(app, uri)
    }
    val backupBusy by Backup.busy.collectAsStateWithLifecycle()
    // Number of debug logs on the phone; re-read on pull to refresh and after toggling.
    val debugLogs = remember(refreshes, settings.debugLog) { DebugTrace.list(DebugTrace.dir(context)).size }

    // Access can be taken away in Health Connect itself; looked at again on every return to this screen.
    var healthGranted by remember { mutableStateOf(true) }
    LifecycleResumeEffect(settings.healthConnect, refreshes) {
        val check = scope.launch {
            healthGranted = !settings.healthConnect || runCatching { HealthConnect.granted(context) }.getOrDefault(true)
        }
        onPauseOrDispose { check.cancel() }
    }
    val healthPermissions = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted ->
        val all = granted.containsAll(HealthConnect.permissions)
        if (!all) Toast.makeText(context, R.string.health_connect_denied, Toast.LENGTH_LONG).show()
        healthGranted = all
        scope.launch {
            app.settings.setHealthConnect(all)
            if (all) app.shareRuns()
        }
    }

    if (showStretches) StretchSheet(onDismiss = { showStretches = false })

    TileFocus(stringResource(R.string.settings_appearance)) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                refreshes++
            },
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = TileGap)
                    .padding(top = TileGap, bottom = FloatingBarClearance),
                verticalArrangement = Arrangement.spacedBy(TileGap),
            ) {
                AppearanceCard(settings, save)

                UnitsCard(settings, save)

                RunningCard(settings, save, onShowStretches = { showStretches = true })

                Tile("sudo -l", stringResource(R.string.settings_permissions)) {
                    PermissionRows(refreshes)
                }

                Tile("sensors", stringResource(R.string.sensors_title)) {
                    SensorRows(sensors)
                }

                Tile("tar czf backup.tgz data.json", stringResource(R.string.settings_backup)) {
                    ServerRows(backupBusy)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    BackupRows(backupBusy)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        stringResource(R.string.backup_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TileButton(
                            stringResource(R.string.backup_export),
                            enabled = !backupBusy,
                            modifier = Modifier.weight(1f),
                            onClick = { exporter.launch("pacer-runs-${LocalDate.now()}.json") },
                        )
                        // Mail and chat apps often save attachments without the JSON type.
                        TileButton(
                            stringResource(R.string.backup_import),
                            enabled = !backupBusy,
                            modifier = Modifier.weight(1f),
                            onClick = { importer.launch(arrayOf("application/json", "*/*")) },
                        )
                    }
                }

                Tile("git push health", stringResource(R.string.settings_health)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.health_connect), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.health_connect_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Switch(
                            checked = settings.healthConnect && healthGranted,
                            onCheckedChange = { on ->
                                when {
                                    !on -> scope.launch {
                                        app.settings.setHealthConnect(false)
                                        app.runs.clearHealthPending()
                                    }
                                    !HealthConnect.available(context) -> Toast.makeText(
                                        context,
                                        R.string.health_connect_missing,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    else -> healthPermissions.launch(HealthConnect.permissions)
                                }
                            },
                        )
                    }
                    if (!healthGranted) {
                        Text(
                            stringResource(R.string.health_connect_revoked),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }

                Tile("journalctl -u pacer", stringResource(R.string.settings_debug)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.debug_log), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(R.string.debug_log_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Switch(
                            checked = settings.debugLog,
                            onCheckedChange = { scope.launch { app.settings.setDebugLog(it) } },
                        )
                    }
                    Text(
                        if (debugLogs > 0) {
                            pluralStringResource(R.plurals.debug_kept, debugLogs, debugLogs)
                        } else {
                            stringResource(R.string.debug_none)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TileButton(
                        stringResource(R.string.debug_share),
                        enabled = debugLogs > 0,
                        onClick = { scope.launch { shareDebugLog(context) } },
                    )
                }

                Tile("head /dev/urandom", stringResource(R.string.settings_demo)) {
                    Text(
                        if (demoCount > 0) {
                            pluralStringResource(R.plurals.demo_present, demoCount, demoCount)
                        } else {
                            stringResource(R.string.demo_absent)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TileButton(
                        stringResource(if (demoCount > 0) R.string.demo_remove else R.string.demo_add),
                        enabled = !demoBusy,
                        danger = demoCount > 0,
                        onClick = { app.setDemoRuns(present = demoCount == 0) },
                    )
                }

                Tile("pacer --version", stringResource(R.string.settings_about)) {
                    AppVersion(latest, checked)
                    Credits()
                }
            }
        }
    }
}

private suspend fun shareDebugLog(context: Context) {
    val uri = withContext(Dispatchers.IO) { runCatching { DebugTrace.share(context) }.getOrNull() } ?: return
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/gzip"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "Pacer debug log")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.debug_share_title)))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StretchSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        StretchPager(pagePadding = 24.dp, modifier = Modifier.padding(bottom = 16.dp))
    }
}
