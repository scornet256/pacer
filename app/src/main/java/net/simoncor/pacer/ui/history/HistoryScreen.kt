package net.simoncor.pacer.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import net.simoncor.pacer.ui.common.currentLocale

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
            icon = Icons.Rounded.History,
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
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        if (selecting) {
            SelectionBar(
                count = selected.size,
                onClose = { selected = emptyList() },
                onSelectAll = { selected = runs.map { it.id } },
                onDelete = { pendingDelete = selected },
            )
        } else {
            Text(
                stringResource(R.string.tab_history),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier
                    .heightIn(min = 56.dp)
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = FloatingBarClearance),
        ) {
            byMonth.forEach { (month, monthRuns) ->
                item(key = "month-$month") {
                    MonthHeader(month, monthRuns, format)
                }
                items(monthRuns, key = { it.id }) { run ->
                    val isSelected = run.id in selected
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
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 8.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.history_close_selection))
        }
        Text(
            pluralStringResource(R.plurals.history_selected, count, count),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSelectAll) { Text(stringResource(R.string.history_select_all)) }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Rounded.Delete,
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
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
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
                    .clip(RoundedCornerShape(20.dp))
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
                        Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        },
    ) { content() }
}

@Composable
private fun MonthHeader(month: String, runs: List<RunEntity>, format: Formatter) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
    ) {
        Text(
            month.replaceFirstChar { it.titlecase(currentLocale()) },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Text(
            format.distance(runs.sumOf { it.totalDistanceM }),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    val locale = currentLocale()
    ListItem(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = ListItemDefaults.colors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (selected) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.DirectionsRun,
                    contentDescription = null,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )
            }
        },
        supportingContent = {
            Column {
                Row {
                    Text(
                        Formatter.clock(run.durationMs),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "  ·  ",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        format.distance(run.totalDistanceM),
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row {
                    CountryFlag(run.country)
                    Text(
                        run.name ?: run.schedule ?: stringResource(R.string.schedule_free),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        trailingContent = if (run.isDemo) {
            {
                Text(
                    stringResource(R.string.demo_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        } else {
            null
        },
    ) {
        Text(format.fullDate(run.startTime).replaceFirstChar { it.titlecase(locale) })
    }
}

private const val SPRING_BACK_MS = 300L
