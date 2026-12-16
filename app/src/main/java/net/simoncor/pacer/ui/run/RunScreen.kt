package net.simoncor.pacer.ui.run

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.Block
import net.simoncor.pacer.domain.BlockType
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.SegmentType
import net.simoncor.pacer.settings.Settings as PacerSettings
import net.simoncor.pacer.stretch.StretchCard
import net.simoncor.pacer.stretch.Stretches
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
            val id = result.runId
            if (id != null) {
                onOpenRun(id)
            } else {
                Toast.makeText(context, R.string.run_too_short, Toast.LENGTH_SHORT).show()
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
    val app = context.applicationContext as PacerApplication
    val settings by app.settings.settings.collectAsStateWithLifecycle(PacerSettings())
    val format = LocalFormatter.current
    val stats = live.stats
    val onBreak = stats.state != SegmentType.RUN
    var keepOn by rememberSaveable { mutableStateOf(false) }
    val view = LocalView.current
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 16.dp, bottom = FloatingBarClearance),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateChip(stats.state, stats.autoState)
            if (live.debugLog) {
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.debug_on_run),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                stats.accuracyM?.takeIf { stats.hasFix }?.let { stringResource(R.string.gps_ok, it.toInt()) }
                    ?: stringResource(R.string.gps_waiting),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(onClick = { keepOn = !keepOn }) {
                Icon(
                    if (keepOn) Icons.Rounded.LightMode else Icons.Outlined.LightMode,
                    contentDescription = stringResource(R.string.keep_screen_on),
                    tint = if (keepOn) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }

        if (live.schedule != null) ScheduleCard(live)

        Text(
            Formatter.clock(stats.elapsedMs),
            style = if (live.schedule !=
                null
            ) {
                MaterialTheme.typography.displayMedium
            } else {
                MaterialTheme.typography.displayLarge
            },
            fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LiveStat(
                stringResource(R.string.stat_distance),
                format.distance(stats.distanceM),
                MaterialTheme.colorScheme.tertiary,
            )
            LiveStat(
                stringResource(R.string.stat_current),
                format.speed(stats.speedMps),
                MaterialTheme.colorScheme.primary,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LiveStat(
                stringResource(R.string.stat_pace),
                format.speed(stats.avgRunSpeedMps),
                MaterialTheme.colorScheme.onSurface,
            )
            LiveStat(
                stringResource(R.string.stat_cadence),
                stats.cadenceSpm?.let { stringResource(R.string.cadence_value, it.toInt()) } ?: "–",
                MaterialTheme.colorScheme.onSurface,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = { Tracking.toggleBreak(context) },
                modifier = Modifier
                    .weight(1f)
                    .height(64.dp),
            ) {
                Icon(if (onBreak) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, contentDescription = null)
                Spacer(Modifier.padding(4.dp))
                Text(stringResource(if (onBreak) R.string.action_resume else R.string.action_break))
            }
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(32.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(64.dp)
                    .clip(RoundedCornerShape(32.dp))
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

        if (onBreak && settings.stretchTips) StretchCard(Stretches.forBreak(stats.breakCount - 1))

        LiveMap(
            live.route,
            Modifier
                .fillMaxWidth()
                .height(240.dp)
                .clip(RoundedCornerShape(24.dp)),
        )
    }
}

@Composable
private fun StateChip(state: SegmentType, auto: Boolean) {
    val (label, color) = when {
        state == SegmentType.RUN -> stringResource(R.string.state_running) to MaterialTheme.colorScheme.primary
        state == SegmentType.STAND -> stringResource(R.string.state_standing) to WalkColor
        auto -> stringResource(R.string.state_auto_break) to WalkColor
        else -> stringResource(R.string.state_break) to WalkColor
    }
    Surface(color = color.copy(alpha = 0.16f), contentColor = color, shape = RoundedCornerShape(50)) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ScheduleCard(live: LiveRun) {
    val position = live.position
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (position == null) {
                Text(stringResource(R.string.schedule_done), style = MaterialTheme.typography.headlineSmall)
                return@Column
            }
            Text(blockTitle(position.block, position.runs), style = MaterialTheme.typography.titleMedium)
            Text(
                Formatter.clock(position.remainingMs),
                style = MaterialTheme.typography.displayLarge,
                fontWeight = FontWeight.Medium,
                color = if (position.block.type == BlockType.RUN) MaterialTheme.colorScheme.primary else WalkColor,
            )
            LinearProgressIndicator(
                progress = { 1f - position.remainingMs / (position.block.seconds * 1000f) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            val next = position.next
            Text(
                if (next == null) {
                    stringResource(R.string.schedule_next, stringResource(R.string.next_finish), "").trim()
                } else {
                    stringResource(R.string.schedule_next, nextName(next), clock(next.seconds))
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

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

@Composable
private fun androidx.compose.foundation.layout.RowScope.LiveStat(label: String, value: String, color: Color) {
    Card(
        modifier = Modifier.weight(1f),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, color = color)
        }
    }
}
