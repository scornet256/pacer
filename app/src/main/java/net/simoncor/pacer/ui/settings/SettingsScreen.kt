package net.simoncor.pacer.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.BuildConfig
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.health.HealthConnect
import net.simoncor.pacer.sensors.sensorReport
import net.simoncor.pacer.settings.AlarmMode
import net.simoncor.pacer.settings.ClockFormat
import net.simoncor.pacer.settings.Settings
import net.simoncor.pacer.settings.ThemeMode
import net.simoncor.pacer.stretch.StretchPager
import net.simoncor.pacer.sync.ExportBundle
import net.simoncor.pacer.sync.PacerJson
import net.simoncor.pacer.sync.RunDocument
import net.simoncor.pacer.sync.RunImport
import net.simoncor.pacer.tracking.DebugTrace
import net.simoncor.pacer.tracking.Tracking
import net.simoncor.pacer.ui.FloatingBarClearance
import net.simoncor.pacer.update.Reason
import net.simoncor.pacer.update.UpdateState
import net.simoncor.pacer.update.Updater

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as PacerApplication
    val scope = rememberCoroutineScope()
    val settings by app.settings.settings.collectAsStateWithLifecycle(Settings())
    val demoCount by app.runs.demoCount.collectAsStateWithLifecycle(0)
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
            if (uri != null) scope.launch { exportRuns(context, app, uri) }
        }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { importRuns(context, app, uri) }
    }
    // Number of debug logs on the phone; re-read on pull to refresh and after toggling.
    val debugLogs = remember(refreshes, settings.debugLog) { DebugTrace.list(DebugTrace.dir(context)).size }

    val healthPermissions = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted ->
        scope.launch { app.settings.setHealthConnect(granted.containsAll(HealthConnect.permissions)) }
    }

    if (showStretches) StretchSheet(onDismiss = { showStretches = false })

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
                .padding(horizontal = 20.dp)
                .padding(top = 24.dp, bottom = FloatingBarClearance),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.tab_settings), style = MaterialTheme.typography.headlineMedium)

            SettingsCard(stringResource(R.string.settings_appearance)) {
                Choice(
                    options = ThemeMode.entries,
                    selected = settings.theme,
                    label = {
                        stringResource(
                            when (it) {
                                ThemeMode.SYSTEM -> R.string.theme_system
                                ThemeMode.LIGHT -> R.string.theme_light
                                ThemeMode.DARK -> R.string.theme_dark
                            },
                        )
                    },
                    onSelect = { scope.launch { app.settings.setTheme(it) } },
                )
            }

            SettingsCard(stringResource(R.string.settings_units)) {
                Choice(
                    options = Units.entries,
                    selected = settings.units,
                    label = {
                        stringResource(if (it == Units.METRIC) R.string.units_metric else R.string.units_imperial)
                    },
                    onSelect = { scope.launch { app.settings.setUnits(it) } },
                )
                Text(
                    stringResource(R.string.settings_speed_display),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Choice(
                    options = SpeedDisplay.entries,
                    selected = settings.speedDisplay,
                    label = {
                        stringResource(if (it == SpeedDisplay.PACE) R.string.speed_pace else R.string.speed_speed)
                    },
                    onSelect = { scope.launch { app.settings.setSpeedDisplay(it) } },
                )
                Text(
                    stringResource(R.string.settings_clock),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Choice(
                    options = ClockFormat.entries,
                    selected = settings.clock,
                    label = {
                        stringResource(
                            when (it) {
                                ClockFormat.SYSTEM -> R.string.theme_system
                                ClockFormat.H24 -> R.string.clock_24h
                                ClockFormat.H12 -> R.string.clock_12h
                            },
                        )
                    },
                    onSelect = { scope.launch { app.settings.setClock(it) } },
                )
            }

            SettingsCard(stringResource(R.string.settings_running)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.auto_breaks), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.auto_breaks_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Switch(
                        checked = settings.autoBreaks,
                        onCheckedChange = { scope.launch { app.settings.setAutoBreaks(it) } },
                    )
                }
                Column {
                    Text(stringResource(R.string.stretch_tips), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.stretch_tips_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { showStretches = true }) { Text(stringResource(R.string.stretch_preview)) }
                Text(
                    stringResource(R.string.settings_alarms),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Choice(
                    options = AlarmMode.entries,
                    selected = settings.alarms,
                    label = {
                        stringResource(
                            when (it) {
                                AlarmMode.BOTH -> R.string.alarms_both
                                AlarmMode.SOUND -> R.string.alarms_sound
                                AlarmMode.VIBRATION -> R.string.alarms_vibration
                            },
                        )
                    },
                    onSelect = { scope.launch { app.settings.setAlarms(it) } },
                )
            }

            SettingsCard(stringResource(R.string.settings_permissions)) {
                PermissionRows(refreshes)
            }

            SettingsCard(stringResource(R.string.sensors_title)) {
                SensorRows(sensors)
            }

            SettingsCard(stringResource(R.string.settings_backup)) {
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
                        checked = settings.healthConnect,
                        onCheckedChange = { on ->
                            when {
                                !on -> scope.launch { app.settings.setHealthConnect(false) }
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
                Text(
                    stringResource(R.string.backup_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { exporter.launch("pacer-runs-${LocalDate.now()}.json") }) {
                        Text(stringResource(R.string.backup_export))
                    }
                    // Mail and chat apps often save attachments without the JSON type.
                    FilledTonalButton(onClick = { importer.launch(arrayOf("application/json", "*/*")) }) {
                        Text(stringResource(R.string.backup_import))
                    }
                }
            }

            SettingsCard(stringResource(R.string.settings_debug)) {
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
                FilledTonalButton(enabled = debugLogs > 0, onClick = { scope.launch { shareDebugLog(context) } }) {
                    Text(stringResource(R.string.debug_share))
                }
            }

            SettingsCard(stringResource(R.string.settings_demo)) {
                Text(
                    if (demoCount > 0) {
                        pluralStringResource(R.plurals.demo_present, demoCount, demoCount)
                    } else {
                        stringResource(R.string.demo_absent)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            if (demoCount > 0) app.runs.deleteDemoRuns() else app.addDemoRuns()
                        }
                    },
                ) {
                    Text(stringResource(if (demoCount > 0) R.string.demo_remove else R.string.demo_add))
                }
            }

            SettingsCard(stringResource(R.string.settings_app_version)) {
                AppVersion(latest, checked)
            }
        }
    }
}

