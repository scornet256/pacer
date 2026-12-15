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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import net.simoncor.pacer.R

/** One thing a run depends on, and whether this phone has it set up. */
private data class Check(@param:StringRes val label: Int, val ok: Boolean, @param:StringRes val fix: Int)

private fun granted(context: Context, permission: String) =
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private fun checks(context: Context): List<Check> {
    val power = context.getSystemService(PowerManager::class.java)
    val activity = context.getSystemService(ActivityManager::class.java)
    // Unrestricted battery use: not optimized and not restricted in the background.
    val battery = power.isIgnoringBatteryOptimizations(context.packageName) && !activity.isBackgroundRestricted
    return listOfNotNull(
        Check(
            R.string.check_location,
            granted(context, Manifest.permission.ACCESS_FINE_LOCATION),
            R.string.check_location_fix,
        ),
        Check(
            R.string.check_activity,
            granted(context, Manifest.permission.ACTIVITY_RECOGNITION),
            R.string.check_activity_fix,
        ),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Check(
                R.string.check_notifications,
                granted(context, Manifest.permission.POST_NOTIFICATIONS),
                R.string.check_notifications_fix,
            )
        } else {
            null
        },
        Check(R.string.check_battery, battery, R.string.check_battery_fix),
    )
}

/** Whether the phone is set up for long runs with the screen off; each problem links to the app's settings. */
@Composable
fun ReadinessChecks() {
    val context = LocalContext.current
    // Re-check when coming back from the system settings.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    val list = remember(resumes) { checks(context) }
    val openSettings = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
        )
    }
    Column {
        list.forEach { check ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (check.ok) Modifier else Modifier.clickable(onClick = openSettings))
                    .padding(vertical = 8.dp),
            ) {
                Icon(
                    imageVector = if (check.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (check.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(check.label))
                    Text(
                        stringResource(if (check.ok) R.string.check_ok else check.fix),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (check.ok) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
                if (!check.ok) {
                    Icon(
                        Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = stringResource(R.string.open_app_settings),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
