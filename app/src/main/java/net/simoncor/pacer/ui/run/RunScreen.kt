package net.simoncor.pacer.ui.run

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.cos
import kotlin.math.sin
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.Block
import net.simoncor.pacer.domain.BlockType
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.tracking.Finished
import net.simoncor.pacer.tracking.LiveRun
import net.simoncor.pacer.tracking.Tracking
import net.simoncor.pacer.ui.FloatingBarClearance
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.history.WalkColor

@Composable
fun RunScreen(onOpenRun: (Long) -> Unit) {
    val context = LocalContext.current
    val live by Tracking.live.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        Tracking.finished.collect { result ->
            when (result) {
                is Finished.Saved -> onOpenRun(result.runId)
                Finished.TooShort -> Toast.makeText(context, R.string.run_too_short, Toast.LENGTH_SHORT).show()
                Finished.Failed -> Toast.makeText(context, R.string.run_save_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
    val current = live
    if (current == null) IdleRun() else LiveRunScreen(current)
}

private fun clock(seconds: Int) = Formatter.clock(seconds * 1000L)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiveRunScreen(live: LiveRun) {
    val context = LocalContext.current
    val format = LocalFormatter.current
    val stats = live.stats
    val onBreak = stats.state != SegmentType.RUN
    var keepOn by rememberSaveable { mutableStateOf(false) }
    val view = LocalView.current
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 24.dp, bottom = FloatingBarClearance),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(liveTitle(live), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            LivePill(live)
            Spacer(Modifier.height(40.dp))
            LiveRing(live)
            Spacer(Modifier.height(16.dp))
            Text(
                ringHint(live),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            StatStrip {
                StripCell(format.distance(stats.distanceM), stringResource(R.string.live_distance))
                VerticalDivider()
                StripCell(
                    format.speed(stats.speedMps),
                    stringResource(
                        if (format.speedDisplay == SpeedDisplay.PACE) R.string.live_pace else R.string.live_speed,
                    ),
                )
                VerticalDivider()
                StripCell(stats.cadenceSpm?.toInt()?.toString() ?: "–", stringResource(R.string.live_cadence))
            }
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = { Tracking.toggleBreak(context) },
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp),
                ) {
                    Icon(if (onBreak) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, contentDescription = null)
                    Spacer(Modifier.padding(4.dp))
                    Text(stringResource(if (onBreak) R.string.action_resume else R.string.action_break))
                }
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .combinedClickable(
                            onClick = { Toast.makeText(context, R.string.stop_hint, Toast.LENGTH_SHORT).show() },
                            onLongClick = { Tracking.stop(context) },
                        ),
                ) {
                    Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text(stringResource(R.string.action_stop), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // The debug note and the keep-screen-on switch sit in the corners, out of the way of the run itself.
        if (live.debugLog) {
            Text(
                stringResource(R.string.debug_on_run),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 20.dp, top = 8.dp),
            )
        }
        IconButton(
            onClick = { keepOn = !keepOn },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(end = 8.dp),
        ) {
            Icon(
                if (keepOn) Icons.Rounded.LightMode else Icons.Outlined.LightMode,
                contentDescription = stringResource(R.string.keep_screen_on),
                tint = if (keepOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Where the plan is ("Run 3 of 7", "Walk 2 of 6"), or the break state when the runner is off plan: a manual break,
 * or an automatic one where the plan says run. Walking in a planned walk is the plan, not a break.
 */
@Composable
private fun liveTitle(live: LiveRun): String {
    val stats = live.stats
    val position = live.position
    val plannedWalk = position != null && position.block.type != BlockType.RUN && stats.autoState
    return when {
        plannedWalk -> blockTitle(position.block, position.runs)
        stats.state == SegmentType.STAND -> stringResource(R.string.state_standing)
        stats.state != SegmentType.RUN && stats.autoState -> stringResource(R.string.state_auto_break)
        stats.state != SegmentType.RUN -> stringResource(R.string.state_break)
        live.schedule == null -> stringResource(R.string.schedule_free)
        position == null -> stringResource(R.string.schedule_done)
        else -> blockTitle(position.block, position.runs)
    }
}

/** The plan and the total time, or GPS accuracy on a free run (its time is in the ring); the dot is the GPS fix. */
@Composable
private fun LivePill(live: LiveRun) {
    val stats = live.stats
    val gps = stats.accuracyM?.takeIf { stats.hasFix }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (gps != null) FixColor else WalkColor),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                live.schedule?.label ?: stringResource(R.string.schedule_free),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                " · " + when {
                    gps == null -> stringResource(R.string.gps_waiting)
                    live.schedule == null -> stringResource(R.string.gps_ok, gps.toInt())
                    else -> Formatter.clock(stats.elapsedMs)
                },
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The plan ring from the Run tab, now as progress: blocks behind the runner are drawn full, the rest dimmed, and a
 * dot travels round until the plan is done. A free run fills the ring once per kilometre (or mile). Inside, the
 * current block counts down, in its colour.
 */
@Composable
private fun LiveRing(live: LiveRun) {
    val format = LocalFormatter.current
    val stats = live.stats
    val plan = live.schedule
    val position = live.position
    val blocks = plan?.blocks.orEmpty()
    val totalMs = (plan?.totalSeconds ?: 0) * 1000f
    val progress = when {
        plan == null -> ((stats.distanceM % format.unitMeters) / format.unitMeters).toFloat()
        position == null || totalMs <= 0f -> 1f
        else -> ((position.block.endS * 1000L - position.remainingMs) / totalMs).coerceIn(0f, 1f)
    }
    val colors = blocks.map { blockColor(it.type) }
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val dot = MaterialTheme.colorScheme.onSurface
    val halo = MaterialTheme.colorScheme.surface
    // Blue while running (and on a free run), amber while walking, grey for the warm-up and cool-down.
    val type = position?.block?.type ?: BlockType.RUN
    val container = if (type == BlockType.RUN) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        blockColor(type).copy(alpha = 0.28f).compositeOver(MaterialTheme.colorScheme.surface)
    }
    val content = if (type == BlockType.RUN) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Box(Modifier.size(256.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val topLeft = Offset(stroke / 2, stroke / 2)
            val arc = Size(size.width - stroke, size.height - stroke)
            if (blocks.size <= 1) {
                drawArc(track, 0f, 360f, false, topLeft, arc, style = Stroke(stroke))
                val fill = colors.firstOrNull() ?: accent
                drawArc(fill, -90f, progress * 360f, false, topLeft, arc, style = Stroke(stroke))
            } else {
                blocks.forEachIndexed { i, b ->
                    val start = b.startS * 1000f / totalMs
                    val end = b.endS * 1000f / totalMs
                    val from = -90f + start * 360f + RING_GAP / 2
                    val sweep = ((end - start) * 360f - RING_GAP).coerceAtLeast(0.5f)
                    drawArc(colors[i].copy(alpha = DIM), from, sweep, false, topLeft, arc, style = Stroke(stroke))
                    val done = ((progress - start) / (end - start)).coerceIn(0f, 1f)
                    if (done > 0f) drawArc(colors[i], from, sweep * done, false, topLeft, arc, style = Stroke(stroke))
                }
            }
            val angle = Math.toRadians(-90.0 + progress * 360.0)
            val radius = (size.width - stroke) / 2
            val at = Offset(center.x + radius * cos(angle).toFloat(), center.y + radius * sin(angle).toFloat())
            drawCircle(halo, 12.dp.toPx(), at)
            drawCircle(dot, 8.dp.toPx(), at)
        }
        Surface(shape = CircleShape, color = container, contentColor = content, modifier = Modifier.size(200.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val (label, big, sub) = ringText(live)
                Text(label, style = MaterialTheme.typography.titleSmall, color = content.copy(alpha = 0.8f))
                Text(
                    big,
                    style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = content.copy(alpha = 0.8f))
            }
        }
    }
}

/** Label, big number and the line under it, for the circle in the ring. */
@Composable
private fun ringText(live: LiveRun): Triple<String, String, String> {
    val format = LocalFormatter.current
    val stats = live.stats
    val position = live.position
    return when {
        live.schedule == null -> Triple(
            stringResource(R.string.live_time),
            Formatter.clock(stats.elapsedMs),
            stringResource(
                R.string.live_unit_number,
                format.distanceUnit,
                (stats.distanceM / format.unitMeters).toInt() + 1,
            ),
        )

        position == null -> Triple(
            stringResource(R.string.schedule_done),
            Formatter.clock(stats.elapsedMs),
            stringResource(R.string.live_total),
        )

        else -> Triple(
            stringResource(
                when (position.block.type) {
                    BlockType.RUN -> R.string.legend_running
                    BlockType.WALK -> R.string.legend_walking
                    BlockType.WARMUP -> R.string.block_warmup
                    BlockType.COOLDOWN -> R.string.block_cooldown
                },
            ),
            Formatter.clock(position.remainingMs),
            stringResource(R.string.live_left_of, clock(position.block.seconds)),
        )
    }
}

/** The line under the ring: what comes next in the plan, or what the ring means on a free run. */
@Composable
private fun ringHint(live: LiveRun): String {
    val position = live.position
    val next = position?.next
    return when {
        live.schedule == null -> stringResource(
            if (LocalFormatter.current.units == Units.METRIC) R.string.live_ring_km else R.string.live_ring_mi,
        )

        position == null -> stringResource(R.string.live_done_hint)
        next == null -> stringResource(R.string.schedule_next, stringResource(R.string.next_finish), "").trim()
        else -> stringResource(R.string.schedule_next, nextName(next), clock(next.seconds))
    }
}

// Blocks still to come in the ring.
private const val DIM = 0.3f

// The GPS dot once there is a fix.
private val FixColor = Color(0xFF7DDC8A)

@Composable
private fun nextName(block: Block) = stringResource(
    when (block.type) {
        BlockType.RUN -> R.string.next_run
        BlockType.COOLDOWN -> R.string.next_cooldown
        else -> R.string.next_walk
    },
)

@Composable
private fun blockTitle(block: Block, runs: Int) = when (block.type) {
    BlockType.WARMUP -> stringResource(R.string.block_warmup)
    BlockType.RUN -> stringResource(R.string.block_run, block.number, runs)
    BlockType.WALK -> stringResource(R.string.block_walk, block.number, runs - 1)
    BlockType.COOLDOWN -> stringResource(R.string.block_cooldown)
}
