package net.simoncor.pacer.ui.settings

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import net.simoncor.pacer.R
import net.simoncor.pacer.sensors.SensorCheck

/**
 * One row of a settings table: icon, name, and a status on the right. A row with an [onClick] needs attention:
 * its status is shown in the error colour with a link icon. [color] overrides the colour of icons and status.
 */
@Composable
internal fun StatusRow(
    icon: ImageVector,
    ok: Boolean,
    name: String,
    status: String,
    onClick: (() -> Unit)? = null,
    color: Color? = null,
) {
    val attention = onClick != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = when {
                color != null -> color
                attention -> MaterialTheme.colorScheme.error
                ok -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outline
            },
        )
        Spacer(Modifier.size(12.dp))
        Text(name, modifier = Modifier.weight(1f))
        Text(
            status,
            color =
            color ?: if (attention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (attention) {
            Spacer(Modifier.size(8.dp))
            Icon(
                Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = color ?: MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** The sensors this phone has; missing ones are informational, nothing to fix. */
@Composable
fun SensorRows(sensors: List<SensorCheck>) {
    Column {
        sensors.sortedBy { it.name.lowercase() }.forEach {
            StatusRow(
                icon = if (it.present) Icons.Rounded.CheckCircle else Icons.Rounded.RemoveCircleOutline,
                ok = it.present,
                name = it.name,
                status = stringResource(if (it.present) R.string.sensor_present else R.string.sensor_missing),
            )
        }
    }
}

/** One thing a run depends on, and whether this phone has it set up. */
private data class Check(
    @param:StringRes val name: Int,
    val ok: Boolean,
    @param:StringRes val okText: Int = R.string.check_allowed,
    @param:StringRes val badText: Int = R.string.check_denied,
)

private fun granted(context: Context, permission: String) =
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun checks(context: Context): List<Check> {
    val power = context.getSystemService(PowerManager::class.java)
    val activity = context.getSystemService(ActivityManager::class.java)
    // Unrestricted battery use: not optimized and not restricted in the background.
    val battery = power.isIgnoringBatteryOptimizations(context.packageName) && !activity.isBackgroundRestricted
    return listOfNotNull(
        Check(R.string.check_location, granted(context, Manifest.permission.ACCESS_FINE_LOCATION)),
        Check(R.string.check_activity, granted(context, Manifest.permission.ACTIVITY_RECOGNITION)),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Check(R.string.check_notifications, granted(context, Manifest.permission.POST_NOTIFICATIONS))
        } else {
            null
        },
        Check(R.string.check_battery, battery, R.string.check_unrestricted, R.string.check_restricted),
    )
}

/** Whether the phone is set up for long runs with the screen off; each problem links to the app's settings. */
@Composable
fun PermissionRows(refreshes: Int = 0) {
    val context = LocalContext.current
    // Re-check when coming back from the system settings.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    val list = remember(resumes, refreshes) { checks(context) }
    val openSettings = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
        )
    }
    val names = list.associateWith { stringResource(it.name) }
    Column {
        list.sortedBy { names.getValue(it).lowercase() }.forEach { check ->
            StatusRow(
                icon = if (check.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                ok = check.ok,
                name = names.getValue(check),
                status = stringResource(if (check.ok) check.okText else check.badText),
                onClick = if (check.ok) null else openSettings,
            )
        }
        if (list.any { !it.ok }) {
            Text(
                stringResource(R.string.permissions_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        TextButton(
            onClick = openSettings,
            contentPadding = PaddingValues(horizontal = 0.dp),
            modifier = Modifier.padding(top = 4.dp),
        ) {
            Text(stringResource(R.string.open_app_settings))
            Spacer(Modifier.size(8.dp))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}
