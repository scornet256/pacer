package net.simoncor.pacer.ui.run

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.simoncor.pacer.R
import net.simoncor.pacer.sensors.SensorCheck
import net.simoncor.pacer.sensors.sensorReport
import net.simoncor.pacer.ui.FloatingBarClearance

@Composable
fun RunScreen() {
    val context = LocalContext.current
    val sensors = remember { sensorReport(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 24.dp, bottom = FloatingBarClearance),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.run_placeholder),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(24.dp))
        SensorCard(sensors)
        Spacer(Modifier.height(32.dp))
        // Tracking arrives in phase 1; the button is here to settle the layout.
        ExtendedFloatingActionButton(
            onClick = {},
            icon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
            text = { Text(stringResource(R.string.start_run)) },
        )
    }
}

@Composable
private fun SensorCard(sensors: List<SensorCheck>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text = stringResource(R.string.sensors_title), style = MaterialTheme.typography.titleMedium)
            sensors.forEach { sensor ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val icon = if (sensor.present) Icons.Rounded.CheckCircle else Icons.Rounded.RemoveCircleOutline
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = if (sensor.present) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(text = sensor.name, modifier = Modifier.weight(1f))
                    Text(
                        text = stringResource(if (sensor.present) R.string.sensor_present else R.string.sensor_missing),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
