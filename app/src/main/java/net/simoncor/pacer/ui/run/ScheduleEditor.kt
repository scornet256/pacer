package net.simoncor.pacer.ui.run

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.Schedule

/** Quick form for an interval schedule: how many runs, how long each run and walk, optional warm-up/cool-down. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleEditor(
    initial: Schedule?,
    onSave: (Schedule) -> Unit,
    onDelete: (Schedule) -> Unit,
    onDismiss: () -> Unit,
) {
    var repeats by rememberSaveable { mutableIntStateOf(initial?.repeats ?: 6) }
    var run by rememberSaveable { mutableIntStateOf(initial?.runSeconds ?: 180) }
    var walk by rememberSaveable { mutableIntStateOf(initial?.walkSeconds ?: 90) }
    var warmup by rememberSaveable { mutableIntStateOf(initial?.warmupSeconds ?: 0) }
    var cooldown by rememberSaveable { mutableIntStateOf(initial?.cooldownSeconds ?: 0) }
    val draft = Schedule(initial?.id ?: UUID.randomUUID().toString(), repeats, run, walk, warmup, cooldown)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Opens fully: no half-height stop.
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (initial == null) R.string.schedule_new else R.string.schedule_edit),
                style = MaterialTheme.typography.titleLarge,
            )
            Stepper(stringResource(R.string.schedule_repeats), repeats.toString()) { up, _ ->
                val next = (if (up) repeats + 1 else repeats - 1).coerceIn(REPEATS)
                (next != repeats).also { repeats = next }
            }
            TimeStepper(stringResource(R.string.schedule_run), run, RUN_RANGE) { run = it }
            TimeStepper(stringResource(R.string.schedule_walk), walk, WALK_RANGE) { walk = it }
            TimeStepper(stringResource(R.string.schedule_warmup), warmup, EASY_RANGE) { warmup = it }
            TimeStepper(stringResource(R.string.schedule_cooldown), cooldown, EASY_RANGE) { cooldown = it }
            Text(
                "${draft.label} · " + stringResource(R.string.schedule_total, clock(draft.totalSeconds)),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (initial != null) {
                    TextButton(onClick = { onDelete(initial) }) { Text(stringResource(R.string.schedule_delete)) }
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = { onSave(draft) }) { Text(stringResource(R.string.schedule_save)) }
            }
        }
    }
}

private val REPEATS = 1..30
private val RUN_RANGE = 10..3600
private val WALK_RANGE = 0..600

// Warm-up and cool-down.
private val EASY_RANGE = 0..900

// A held button repeats after this long, then every REPEAT_MS.
private const val HOLD_DELAY_MS = 400L
private const val REPEAT_MS = 180L

private fun clock(seconds: Int) = Formatter.clock(seconds * 1000L)

/**
 * How far a time stepper moves: a tap and the first five repeats of a hold by 10 s, the next five by a minute and
 * from then on by five minutes, so an hour takes a few seconds of holding instead of a hundred taps. A bigger step
 * lands on a round value (3:20 goes to 4:00, then 5:00).
 */
internal object StepRamp {
    fun size(step: Int): Int = when {
        step <= 5 -> 10
        step <= 10 -> 60
        else -> 300
    }

    /** [value] moved one [step] up or down, snapped to that step's size and kept within [range]. */
    fun next(value: Int, step: Int, up: Boolean, range: IntRange): Int {
        val size = size(step)
        val moved = if (up) (value.floorDiv(size) + 1) * size else (value - 1).floorDiv(size) * size
        return moved.coerceIn(range)
    }
}

@Composable
private fun TimeStepper(label: String, seconds: Int, range: IntRange, onChange: (Int) -> Unit) {
    Stepper(label, clock(seconds)) { up, step ->
        val next = StepRamp.next(seconds, step, up, range)
        (next != seconds).also { onChange(next) }
    }
}

/**
 * A label with minus and plus buttons around [value]. [onStep] gets the direction and the step number: 1 for a tap
 * or the first repeat of a hold, counting up while the button stays down. It returns whether the value changed; at
 * a limit it does not, and a hold stops repeating.
 */
@Composable
private fun Stepper(label: String, value: String, onStep: (up: Boolean, step: Int) -> Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        RepeatButton(onStep = { onStep(false, it) }) {
            Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.decrease))
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 72.dp),
        )
        RepeatButton(onStep = { onStep(true, it) }) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.increase))
        }
        Spacer(Modifier.width(4.dp))
    }
}

/** A tonal icon button that steps once on a tap and keeps stepping, with a haptic tick each time, while held. */
@Composable
private fun RepeatButton(onStep: (step: Int) -> Boolean, content: @Composable () -> Unit) {
    val step by rememberUpdatedState(onStep)
    val haptics = LocalHapticFeedback.current
    val interactions = remember { MutableInteractionSource() }
    // Set once a hold has started repeating, so the click that ends it adds no extra step.
    val repeated = remember { mutableStateOf(false) }

    LaunchedEffect(interactions) {
        val scope = this
        var job: Job? = null
        interactions.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    job?.cancel()
                    job = scope.launch {
                        delay(HOLD_DELAY_MS)
                        repeated.value = true
                        var n = 1
                        while (step(n++)) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            delay(REPEAT_MS)
                        }
                    }
                }

                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    job?.cancel()
                    repeated.value = false
                }
            }
        }
    }

    FilledTonalIconButton(
        onClick = {
            if (!repeated.value && step(1)) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        },
        interactionSource = interactions,
        content = content,
    )
}
