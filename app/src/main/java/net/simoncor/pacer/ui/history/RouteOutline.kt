package net.simoncor.pacer.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.domain.TrackPoint

/** The shape of a route without a map, fitted in a square of 1 by 1. */
class Outline private constructor(
    private val west: Double,
    private val north: Double,
    private val squeeze: Double,
    private val size: Double,
    private val shift: Offset,
    track: List<LatLon>,
) {
    val line: List<Offset> = track.map(::place)

    fun place(at: LatLon) = Offset(
        ((at.lon - west) * squeeze / size).toFloat(),
        ((north - at.lat) / size).toFloat(),
    ) + shift

    companion object {
        private const val MAX_POINTS = 300

        /** Null with nothing to draw. */
        fun of(points: List<TrackPoint>): Outline? = ofRoute(points.map { it.position })

        fun ofRoute(points: List<LatLon>): Outline? {
            if (points.size < 2) return null
            val west = points.minOf { it.lon }
            val north = points.maxOf { it.lat }
            // A degree of longitude is shorter the further you are from the equator.
            val squeeze = cos(Math.toRadians(north))
            val width = (points.maxOf { it.lon } - west) * squeeze
            val height = north - points.minOf { it.lat }
            val size = maxOf(width, height)
            if (size <= 0.0) return null
            val shift = Offset(((1 - width / size) / 2).toFloat(), ((1 - height / size) / 2).toFloat())
            val step = (points.size / MAX_POINTS).coerceAtLeast(1)
            val track = (points.indices step step).map { points[it] } + points.last()
            return Outline(west, north, squeeze, size, shift, track)
        }
    }
}

/** The route as a small picture in a list. */
@Composable
fun RouteSketch(outline: Outline, color: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.padding(2.dp).drawWithCache {
            val path = outline.path(size)
            val stroke = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            onDrawBehind { drawPath(path, color, style = stroke) }
        },
    )
}

private fun Outline.path(size: Size) = Path().also { path ->
    line.forEachIndexed { i, p ->
        val x = p.x * size.width
        val y = p.y * size.height
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
}

/** [mark] is a place on the route to point out. */
@Composable
fun RouteOutline(outline: Outline, mark: () -> LatLon?, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.onSurface
    val ring = MaterialTheme.colorScheme.surfaceContainer
    Canvas(modifier.padding(6.dp)) {
        val path = outline.path(size)
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        mark()?.let {
            val at = outline.place(it)
            val center = Offset(at.x * size.width, at.y * size.height)
            drawCircle(ring, 7.dp.toPx(), center)
            drawCircle(dot, 5.dp.toPx(), center)
        }
    }
}
