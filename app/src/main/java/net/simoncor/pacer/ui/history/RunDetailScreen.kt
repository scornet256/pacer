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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.data.RunDetail
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.RunSeries
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Split
import net.simoncor.pacer.domain.Splits
import net.simoncor.pacer.domain.Steps
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.common.currentLocale

@Composable
fun RunDetailScreen(runId: Long, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as PacerApplication
    val detail by produceState<RunDetail?>(null, runId) {
        value = app.runs.detail(app.runs.run(runId).filterNotNull().first())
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
                if (d != null) RouteMap(d.points, d.segments, Modifier.fillMaxSize())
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
            if (d != null) DetailBody(d)
        }
    }
}

@Composable
private fun DetailBody(detail: RunDetail) {
    val format = LocalFormatter.current
    val run = detail.run

    Column(
        modifier = Modifier
            .padding(20.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text(
                run.title().replaceFirstChar { it.titlecase(currentLocale()) },
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                listOfNotNull(
                    "${format.timeOfDay(run.startTime)} – ${format.timeOfDay(run.endTime)}",
                    run.schedule,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val steps = remember(detail) { Steps.total(detail.points) }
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

        Charts(detail, format)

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

        val unitM = if (format.units == Units.METRIC) 1000.0 else 1609.344
        val splits = Splits.of(detail.points, detail.segments, unitM)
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
private fun Charts(detail: RunDetail, format: Formatter) {
    val run = detail.run
    val unitM = if (format.units == Units.METRIC) 1000.0 else 1609.344
    val breaks = detail.segments.filter { it.type != SegmentType.RUN }.map { it.startTime..it.endTime }
    val points = detail.points
    val pace = remember(detail, unitM) { RunSeries.downsample(RunSeries.pace(points, detail.segments, unitM)) }
    val speed = remember(detail, unitM) { RunSeries.downsample(RunSeries.speed(points, unitM)) }
    val cadence = remember(detail) { RunSeries.downsample(RunSeries.cadence(points)) }
    val altitude = remember(detail) { RunSeries.downsample(RunSeries.altitude(points)) }
    val altitudeValues = altitude.mapNotNull { it.value }

    Section(stringResource(R.string.section_graphs)) {
        if (format.speedDisplay == SpeedDisplay.PACE) {
            MetricChart(
                title = stringResource(R.string.graph_pace),
                samples = pace,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                color = MaterialTheme.colorScheme.primary,
                label = { Formatter.clock((it * 1000).toLong()) },
                summary = format.pace(run.runDistanceM, run.movingTimeMs),
                invert = true,
            )
        } else {
            MetricChart(
                title = stringResource(R.string.graph_speed),
                samples = speed,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                color = MaterialTheme.colorScheme.primary,
                label = { "%.1f".format(it) },
                summary = format.pace(run.runDistanceM, run.movingTimeMs),
            )
        }
        if (cadence.any { it.value != null }) {
            val running = points.filter { p -> breaks.none { p.time in it } }.mapNotNull { it.cadenceSpm }
            MetricChart(
                title = stringResource(R.string.graph_cadence),
                samples = cadence,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                color = MaterialTheme.colorScheme.tertiary,
                label = { "%.0f".format(it) },
                summary = if (running.isEmpty()) "" else "%.0f spm".format(running.average()),
            )
        }
        // Flat runs (a few metres of GPS/baro noise) get no elevation graph.
        if (altitudeValues.size > 1 && altitudeValues.max() - altitudeValues.min() >= 3.0) {
            MetricChart(
                title = stringResource(R.string.graph_elevation),
                samples = altitude,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                color = MaterialTheme.colorScheme.secondary,
                label = { "%.0f m".format(it) },
                summary = "%.0f m".format(altitudeValues.max() - altitudeValues.min()),
                minSpan = ELEVATION_MIN_SPAN_M,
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