private suspend fun importRuns(context: Context, app: PacerApplication, uri: Uri) {
    val plan = withContext(Dispatchers.IO) {
        runCatching {
            val json = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            val documents = json?.let { RunImport.read(it) } ?: return@runCatching null
            RunImport.plan(documents, app.runs.uuids()).also { plan -> plan.runs.forEach { app.runs.save(it) } }
        }.getOrNull()
    }
    val res = context.resources
    val message = if (plan == null) {
        context.getString(R.string.import_not_pacer)
    } else {
        listOfNotNull(
            res.getQuantityString(R.plurals.import_done, plan.runs.size, plan.runs.size),
            plan.duplicates.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.import_duplicates, it, it) },
            plan.invalid.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.import_invalid, it, it) },
        ).joinToString(" · ")
    }
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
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

private suspend fun exportRuns(context: Context, app: PacerApplication, uri: Uri) {
    val count = runCatching {
        withContext(Dispatchers.IO) {
            val runs = app.runs.allDetails().map { RunDocument.from(it) }
            val bundle = ExportBundle(
                exportedAt = Instant.now().toString(),
                deviceId = app.settings.deviceId(),
                appVersion = BuildConfig.VERSION_NAME,
                runs = runs,
            )
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(PacerJson.encodeToString(bundle).toByteArray())
            } ?: error("no output stream")
            runs.size
        }
    }.getOrNull()
    val message = if (count != null) {
        context.resources.getQuantityString(R.plurals.backup_done, count, count)
    } else {
        context.getString(R.string.backup_failed)
    }
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StretchSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        StretchPager(pagePadding = 24.dp, modifier = Modifier.padding(bottom = 16.dp))
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun <T> Choice(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) {
                Text(label(option))
            }
        }
    }
}

