package net.simoncor.pacer.ui.settings

import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import net.simoncor.pacer.R

private class Credit(val name: String, @param:StringRes val what: Int, val url: String)

/** The licences of the weather and the map data ask to be named; the others deserve it. */
private val credits = listOf(
    Credit("Open-Meteo", R.string.credits_weather, "https://open-meteo.com/"),
    Credit("OpenStreetMap", R.string.credits_map, "https://www.openstreetmap.org/copyright"),
    Credit("OpenFreeMap", R.string.credits_tiles, "https://openfreemap.org/"),
    Credit("MapLibre", R.string.credits_maplibre, "https://maplibre.org/"),
    Credit("Natural Earth", R.string.credits_borders, "https://www.naturalearthdata.com/"),
    Credit("Kotlin", R.string.credits_kotlin, "https://kotlinlang.org/"),
    Credit("Jetpack Compose", R.string.credits_compose, "https://developer.android.com/compose"),
)

/** The projects Pacer relies on, each with a link to its website. */
@Composable
internal fun Credits() {
    val context = LocalContext.current
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Column {
        Text(
            stringResource(R.string.credits_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        credits.forEach { credit ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) {
                        context.startActivity(Intent(Intent.ACTION_VIEW, credit.url.toUri()))
                    }
                    .padding(vertical = 8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(credit.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(credit.what),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
