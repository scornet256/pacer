package net.simoncor.pacer.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.RunSeries
import net.simoncor.pacer.domain.Sample

/**
 * A line over the run's time axis. Breaks show as shaded bands; [invert] puts low values at the
 * top, which is what you want for pace (faster is higher). Tapping or dragging sideways picks a time: [cursor], shared by
 * the graphs of a run. The grid has three or four lines at a multiple of one of the [steps].
 */
@Composable
fun MetricChart(
    title: String,
    samples: List<Sample>,
    breaks: List<LongRange>,
    start: Long,
    end: Long,
    steps: List<Double>,
    label: (Double) -> String,
    summary: String,
    cursor: () -> Long?,
    onCursor: (Long) -> Unit,
    invert: Boolean = false,
    minSpan: Double = 0.0,
) {
    val values = samples.mapNotNull { it.value }
    if (values.size < 2 || end <= start) return
    var low = values.min()
    var high = values.max()
    // A small range is not stretched over the whole height: a few metres of GPS noise should look flat.
    if (high - low < minSpan) {
        val middle = (high + low) / 2
        low = middle - minSpan / 2
        high = middle + minSpan / 2
    }
    val step = steps.firstOrNull { ceil(high / it) - floor(low / it) <= 3 } ?: ((high - low) / 3).coerceAtLeast(0.1)
    low = floor(low / step) * step
    high = (ceil(high / step) * step).coerceAtLeast(low + step)
    val lines = ((high - low) / step).roundToInt()

    val measurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val band = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
    val color = MaterialTheme.colorScheme.primary

    Column {
        Row {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Reading(samples, cursor, label, summary)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .pointerInput(start, end) {
                    detectTapGestures { onCursor(timeAt(it.x, start, end)) }
                }
                .pointerInput(start, end) {
                    detectHorizontalDragGestures { change, _ -> onCursor(timeAt(change.position.x, start, end)) }
                },
        ) {
            val bottom = size.height - 18.dp.toPx()
            val top = 6.dp.toPx()
            val left = LabelWidth.toPx()
            val width = size.width - left
            fun x(t: Long) = left + width * (t - start).toFloat() / (end - start)
            fun y(v: Double): Float {
                val f = ((v - low) / (high - low)).toFloat()
                return if (invert) top + (bottom - top) * f else bottom - (bottom - top) * f
            }

            breaks.forEach { r ->
                drawRect(band, Offset(x(r.first), top), Size(x(r.last) - x(r.first), bottom - top))
            }
            (0..lines).forEach { i ->
                val v = low + i * step
                val yy = y(v)
                drawLine(grid, Offset(left, yy), Offset(size.width, yy), strokeWidth = 1.dp.toPx())
                val text = measurer.measure(label(v), axisStyle)
                drawText(text, topLeft = Offset(0f, yy - text.size.height / 2f))
            }
            listOf(start, (start + end) / 2, end).forEachIndexed { i, t ->
                val text = measurer.measure(Formatter.clock(t - start), axisStyle)
                val xx = when (i) {
                    0 -> left
                    1 -> x(t) - text.size.width / 2f
                    else -> size.width - text.size.width
                }
                drawText(text, topLeft = Offset(xx, bottom + 2.dp.toPx()))
            }

            val path = Path()
            var drawing = false
            samples.forEach { s ->
                val v = s.value
                if (v == null) {
                    drawing = false
                } else if (!drawing) {
                    path.moveTo(x(s.time), y(v))
                    drawing = true
                } else {
                    path.lineTo(x(s.time), y(v))
                }
            }
            drawPath(
                path,
                color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            cursor()?.let { t ->
                drawLine(axisStyle.color, Offset(x(t), top), Offset(x(t), bottom), strokeWidth = 1.5.dp.toPx())
                RunSeries.valueAt(samples, t)?.let { drawCircle(color, 5.dp.toPx(), Offset(x(t), y(it))) }
            }
        }
    }
}

/** The value at the cursor, or [summary] while there is none. Apart, so only this changes while dragging. */
@Composable
private fun Reading(samples: List<Sample>, cursor: () -> Long?, label: (Double) -> String, summary: String) {
    val text = cursor()?.let { t -> RunSeries.valueAt(samples, t)?.let(label) ?: "–" } ?: summary
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private val LabelWidth = 44.dp

private fun PointerInputScope.timeAt(x: Float, start: Long, end: Long): Long {
    val left = LabelWidth.toPx()
    val part = ((x - left) / (size.width - left)).coerceIn(0f, 1f)
    return start + (part.toDouble() * (end - start)).toLong()
}