/** The installed version, whether a newer release exists, and links to it and to the source. */
@Composable
private fun AppVersion(latest: Release?, checked: Boolean) {
    val context = LocalContext.current
    val current = "v" + BuildConfig.VERSION_NAME
    val release = latest
    val level = release?.let { updateLevel(it.version, BuildConfig.VERSION_NAME) }
    fun open(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))

    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    when {
        !checked -> StatusRow(
            icon = Icons.Rounded.Refresh,
            ok = false,
            name = current,
            status = stringResource(R.string.update_checking),
        )
        // Offline or server down: say so quietly, like a missing sensor.
        release == null -> StatusRow(
            icon = Icons.Rounded.RemoveCircleOutline,
            ok = false,
            name = current,
            status = stringResource(R.string.update_unknown),
        )
        level == UpdateLevel.CURRENT -> StatusRow(
            icon = Icons.Rounded.CheckCircle,
            ok = true,
            name = current,
            status = stringResource(R.string.update_none),
            color = if (dark) SoftGreenDark else SoftGreenLight,
        )
        else -> StatusRow(
            icon = Icons.Rounded.Warning,
            ok = false,
            name = current,
            status = stringResource(R.string.update_available, release.tag),
            onClick = { open(release.url) },
            color = if (level == UpdateLevel.MAJOR) {
                MaterialTheme.colorScheme.error
            } else if (dark) {
                OrangeDark
            } else {
                OrangeLight
            },
        )
    }
    val apk = release?.apk
    if (release != null && apk != null && level != null && level != UpdateLevel.CURRENT) {
        UpdateButton(release, apk)
    }
    LinkButton(stringResource(R.string.source_code)) { open(REPO_URL) }
}

/** Downloads and installs [release] in the app; Android asks to confirm, and refuses an APK with another key. */
@Composable
private fun UpdateButton(release: Release, apk: Asset) {
    val context = LocalContext.current
    val state by Updater.state.collectAsStateWithLifecycle()
    val running by Tracking.live.collectAsStateWithLifecycle()
    var askedToAllow by rememberSaveable { mutableStateOf(false) }
    if (running != null) {
        UpdateHint(stringResource(R.string.update_after_run))
        return
    }
    when (val current = state) {
        is UpdateState.Downloading -> {
            LinearProgressIndicator(progress = { current.progress }, modifier = Modifier.fillMaxWidth())
            UpdateHint(stringResource(R.string.update_downloading, (current.progress * 100).toInt()))
        }
        UpdateState.Installing -> UpdateHint(stringResource(R.string.update_installing))
        else -> {
            FilledTonalButton(onClick = {
                if (Updater.canInstall(context)) {
                    askedToAllow = false
                    Updater.start(context, apk.url, apk.size)
                } else {
                    askedToAllow = true
                    context.startActivity(
                        Intent(
                            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            "package:${context.packageName}".toUri(),
                        ),
                    )
                }
            }) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.update_install, release.tag))
            }
            when {
                askedToAllow -> UpdateHint(stringResource(R.string.update_allow))
                current is UpdateState.Failed -> UpdateHint(
                    stringResource(
                        if (current.reason == Reason.DOWNLOAD) {
                            R.string.update_download_failed
                        } else {
                            R.string.update_install_failed
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun UpdateHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LinkButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 0.dp)) {
        Text(text)
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
    }
}

private val SoftGreenDark = Color(0xFF81C784)
private val SoftGreenLight = Color(0xFF388E3C)
private val OrangeDark = Color(0xFFFFB74D)
private val OrangeLight = Color(0xFFEF6C00)
