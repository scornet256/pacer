package net.simoncor.pacer.ui.run

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.util.UUID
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
                .padding(horizontal = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (initial == null) R.string.schedule_new else R.string.schedule_edit),
                style = MaterialTheme.typography.titleLarge,
            )
            Stepper(stringResource(R.string.schedule_repeats), repeats.toString(), {
                repeats =
                    (repeats - 1).coerceAtLeast(1)
            }) {
                repeats = (repeats + 1).coerceAtMost(30)
            }
            Stepper(stringResource(R.string.schedule_run), clock(run), { run = stepDown(run, 15) }) {
                run = stepUp(run).coerceAtMost(3600)
            }
            Stepper(stringResource(R.string.schedule_walk), clock(walk), { walk = (walk - 15).coerceAtLeast(0) }) {
                walk = (walk + 15).coerceAtMost(600)
            }
            Stepper(stringResource(R.string.schedule_warmup), clock(warmup), {
                warmup = (warmup - 60).coerceAtLeast(0)
            }) {
                warmup = (warmup + 60).coerceAtMost(900)
            }
            Stepper(stringResource(R.string.schedule_cooldown), clock(cooldown), {
                cooldown =
                    (cooldown - 60).coerceAtLeast(0)
            }) {
                cooldown = (cooldown + 60).coerceAtMost(900)
            }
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

private fun clock(seconds: Int) = Formatter.clock(seconds * 1000L)

// Seconds up to five minutes, whole minutes above.
private fun stepUp(s: Int) = if (s < 300) s + 15 else s + 60

private fun stepDown(s: Int, min: Int) = (if (s <= 300) s - 15 else s - 60).coerceAtLeast(min)

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        FilledTonalIconButton(onClick = onMinus) {
            Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.decrease))
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 72.dp),
        )
        FilledTonalIconButton(onClick = onPlus) {
            Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.increase))
        }
        Spacer(Modifier.width(4.dp))
    }
}
