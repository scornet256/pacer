package net.simoncor.pacer.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.domain.Weather
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.common.DataTile
import net.simoncor.pacer.ui.common.DataTitle
import net.simoncor.pacer.ui.common.HelpColor
import net.simoncor.pacer.ui.common.HelpLine
import net.simoncor.pacer.ui.common.HelpText
import net.simoncor.pacer.ui.common.Tag
import net.simoncor.pacer.ui.common.Tile
import net.simoncor.pacer.ui.common.TileFocus
import net.simoncor.pacer.ui.common.TileGap
import net.simoncor.pacer.ui.common.TileIconButton
import net.simoncor.pacer.ui.common.currentLocale
import net.simoncor.pacer.ui.common.tileFrame
import net.simoncor.pacer.ui.theme.LocalAccents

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

    TileFocus(RUN_TILE) {
        val d = detail
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(TileGap)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(TileGap),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .tileFrame(MAP_TILE)
                    .padding(2.dp)
                    .clip(MaterialTheme.shapes.small),
            ) {
                if (d != null) RouteMap(d.route, mark, Modifier.fillMaxSize())
                // Part of the map header, so it scrolls away instead of covering the stats.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(8.dp),
                ) {
                    TileIconButton(R.drawable.ic_line_back, stringResource(R.string.back), onBack)
                    RouteTitle()
                }
            }
            if (d != null) DetailBody(d, weather, mark, { cursor }, { cursor = it })
        }
    }
}

/** Floats on the map, so that the map can fill its tile. */
@Composable
private fun RouteTitle() {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .background(colors.surfaceContainer, MaterialTheme.shapes.small)
            .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.small)
            .padding(start = 14.dp),
    ) {
        DataTitle(stringResource(R.string.section_route)) {
            HelpLine(colors.primary, stringResource(R.string.legend_running))
            HelpLine(walkColor, stringResource(R.string.legend_walking), dashed = true)
            HelpColor(colors.tertiary, stringResource(R.string.legend_start))
            HelpColor(colors.error, stringResource(R.string.legend_finish))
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

    Tile(RUN_TILE) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            RunTitle(run, name)
            Row {
                CountryFlag(country)
                Text(
                    format.fullDate(run.startTime).replaceFirstChar { it.titlecase(locale) },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    listOfNotNull(
                        "${format.timeOfDay(run.startTime)} – ${format.timeOfDay(run.endTime)}",
                        run.schedule.takeIf { name != null },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (run.isDemo) Tag(stringResource(R.string.demo_badge), LocalAccents.current.warning)
            }
            if (weather != null) WeatherLine(weather, format)
        }

        val steps = detail.steps
        StatGrid(
            listOf(
                Stat(stringResource(R.string.stat_distance), format.distance(run.totalDistanceM), big = true),
                Stat(stringResource(R.string.stat_time), Formatter.clock(run.durationMs), big = true),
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
    }

    Charts(detail, format, mark, cursor, onCursor)

    if (detail.segments.size > 1) {
        DataTile(stringResource(R.string.section_intervals)) {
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
                                    walkColor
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
        DataTile(stringResource(R.string.section_splits)) {
            val fastest = splits.minOf { it.durationMs * unitM / it.distanceM }
            splits.forEach { SplitRow(it, format, unitM, fastest) }
        }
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

    val drift = altitudeRange >= FLAT_M && !run.barometer
    DataTile(
        stringResource(R.string.section_graphs),
        help = {
            HelpText(stringResource(R.string.graph_breaks_hint))
            if (drift) HelpText(stringResource(R.string.elevation_gps_note))
        },
    ) {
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
                steps = listOf(5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0),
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
                steps = listOf(0.5, 1.0, 2.0, 5.0, 10.0),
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
                steps = listOf(5.0, 10.0, 20.0, 25.0, 50.0, 100.0),
                label = { "%.0f".format(it) },
                summary = detail.runningCadence?.let { "%.0f spm".format(it) }.orEmpty(),
                cursor = cursor,
                onCursor = onCursor,
            )
        }
        // Flat runs (a few metres of GPS/baro noise) get no elevation graph.
        if (altitudeRange >= FLAT_M) {
            MetricChart(
                title = stringResource(R.string.graph_elevation),
                samples = detail.altitude,
                breaks = breaks,
                start = run.startTime,
                end = run.endTime,
                steps = heightSteps(format),
                label = { format.height(it) },
                summary = format.height(altitudeRange),
                minSpan = ELEVATION_MIN_SPAN_M,
                cursor = cursor,
                onCursor = onCursor,
            )
        }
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

private data class Stat(val label: String, val value: String, val big: Boolean = false)

@Composable
private fun StatGrid(stats: List<Stat>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        stats.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { stat ->
                    Column(
                        Modifier
                            .weight(1f)
                            .background(MaterialTheme.colorScheme.background, MaterialTheme.shapes.small)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        Text(
                            stat.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stat.value,
                            style = if (stat.big) {
                                MaterialTheme.typography.headlineLarge
                            } else {
                                MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                            },
                        )
                    }
                }
            }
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
                .height(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(format.pace(split.distanceM, split.durationMs), fontWeight = FontWeight.Medium)
    }
}

private const val RUN_TILE = "run"
private const val MAP_TILE = "map"

// The elevation graph shows at least this much height, so flat runs look flat.
private const val FLAT_M = 3.0

/** In metres, but round in what is shown. */
private fun heightSteps(format: Formatter): List<Double> {
    val unit = if (format.units == Units.METRIC) 1.0 else 0.3048
    return listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0, 200.0, 500.0).map { it * unit }
}
private const val ELEVATION_MIN_SPAN_M = 30.0
