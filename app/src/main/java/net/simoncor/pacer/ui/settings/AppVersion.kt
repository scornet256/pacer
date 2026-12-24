package net.simoncor.pacer.ui.settings

import android.content.Intent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.simoncor.pacer.BuildConfig
import net.simoncor.pacer.R
import net.simoncor.pacer.settings.Settings
import net.simoncor.pacer.tracking.Tracking
import net.simoncor.pacer.update.Reason
import net.simoncor.pacer.update.UpdateState
import net.simoncor.pacer.update.Updater

/** The installed version, whether a newer release exists, and links to it and to the source. */
@Composable
internal fun AppVersion(latest: Release?, checked: Boolean) {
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
