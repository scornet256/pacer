package net.simoncor.pacer.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.data.RunEntity
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.ui.FloatingBarClearance
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.common.EmptyState

// Built per call so a locale change while the app runs is picked up.
private fun dayFormat() = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.getDefault())

private fun monthFormat() = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())

fun RunEntity.title(): String =
    name ?: dayFormat().format(Instant.ofEpochMilli(startTime).atZone(ZoneId.systemDefault()))

@Composable
fun HistoryScreen(onOpenRun: (Long) -> Unit) {
    val app = LocalContext.current.applicationContext as PacerApplication
    val runs by app.runs.runs.collectAsStateWithLifecycle(emptyList())
    val format = LocalFormatter.current

    if (runs.isEmpty()) {
        EmptyState(
            icon = Icons.Rounded.History,
            title = stringResource(R.string.history_empty),
            hint = stringResource(R.string.history_empty_hint),
        )
        return
    }

    val byMonth = runs.groupBy {
        monthFormat().format(Instant.ofEpochMilli(it.startTime).atZone(ZoneId.systemDefault()))
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(top = 16.dp, bottom = FloatingBarClearance),
    ) {
        item {
            Text(
                stringResource(R.string.tab_history),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        byMonth.forEach { (month, monthRuns) ->
            item(key = "month-$month") {
                MonthHeader(month, monthRuns, format)
            }
            items(monthRuns, key = { it.id }) { run ->
                RunListItem(run, format, onClick = { onOpenRun(run.id) })
            }
        }
    }
}

@Composable
private fun MonthHeader(month: String, runs: List<RunEntity>, format: Formatter) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
    ) {
        Text(
            month.replaceFirstChar { it.titlecase(Locale.getDefault()) },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Text(
            format.distance(runs.sumOf { it.totalDistanceM }),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RunListItem(run: RunEntity, format: Formatter, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.DirectionsRun,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        },
        headlineContent = {
            Text(run.title().replaceFirstChar { it.titlecase(Locale.getDefault()) })
        },
        supportingContent = {
            Row {
                Text(
                    Formatter.clock(run.durationMs),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "  ·  ",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    format.distance(run.totalDistanceM),
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Medium,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        trailingContent = if (run.isDemo) {
            {
                Text(
                    stringResource(R.string.demo_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        } else {
            null
        },
    )
}
