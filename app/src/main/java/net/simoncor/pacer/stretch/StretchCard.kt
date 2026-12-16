package net.simoncor.pacer.stretch

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * All stretches as cards to swipe through, opening on [startIndex], with page dots underneath that show how many
 * there are and which one is shown.
 */
@Composable
fun StretchPager(modifier: Modifier = Modifier, startIndex: Int = 0, pagePadding: Dp = 0.dp) {
    val stretches = Stretches.all
    val pager = rememberPagerState(initialPage = startIndex) { stretches.size }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(horizontal = pagePadding),
            pageSpacing = 12.dp,
        ) { page -> StretchCard(stretches[page]) }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
            repeat(stretches.size) { i ->
                Box(
                    Modifier
                        .padding(4.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (i == pager.currentPage) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                )
            }
        }
    }
}

@Composable
fun StretchCard(stretch: Stretch, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StretchFigure(
                stretch,
                Modifier
                    .fillMaxWidth(0.6f)
                    .aspectRatio(1f),
            )
            Text(stringResource(stretch.name), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(stretch.cue),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The stick figure easing into the stretch and back, about 5 s per breath. */
@Composable
fun StretchFigure(stretch: Stretch, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "stretch")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pose",
    )
    val body = MaterialTheme.colorScheme.primary
    val prop = MaterialTheme.colorScheme.outline
    Canvas(modifier) {
        drawProp(stretch.prop, prop)
        drawPose(lerp(stretch.from, stretch.to, t), body)
    }
}

private fun lerp(a: P, b: P, t: Float) = P(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

private fun lerp(a: Pose, b: Pose, t: Float) = Pose(
    head = lerp(a.head, b.head, t),
    neck = lerp(a.neck, b.neck, t),
    hip = lerp(a.hip, b.hip, t),
    elbowA = lerp(a.elbowA, b.elbowA, t),
    handA = lerp(a.handA, b.handA, t),
    elbowB = lerp(a.elbowB, b.elbowB, t),
    handB = lerp(a.handB, b.handB, t),
    kneeA = lerp(a.kneeA, b.kneeA, t),
    footA = lerp(a.footA, b.footA, t),
    kneeB = lerp(a.kneeB, b.kneeB, t),
    footB = lerp(a.footB, b.footB, t),
)

private fun DrawScope.at(p: P) = Offset(p.x / 100f * size.width, p.y / 100f * size.height)

private fun DrawScope.drawProp(prop: Prop, color: Color) {
    val stroke = 3.dp.toPx()
    // Ground line for every pose.
    drawLine(color, at(P(8f, 94f)), at(P(92f, 94f)), stroke, StrokeCap.Round)
    when (prop) {
        Prop.WALL -> drawLine(color, at(P(87f, 8f)), at(P(87f, 94f)), stroke * 1.5f, StrokeCap.Round)
        Prop.POLE -> drawLine(color, at(P(28f, 30f)), at(P(28f, 94f)), stroke, StrokeCap.Round)
        Prop.NONE -> Unit
    }
}

private fun DrawScope.drawPose(p: Pose, color: Color) {
    val limb = 5.dp.toPx()
    fun bone(a: P, b: P) = drawLine(color, at(a), at(b), limb, StrokeCap.Round)
    bone(p.neck, p.hip)
    bone(p.neck, p.elbowA)
    bone(p.elbowA, p.handA)
    bone(p.neck, p.elbowB)
    bone(p.elbowB, p.handB)
    bone(p.hip, p.kneeA)
    bone(p.kneeA, p.footA)
    bone(p.hip, p.kneeB)
    bone(p.kneeB, p.footB)
    drawCircle(color, radius = 7f / 100f * size.width, center = at(p.head))
}
