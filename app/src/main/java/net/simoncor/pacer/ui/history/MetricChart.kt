package net.simoncor.pacer.ui.history

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.Sample

/**
 * A line over the run's time axis. Breaks show as shaded bands; [invert] puts low values at the
 * top, which is what you want for pace (faster is higher).
 */
@Composable
fun MetricChart(
    title: String,
    samples: List<Sample>,
    breaks: List<LongRange>,
    start: Long,
    end: Long,
    color: Color,
    label: (Double) -> String,
    summary: String,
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
    val pad = ((high - low) * 0.12).coerceAtLeast(0.5)
    low -= pad
    high += pad

    val measurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val band = WalkColor.copy(alpha = 0.14f)

    Column {
        Row {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(summary, style = MaterialTheme.typography.titleSmall, color = color)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp),
        ) {
            val labelWidth = 44.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            val top = 6.dp.toPx()
            val left = labelWidth
            val width = size.width - left
            fun x(t: Long) = left + width * (t - start).toFloat() / (end - start)
            fun y(v: Double): Float {
                val f = ((v - low) / (high - low)).toFloat()
                return if (invert) top + (bottom - top) * f else bottom - (bottom - top) * f
            }

            breaks.forEach { r ->
                drawRect(band, Offset(x(r.first), top), Size(x(r.last) - x(r.first), bottom - top))
            }
            // Three grid lines with values: top, middle, bottom.
            listOf(0f, 0.5f, 1f).forEach { f ->
                val yy = top + (bottom - top) * f
                drawLine(grid, Offset(left, yy), Offset(size.width, yy), strokeWidth = 1.dp.toPx())
                val v = if (invert) low + (high - low) * f else high - (high - low) * f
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
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
