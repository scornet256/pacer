package net.simoncor.pacer.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.DateOrder
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.settings.AlarmMode
import net.simoncor.pacer.settings.ClockFormat
import net.simoncor.pacer.settings.Settings
import net.simoncor.pacer.settings.SettingsRepository
import net.simoncor.pacer.settings.ThemeMode
import net.simoncor.pacer.settings.phoneDateOrder

/** Runs a change to the settings. */
internal typealias Save = (suspend SettingsRepository.() -> Unit) -> Unit

/** Theme. */
@Composable
internal fun AppearanceCard(settings: Settings, save: Save) {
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
            onSelect = { save { setTheme(it) } },
        )
    }
}

/** Units, pace or speed, and the clock. */
@Composable
internal fun UnitsCard(settings: Settings, save: Save) {
    SettingsCard(stringResource(R.string.settings_units)) {
        Choice(
            options = Units.entries,
            selected = settings.units,
            label = {
                stringResource(if (it == Units.METRIC) R.string.units_metric else R.string.units_imperial)
            },
            onSelect = { save { setUnits(it) } },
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
            onSelect = { save { setSpeedDisplay(it) } },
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
            onSelect = { save { setClock(it) } },
        )
        Text(
            stringResource(R.string.settings_date),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Choice(
            options = DateOrder.entries,
            selected = settings.dateOrder ?: phoneDateOrder(),
            label = {
                stringResource(
                    when (it) {
                        DateOrder.DAY -> R.string.date_day
                        DateOrder.MONTH -> R.string.date_month
                        DateOrder.ISO -> R.string.date_iso
                    },
                )
            },
            onSelect = { save { setDateOrder(it) } },
        )
        Text(
            stringResource(R.string.settings_temperature),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Choice(
            options = listOf(false, true),
            selected = settings.fahrenheit,
            label = { stringResource(if (it) R.string.temperature_f else R.string.temperature_c) },
            onSelect = { save { setFahrenheit(it) } },
        )
    }
}

/** Breaks, stretches and alarms. */
@Composable
internal fun RunningCard(settings: Settings, save: Save, onShowStretches: () -> Unit) {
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
                onCheckedChange = { save { setAutoBreaks(it) } },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_weather), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.settings_weather_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(16.dp))
            Switch(
                checked = settings.weather,
                onCheckedChange = { save { setWeather(it) } },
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
        TextButton(onClick = onShowStretches) { Text(stringResource(R.string.stretch_preview)) }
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
            onSelect = { save { setAlarms(it) } },
        )
    }
}

@Composable
internal fun SettingsCard(title: String, content: @Composable () -> Unit) {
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
internal fun <T> Choice(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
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
