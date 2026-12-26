package net.simoncor.pacer.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.data.RunEntity
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.RunSeries
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Split
import net.simoncor.pacer.domain.Weather
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.common.currentLocale

@Composable
fun RunDetailScreen(runId: Long, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PacerApplication
    val unitM = LocalFormatter.current.unitMeters
    val detail by produceState<RunDetails?>(null, runId, unitM) {
        val run = app.runs.detail(runId) ?: return@produceState
        value = withContext(Dispatchers.Default) { RunDetails.of(run, unitM) }
    }

    val weather by remember(runId) { app.runs.weather(runId) }.collectAsStateWithLifecycle(null)
    LaunchedEffect(runId) { app.addWeather() }

    // The moment picked in the graphs.
    var cursor by remember(runId) { mutableStateOf<Long?>(null) }
    val mark = remember(runId) {
        { cursor?.let { t -> detail?.let { RunSeries.pointAt(it.track, t)?.position } } }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val d = detail
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            ) {
                if (d != null) RouteMap(d.route, mark, Modifier.fillMaxSize())
                // Part of the map header, so it scrolls away instead of covering the stats.
                FilledTonalIconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(12.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            }
            if (d != null) DetailBody(d, weather, mark, { cursor }, { cursor = it })
        }
    }
}

@Composable
private fun DetailBody(
    detail: RunDetails,
    weather: Weather?,
    mark: () -> LatLon?,
    cursor: () -> Long?,
    onCursor: (Long) -> Unit,
) {
    val format = LocalFormatter.current
    val run = detail.run
    val locale = currentLocale()
    val name = runName(run)
    val country = runCountry(run)

    Column(
        modifier = Modifier
            .padding(20.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            RunTitle(run, name)
            Row {
                CountryFlag(country)
                Text(
                    format.fullDate(run.startTime).replaceFirstChar { it.titlecase(locale) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                listOfNotNull(
                    "${format.timeOfDay(run.startTime)} – ${format.timeOfDay(run.endTime)}",
                    run.schedule.takeIf { name != null },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (weather != null) WeatherLine(weather, format)
        }

        val steps = detail.steps
        StatGrid(
            listOf(
                Stat(stringResource(R.string.stat_distance), format.distance(run.totalDistanceM), Accent.TERTIARY),
                Stat(stringResource(R.string.stat_time), Formatter.clock(run.durationMs), Accent.PRIMARY),
                Stat(stringResource(R.string.stat_pace), format.pace(run.runDistanceM, run.movingTimeMs)),
                Stat(stringResource(R.string.stat_moving), Formatter.clock(run.movingTimeMs)),
                Stat(
                    stringResource(R.string.stat_breaks),
                    if (run.breakCount == 0) "0" else "${run.breakCount} · ${Formatter.clock(run.breakTimeMs)}",
                ),
                Stat(stringResource(R.string.stat_walked), format.distance(run.walkDistanceM)),
                Stat(stringResource(R.string.stat_steps), steps?.let { "%,d".format(it) } ?: "–"),
                Stat(
                    stringResource(R.string.stat_step_length),
                    steps?.takeIf { it > 0 }?.let { format.stepLength(run.totalDistanceM / it) } ?: "–",
                ),
            ),
        )

        Charts(detail, format, mark, cursor, onCursor)

        if (detail.segments.size > 1) {
            Section(stringResource(R.string.section_intervals)) {
                detail.segments.forEach { segment ->
                    val label = stringResource(
                        when (segment.type) {
                            SegmentType.RUN -> R.string.segment_run
                            SegmentType.WALK -> R.string.segment_walk
                            SegmentType.STAND -> R.string.segment_stand
                        },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (segment.type == SegmentType.RUN) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        WalkColor
                                    },
                                ),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(label, modifier = Modifier.width(56.dp), fontWeight = FontWeight.Medium)
                        Text(Formatter.clock(segment.durationMs), modifier = Modifier.width(64.dp))
                        Text(format.distance(segment.distanceM), modifier = Modifier.weight(1f))
                        Text(
                            format.pace(segment.distanceM, segment.durationMs),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        val unitM = detail.unitM
        val splits = detail.splits
        if (splits.isNotEmpty()) {
            Section(stringResource(R.string.section_splits)) {
                val fastest = splits.minOf { it.durationMs * unitM / it.distanceM }
                splits.forEach { SplitRow(it, format, unitM, fastest) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Charts(
    detail: RunDetails,
    format: Formatter,
    mark: () -> LatLon?,
    cursor: () -> Long?,
    onCursor: (Long) -> Unit,
) {
    val run = detail.run
    val breaks = detail.breaks
    val altitudeRange = detail.altitudeRangeM

    Section(stringResource(R.string.section_graphs)) {
        // The map is out of sight by the time the graphs are in view, so the route is here again.
        if (detail.outline != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RouteOutline(detail.outline, mark, Modifier.size(96.dp))
                Spacer(Modifier.width(16.dp))
                Moment(run, format, cursor)
            }
        }
        if (format.speedDisplay == SpeedDisplay.PACE) {
            MetricChart(
                title = stringResource(R.string.graph_pace),
                samples = detail.pace,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                color = MaterialTheme.colorScheme.primary,
                label = { Formatter.clock((it * 1000).toLong()) },
                summary = format.pace(run.runDistanceM, run.movingTimeMs),
                invert = true,
                cursor = cursor,
                onCursor = onCursor,
            )
        } else {
            MetricChart(
                title = stringResource(R.string.graph_speed),
                samples = detail.speed,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                color = MaterialTheme.colorScheme.primary,
                label = { "%.1f".format(it) },
                summary = format.pace(run.runDistanceM, run.movingTimeMs),
                cursor = cursor,
                onCursor = onCursor,
            )
        }
        if (detail.cadence.isNotEmpty()) {
            MetricChart(
                title = stringResource(R.string.graph_cadence),
                samples = detail.cadence,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                color = MaterialTheme.colorScheme.tertiary,
                label = { "%.0f".format(it) },
                summary = detail.runningCadence?.let { "%.0f spm".format(it) }.orEmpty(),
                cursor = cursor,
                onCursor = onCursor,
            )
        }
        // Flat runs (a few metres of GPS/baro noise) get no elevation graph.
        if (altitudeRange >= 3.0) {
            MetricChart(
                title = stringResource(R.string.graph_elevation),
                samples = detail.altitude,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                color = MaterialTheme.colorScheme.secondary,
                label = { format.height(it) },
                summary = format.height(altitudeRange),
                minSpan = ELEVATION_MIN_SPAN_M,
                cursor = cursor,
                onCursor = onCursor,
            )
            if (!run.barometer) {
                Text(
                    stringResource(R.string.elevation_gps_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            stringResource(R.string.graph_breaks_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** When the picked moment was, or how to pick one. */
@Composable
private fun Moment(run: RunEntity, format: Formatter, cursor: () -> Long?) {
    val at = cursor()
    if (at == null) {
        Text(
            stringResource(R.string.graph_cursor_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Column {
        Text(Formatter.clock(at - run.startTime), style = MaterialTheme.typography.titleLarge)
        Text(
            format.timeOfDay(at),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private enum class Accent { NONE, PRIMARY, TERTIARY }

private data class Stat(val label: String, val value: String, val accent: Accent = Accent.NONE)

@Composable
private fun StatGrid(stats: List<Stat>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        stats.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { stat ->
                    Card(
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                stat.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                stat.value,
                                style = MaterialTheme.typography.titleLarge,
                                color = when (stat.accent) {
                                    Accent.PRIMARY -> MaterialTheme.colorScheme.primary
                                    Accent.TERTIARY -> MaterialTheme.colorScheme.tertiary
                                    Accent.NONE -> Color.Unspecified
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SplitRow(split: Split, format: Formatter, unitM: Double, fastest: Double) {
    val perUnit = split.durationMs * unitM / split.distanceM
    // Bar length is speed relative to the fastest split, so small differences stay small.
    val fraction = (fastest / perUnit).toFloat().coerceIn(0.05f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (split.distanceM < unitM) "%.2f".format(split.distanceM / unitM) else split.number.toString(),
            modifier = Modifier.width(44.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            Modifier
                .weight(1f)
                .height(20.dp),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(format.pace(split.distanceM, split.durationMs), fontWeight = FontWeight.Medium)
    }
}

// The elevation graph shows at least this much height, so flat runs look flat.
private const val ELEVATION_MIN_SPAN_M = 30.0
