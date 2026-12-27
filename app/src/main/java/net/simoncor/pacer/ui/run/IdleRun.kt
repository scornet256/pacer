package net.simoncor.pacer.ui.run

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.BlockType
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.tracking.Tracking
import net.simoncor.pacer.ui.FloatingBarClearance
import net.simoncor.pacer.ui.common.SteadyText
import net.simoncor.pacer.ui.history.walkColor

/**
 * The Run tab before a run: one big Start button, ringed by the chosen plan (run blocks in the primary colour, walks
 * in orange), with the plan's totals under it. The plan itself is one button that opens a sheet with all plans.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IdleRun() {
    val context = LocalContext.current
    val app = context.applicationContext as PacerApplication
    val scope = rememberCoroutineScope()
    // Null until they are read: then nothing shows, not a free run.
    val plans = app.settings.plans.collectAsStateWithLifecycle(null).value ?: return
    val schedules = plans.schedules
    val selected = plans.selected
    var editing by remember { mutableStateOf<Schedule?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }

    val permissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
                denied = false
                Tracking.start(context, selected)
            } else {
                denied = true
            }
        }
    val start = {
        val wanted = buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACTIVITY_RECOGNITION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissions.launch(wanted.toTypedArray())
    }

    // The quote is centred in the space left between the plan and the tab bar; with little space it sits right under.
    val density = LocalDensity.current
    var topBottom by remember { mutableStateOf(0.dp) }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomClearance = FloatingBarClearance
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val quoteSpace = (maxHeight - topInset - 24.dp - bottomClearance - topBottom - 20.dp).coerceAtLeast(0.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 24.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned {
                        topBottom = with(density) { (it.positionInParent().y + it.size.height).toDp() }
                    },
            ) {
                Text(
                    stringResource(R.string.run_placeholder),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                PlanButton(selected) { choosing = true }
                Spacer(Modifier.height(40.dp))
                PlanRing(selected, onStart = start)
                selected?.let { plan ->
                    Spacer(Modifier.height(16.dp))
                    PlanLegend(plan)
                    Spacer(Modifier.height(40.dp))
                    PlanTotals(plan)
                }
                if (denied) {
                    Spacer(Modifier.height(20.dp))
                    Text(
                        stringResource(R.string.permission_location),
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                "package:${context.packageName}".toUri(),
                            ),
                        )
                    }) { Text(stringResource(R.string.open_app_settings)) }
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = quoteSpace),
                contentAlignment = Alignment.Center,
            ) { RunningQuote() }
        }
    }

    if (choosing) {
        ModalBottomSheet(onDismissRequest = { choosing = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Text(
                    stringResource(R.string.schedule_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                ScheduleRow(
                    title = stringResource(R.string.schedule_free),
                    subtitle = stringResource(R.string.schedule_free_hint),
                    plan = null,
                    selected = selected == null,
                    onSelect = {
                        scope.launch { app.settings.selectSchedule(null) }
                        choosing = false
                    },
                    onEdit = null,
                )
                schedules.forEach { s ->
                    ScheduleRow(
                        title = s.label,
                        subtitle = scheduleSubtitle(s),
                        plan = s,
                        selected = selected?.id == s.id,
                        onSelect = {
                            scope.launch { app.settings.selectSchedule(s.id) }
                            choosing = false
                        },
                        onEdit = {
                            choosing = false
                            editing = s
                        },
                    )
                }
                TextButton(
                    onClick = {
                        choosing = false
                        creating = true
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_line_plus), contentDescription = null)
                    Spacer(Modifier.padding(4.dp))
                    Text(stringResource(R.string.schedule_add))
                }
            }
        }
    }

    val edit = editing
    if (creating || edit != null) {
        ScheduleEditor(
            initial = edit,
            onSave = {
                scope.launch { app.settings.saveSchedule(it) }
                editing = null
                creating = false
            },
            onDelete = {
                scope.launch { app.settings.deleteSchedule(it.id) }
                editing = null
            },
            onDismiss = {
                editing = null
                creating = false
            },
        )
    }
}

/** The chosen plan as one line; tapping it opens the sheet with all plans. */
@Composable
private fun PlanButton(plan: Schedule?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Text(
                plan?.label ?: stringResource(R.string.free_run),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                painterResource(R.drawable.ic_line_down),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun blockColor(type: BlockType): Color = when (type) {
    BlockType.RUN -> MaterialTheme.colorScheme.primary
    BlockType.WALK -> walkColor
    BlockType.WARMUP, BlockType.COOLDOWN -> MaterialTheme.colorScheme.outline
}

/** The big Start button inside a ring that draws the plan; a free run gets a plain ring. */
@Composable
private fun PlanRing(plan: Schedule?, onStart: () -> Unit) {
    val blocks = plan?.blocks.orEmpty()
    val colors = blocks.map { blockColor(it.type) }
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(Modifier.size(256.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val topLeft = Offset(stroke / 2, stroke / 2)
            val arc = Size(size.width - stroke, size.height - stroke)
            val total = plan?.totalSeconds?.toFloat() ?: 0f
            if (blocks.size <= 1 || total <= 0f) {
                drawArc(colors.firstOrNull() ?: track, 0f, 360f, false, topLeft, arc, style = Stroke(stroke))
            } else {
                blocks.forEachIndexed { i, b ->
                    val from = -90f + b.startS / total * 360f
                    val sweep = b.seconds / total * 360f
                    drawArc(
                        colors[i],
                        from + RING_GAP / 2,
                        (sweep - RING_GAP).coerceAtLeast(0.5f),
                        false,
                        topLeft,
                        arc,
                        style = Stroke(stroke),
                    )
                }
            }
        }
        Surface(
            onClick = onStart,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(200.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_line_play),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    // Green like the start of a run on the map.
                    tint = MaterialTheme.colorScheme.tertiary,
                )
                Text(
                    stringResource(R.string.start_run),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/** What the ring's colours mean, for the block types this plan has. */
@Composable
private fun PlanLegend(plan: Schedule) {
    val types = plan.blocks.map { it.type }.toSet()
    val extras = listOfNotNull(
        stringResource(R.string.label_warmup).takeIf { BlockType.WARMUP in types },
        stringResource(R.string.label_cooldown).takeIf { BlockType.COOLDOWN in types },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        if (BlockType.RUN in types) LegendItem(blockColor(BlockType.RUN), stringResource(R.string.legend_running))
        if (BlockType.WALK in types) LegendItem(walkColor, stringResource(R.string.legend_walking))
        if (extras.isNotEmpty()) LegendItem(blockColor(BlockType.WARMUP), extras.joinToString(" / "))
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Total running, walking and session time; walking is left out for a plan without walks. */
@Composable
private fun PlanTotals(plan: Schedule) {
    StatStrip {
        StripCell(clock(plan.runTotalSeconds), stringResource(R.string.total_running))
        if (plan.walkTotalSeconds > 0) {
            VerticalDivider()
            StripCell(clock(plan.walkTotalSeconds), stringResource(R.string.total_walking))
        }
        VerticalDivider()
        StripCell(clock(plan.totalSeconds), stringResource(R.string.total_session))
    }
}

/** A row of a few numbers with dividers between them, as under the ring on the Run tab. */
@Composable
internal fun StatStrip(content: @Composable RowScope.() -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier
                .height(IntrinsicSize.Min)
                .padding(vertical = 10.dp, horizontal = 4.dp),
            content = content,
        )
    }
}

@Composable
internal fun StripCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
        SteadyText(value, MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A plan's run/walk pattern as a thin bar, for the plan sheet. */
@Composable
private fun PlanBar(plan: Schedule) {
    val blocks = plan.blocks
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(6.dp),
    ) {
        blocks.forEach { b ->
            Box(
                Modifier
                    .weight(b.seconds.toFloat())
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(blockColor(b.type)),
            )
        }
    }
}

@Composable
private fun scheduleSubtitle(s: Schedule): String {
    val extras = listOfNotNull(
        s.warmupSeconds.takeIf { it > 0 }?.let { "${stringResource(R.string.label_warmup)} ${clock(it)}" },
        s.cooldownSeconds.takeIf { it > 0 }?.let { "${stringResource(R.string.label_cooldown)} ${clock(it)}" },
    )
    return (listOf(stringResource(R.string.schedule_total, clock(s.totalSeconds))) + extras).joinToString(" · ")
}

private fun clock(seconds: Int) = Formatter.clock(seconds * 1000L)

@Composable
private fun ScheduleRow(
    title: String,
    subtitle: String,
    plan: Schedule?,
    selected: Boolean,
    onSelect: () -> Unit,
    onEdit: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (plan != null) PlanBar(plan)
        }
        if (onEdit != null) {
            IconButton(onClick = onEdit) {
                Icon(
                    painterResource(R.drawable.ic_line_pencil),
                    contentDescription = stringResource(R.string.schedule_edit),
                )
            }
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

/** A running quote under the plan; fades to the next one every few seconds, or on a tap. */
@Composable
private fun RunningQuote() {
    val quotes = stringArrayResource(R.array.quotes)
    val authors = stringArrayResource(R.array.quote_authors)
    var index by rememberSaveable { mutableIntStateOf(quotes.indices.random()) }
    LaunchedEffect(index) {
        delay(QUOTE_MS)
        index = (index + 1) % quotes.size
    }
    AnimatedContent(
        targetState = index,
        transitionSpec = { fadeIn(tween(600)) togetherWith fadeOut(tween(600)) },
        label = "quote",
        modifier = Modifier
            .fillMaxWidth()
            .clickable { index = (index + 1) % quotes.size }
            .padding(horizontal = 12.dp),
    ) { i ->
        // An invisible three-line quote sets the height, so nothing moves when the quote changes;
        // the real quote and its author are centred in that space.
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth()) {
            QuoteText(quote = "\n\n", author = " ", modifier = Modifier.alpha(0f))
            QuoteText(quote = quotes[i], author = authors[i])
        }
    }
}

@Composable
private fun QuoteText(quote: String, author: String, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(
            if (quote.isBlank()) quote else "“$quote”",
            style = MaterialTheme.typography.bodyMedium,
            fontStyle = FontStyle.Italic,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "— $author",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private const val QUOTE_MS = 12_000L

/** Degrees of empty ring between two blocks. */
internal const val RING_GAP = 1.6f
