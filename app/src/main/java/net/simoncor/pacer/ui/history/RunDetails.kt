package net.simoncor.pacer.ui.history

import net.simoncor.pacer.data.RunDetail
import net.simoncor.pacer.data.RunEntity
import net.simoncor.pacer.domain.RunSeries
import net.simoncor.pacer.domain.Sample
import net.simoncor.pacer.domain.Segment
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.Split
import net.simoncor.pacer.domain.Splits
import net.simoncor.pacer.domain.Steps
import net.simoncor.pacer.domain.TrackPoint

/** Everything the run detail screen shows, worked out once per run and unit, away from the main thread. */
data class RunDetails(
    val run: RunEntity,
    val segments: List<Segment>,
    val track: List<TrackPoint>,
    val route: Route,
    /** Null without a route. */
    val outline: Outline?,
    val unitM: Double,
    val steps: Int?,
    val splits: List<Split>,
    /** Walks and stops, for the shaded bands in the graphs. */
    val breaks: List<LongRange>,
    val pace: List<Sample>,
    val speed: List<Sample>,
    val cadence: List<Sample>,
    val altitude: List<Sample>,
    /** Average cadence while running. */
    val runningCadence: Double?,
    /** Between the lowest and the highest point. */
    val altitudeRangeM: Double,
) {
    companion object {
        fun of(detail: RunDetail, unitM: Double): RunDetails {
            val points = detail.points
            val segments = detail.segments
            val running = segments.filter { it.type == SegmentType.RUN }.map { it.index }.toSet()
            val altitude = RunSeries.downsample(RunSeries.altitude(points))
            val heights = altitude.mapNotNull { it.value }
            return RunDetails(
                run = detail.run,
                segments = segments,
                track = points,
                route = Route.of(points, segments),
                outline = Outline.of(points),
                unitM = unitM,
                steps = Steps.total(points),
                splits = Splits.of(points, segments, unitM),
                breaks = segments.filter { it.type != SegmentType.RUN }.map { it.startTime..it.endTime },
                pace = RunSeries.downsample(RunSeries.pace(points, segments, unitM)),
                speed = RunSeries.downsample(RunSeries.speed(points, unitM)),
                cadence = RunSeries.downsample(RunSeries.cadence(points)),
                altitude = altitude,
                runningCadence = points.filter { it.segmentIndex in running }.mapNotNull { it.cadenceSpm }
                    .takeIf { it.isNotEmpty() }?.average(),
                altitudeRangeM = if (heights.isEmpty()) 0.0 else heights.max() - heights.min(),
            )
        }
    }
}
