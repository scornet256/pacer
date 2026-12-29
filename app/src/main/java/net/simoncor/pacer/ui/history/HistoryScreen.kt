package net.simoncor.pacer.ui.history

import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.data.RunEntity
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.ui.FloatingBarClearance
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.common.EmptyState
import net.simoncor.pacer.ui.common.Help
import net.simoncor.pacer.ui.common.HelpColor
import net.simoncor.pacer.ui.common.Tag
import net.simoncor.pacer.ui.common.TileGap
import net.simoncor.pacer.ui.common.TilePadding
import net.simoncor.pacer.ui.common.currentLocale
import net.simoncor.pacer.ui.common.tileFrame
import net.simoncor.pacer.ui.common.tilePart
import net.simoncor.pacer.ui.theme.LocalAccents

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(onOpenRun: (Long) -> Unit) {
    val app = LocalContext.current.applicationContext as PacerApplication
    // Null until the database answers: then nothing shows, not "No runs yet".
    val runs = app.runs.runs.collectAsStateWithLifecycle(null).value ?: return
    val format = LocalFormatter.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    // Long-pressing a run starts selection; while anything is selected a tap toggles instead of opening.
    var selected by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var pendingDelete by rememberSaveable { mutableStateOf<List<Long>?>(null) }
    val selecting = selected.isNotEmpty()
    BackHandler(enabled = selecting) { selected = emptyList() }
    LaunchedEffect(runs) {
        val ids = runs.map { it.id }.toSet()
        if (selected.any { it !in ids }) selected = selected.filter { it in ids }
    }

    if (runs.isEmpty()) {
        EmptyState(
            icon = R.drawable.ic_line_history,
            title = stringResource(R.string.history_empty),
            hint = stringResource(R.string.history_empty_hint),
        )
        return
    }

    val locale = currentLocale()
    val byMonth = remember(runs, locale) {
        val month = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
        runs.groupBy { month.format(Instant.ofEpochMilli(it.startTime).atZone(ZoneId.systemDefault())) }
    }
    Box(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = TileGap, bottom = FloatingBarClearance),
        ) {
            item(key = "title") {
                Column(
                    Modifier
                        .tilePart(first = true)
                        .fillMaxWidth()
                        .padding(TilePadding),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        Text(stringResource(R.string.runs_title), style = MaterialTheme.typography.headlineLarge)
                        Help {
                            HelpColor(MaterialTheme.colorScheme.tertiary, stringResource(R.string.free_run))
                            HelpColor(MaterialTheme.colorScheme.primary, stringResource(R.string.help_schedule))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            byMonth.forEach { (month, monthRuns) ->
                item(key = "month-$month") {
                    MonthHeader(month, monthRuns, format, Modifier.tilePart())
                }
                items(monthRuns, key = { it.id }) { run ->
                    val isSelected = run.id in selected
                    Box(Modifier.tilePart()) {
                        SwipeToDelete(
                            enabled = !selecting,
                            confirming = pendingDelete == listOf(run.id),
                            onSwiped = { pendingDelete = listOf(run.id) },
                        ) {
                            RunListItem(
                                run = run,
                                format = format,
                                selected = isSelected,
                                onClick = {
                                    when {
                                        !selecting -> onOpenRun(run.id)
                                        isSelected -> selected = selected - run.id
                                        else -> selected = selected + run.id
                                    }
                                },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (!isSelected) selected = selected + run.id
                                },
                            )
                        }
                    }
                }
            }
            item(key = "end") {
                Spacer(
                    Modifier
                        .tilePart(last = true)
                        .fillMaxWidth()
                        .height(TilePadding),
                )
            }
        }
        // Over the list, so nothing moves when the first run is selected.
        if (selecting) {
            SelectionBar(
                count = selected.size,
                onClose = { selected = emptyList() },
                onSelectAll = { selected = runs.map { it.id } },
                onDelete = { pendingDelete = selected },
            )
        }
    }

    pendingDelete?.let { ids ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(pluralStringResource(R.plurals.history_delete_title, ids.size, ids.size)) },
            text = { Text(stringResource(R.string.history_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { app.runs.delete(ids) }
                    selected = selected - ids.toSet()
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.history_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.history_cancel)) }
            },
        )
    }
}

