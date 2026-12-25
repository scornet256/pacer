package net.simoncor.pacer.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.Sky
import net.simoncor.pacer.domain.Weather

/** ⛅ Partly cloudy · 8 °C · wind 14 km/h, and an arrow that goes where the wind goes. */
@Composable
internal fun WeatherLine(weather: Weather, format: Formatter) {
    val sky = stringResource(
        when (weather.sky) {
            Sky.CLEAR -> R.string.sky_clear
            Sky.MOSTLY_CLEAR -> R.string.sky_mostly_clear
            Sky.PARTLY_CLOUDY -> R.string.sky_partly_cloudy
            Sky.OVERCAST -> R.string.sky_overcast
            Sky.FOG -> R.string.sky_fog
            Sky.DRIZZLE -> R.string.sky_drizzle
            Sky.RAIN -> R.string.sky_rain
            Sky.SNOW -> R.string.sky_snow
            Sky.SHOWERS -> R.string.sky_showers
            Sky.THUNDERSTORM -> R.string.sky_thunderstorm
        },
    )
    val style = MaterialTheme.typography.bodyMedium
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    FlowRow {
        Text("${weather.emoji} $sky · ${format.temperature(weather.tempC)} · ", style = style, color = color)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(R.string.weather_wind, format.wind(weather.windKmh)), style = style, color = color)
            Icon(
                Icons.Rounded.ArrowUpward,
                contentDescription = null,
                tint = color,
                modifier = Modifier
                    .size(16.dp)
                    .rotate(weather.arrow),
            )
        }
    }
}

/** Where the weather comes from; its licence asks for this. */
@Composable
internal fun WeatherSource() {
    val before = stringResource(R.string.weather_by)
    Text(
        buildAnnotatedString {
            append(before)
            append(" ")
            withLink(LinkAnnotation.Url("https://open-meteo.com/")) { append("Open-Meteo.com") }
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