/** Replaces the title while runs are selected: close, how many, select all and the actions (for now: delete). */
@Composable
private fun SelectionBar(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit, onDelete: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = TileGap, vertical = TileGap)
            .fillMaxWidth()
            .tileFrame()
            .heightIn(min = 60.dp)
            .padding(horizontal = 6.dp),
    ) {
        IconButton(onClick = onClose) {
            Icon(
                painterResource(R.drawable.ic_line_close),
                contentDescription = stringResource(R.string.history_close_selection),
            )
        }
        Text(
            pluralStringResource(R.plurals.history_selected, count, count),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSelectAll) { Text(stringResource(R.string.history_select_all)) }
        IconButton(onClick = onDelete) {
            Icon(
                painterResource(R.drawable.ic_line_trash),
                contentDescription = stringResource(R.string.history_delete),
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * Swipe a run either way to delete it, like archiving a mail. The row stays swiped away while the caller asks to
 * confirm ([confirming]) and springs back when that is cancelled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDelete(
    enabled: Boolean,
    confirming: Boolean,
    onSwiped: () -> Unit,
    content: @Composable () -> Unit,
) {
    val state = rememberSwipeToDismissBoxState()
    val swiped = state.currentValue != SwipeToDismissBoxValue.Settled
    LaunchedEffect(swiped) { if (swiped) onSwiped() }
    LaunchedEffect(confirming) {
        // Dialog gone, row still out: a cancel. After a delete the row leaves the list first, cancelling this.
        // Keyed on [confirming] alone, so the spring-back is not cut off when the row passes the settled point.
        if (!confirming && state.currentValue != SwipeToDismissBoxValue.Settled) {
            delay(SPRING_BACK_MS)
            state.reset()
        }
    }
    SwipeToDismissBox(
        state = state,
        gesturesEnabled = enabled,
        modifier = Modifier.padding(horizontal = 6.dp),
        backgroundContent = {
            val direction = state.dismissDirection
            Box(
                contentAlignment = if (direction == SwipeToDismissBoxValue.StartToEnd) {
                    Alignment.CenterStart
                } else {
                    Alignment.CenterEnd
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.small)
                    .background(
                        if (direction == SwipeToDismissBoxValue.Settled) {
                            Color.Transparent
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                    )
                    .padding(horizontal = 24.dp),
            ) {
                if (direction != SwipeToDismissBoxValue.Settled) {
                    Icon(
                        painterResource(R.drawable.ic_line_trash),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        },
    ) { content() }
}

@Composable
private fun MonthHeader(month: String, runs: List<RunEntity>, format: Formatter, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = TilePadding, end = TilePadding, top = 16.dp, bottom = 6.dp),
    ) {
        Row(Modifier.padding(bottom = 8.dp)) {
            Text(
                month.replaceFirstChar { it.titlecase(currentLocale()) },
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .weight(1f)
                    .alignByBaseline(),
            )
            Text(
                pluralStringResource(R.plurals.history_month, runs.size, runs.size) + " · " +
                    format.distance(runs.sumOf { it.totalDistanceM }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.alignByBaseline(),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun RunListItem(
    run: RunEntity,
    format: Formatter,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val soft = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurfaceVariant)
    val name = run.name ?: run.schedule ?: stringResource(R.string.free_run)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) colors.surfaceContainerHighest else colors.surfaceContainer)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(40.dp)) {
            if (selected) {
                Icon(painterResource(R.drawable.ic_line_check), contentDescription = null, tint = colors.primary)
            } else {
                // Green for a free run and blue for a schedule, as on the website.
                rememberSketch(run.id)?.let {
                    RouteSketch(
                        it,
                        if (run.schedule == null) colors.tertiary else colors.primary,
                        Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CountryFlag(run.country)
                Text(
                    format.shortDate(run.startTime),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Text(format.timeOfDay(run.startTime), style = soft, modifier = Modifier.padding(horizontal = 8.dp))
                if (run.isDemo) Tag(stringResource(R.string.demo_badge), LocalAccents.current.warning)
            }
            Row {
                Text(
                    format.distance(run.totalDistanceM),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    "  ·  " + Formatter.clock(run.durationMs) + "  ·  " +
                        format.pace(run.runDistanceM, run.movingTimeMs),
                    style = soft,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
            Text(name, style = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A route never changes, so it is read once. */
@Composable
private fun rememberSketch(id: Long): Outline? {
    val app = LocalContext.current.applicationContext as PacerApplication
    return produceState(sketches[id], id) {
        if (value == null) value = Outline.ofRoute(app.runs.sketch(id))?.also { sketches.put(id, it) }
    }.value
}

private val sketches = LruCache<Long, Outline>(500)

private const val SPRING_BACK_MS = 300L
