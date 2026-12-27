package net.simoncor.pacer.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.simoncor.pacer.ui.theme.JetBrainsMono
import net.simoncor.pacer.ui.theme.LocalAccents

/** Between tiles, and between the tiles and the edge. */
val TileGap = 10.dp
val TilePadding = 16.dp
private val Border = 2.dp
private val Radius = 8.dp

/** A window of the desktop: a [command] as decoration, a [title] with a line below it, and the content. */
@Composable
fun Tile(command: String, title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Tile(title, modifier) {
        Prompt(command)
        Text(title, style = MaterialTheme.typography.headlineSmall)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        content()
    }
}

/** [name] is what tells it from the other tiles of the screen; the one that has the focus is lit. */
@Composable
fun Tile(name: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .tileFrame(name)
            .padding(TilePadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

private val LocalTileFocus = compositionLocalOf<MutableState<String>?> { null }

/** As with the windows of a desktop, one tile in [content] has the focus: [first], and then the last one tapped. */
@Composable
fun TileFocus(first: String, content: @Composable () -> Unit) {
    val focus = rememberSaveable { mutableStateOf(first) }
    CompositionLocalProvider(LocalTileFocus provides focus, content = content)
}

/** The ground and the border of a tile; without a [name] it never gets the focus. */
@Composable
fun Modifier.tileFrame(name: String? = null): Modifier {
    val focus = LocalTileFocus.current
    val shape = RoundedCornerShape(Radius)
    val lit = name != null && focus?.value == name
    val line by animateColorAsState(
        if (lit) LocalAccents.current.activeBorder else MaterialTheme.colorScheme.outlineVariant,
        tween(FOCUS_MS),
        label = "tile border",
    )
    return clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .border(Border, line, shape)
        .then(if (name == null || focus == null) Modifier else Modifier.onTap(name) { focus.value = name })
}

/** Hears a tap before what is inside gets it, and leaves it alone. A scroll is no tap. */
private fun Modifier.onTap(key: Any, action: () -> Unit) = pointerInput(key) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (waitForUpOrCancellation(PointerEventPass.Initial) != null) action()
    }
}

private const val FOCUS_MS = 150

/** A piece of one tall tile, so that a long list can still be a lazy one. */
@Composable
fun Modifier.tilePart(first: Boolean = false, last: Boolean = false): Modifier {
    val fill = MaterialTheme.colorScheme.surfaceContainer
    val line = LocalAccents.current.activeBorder
    return padding(horizontal = TileGap).drawBehind {
        val radius = Radius.toPx()
        val width = Border.toPx()
        // Where the tile goes on, its rounded corners fall outside this piece.
        val top = if (first) 0f else -2 * radius
        val bottom = if (last) size.height else size.height + 2 * radius
        clipRect {
            drawRoundRect(fill, Offset(0f, top), Size(size.width, bottom - top), CornerRadius(radius))
            drawRoundRect(
                line,
                Offset(width / 2, top + width / 2),
                Size(size.width - width, bottom - top - width),
                CornerRadius(radius - width / 2),
                Stroke(width),
            )
        }
    }
}

/** Decoration; screen readers skip it, as the title says the same. */
@Composable
fun Prompt(command: String, modifier: Modifier = Modifier, path: String = "~") {
    val colors = MaterialTheme.colorScheme
    val flag = LocalAccents.current.warning
    val text = buildAnnotatedString {
        withStyle(SpanStyle(colors.tertiary)) { append("runner") }
        append("@")
        withStyle(SpanStyle(colors.primary)) { append("pacer") }
        append(":")
        withStyle(SpanStyle(colors.secondary)) { append(path) }
        append("$")
        command.split(" ").forEach { word ->
            withStyle(SpanStyle(if (word.startsWith("-")) flag else colors.onSurface)) { append(" $word") }
        }
    }
    Text(
        text,
        fontFamily = JetBrainsMono,
        fontSize = 12.sp,
        color = colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.clearAndSetSemantics {},
    )
}

@Composable
fun TileButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    danger: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 44.dp),
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = when {
            primary -> ButtonDefaults.filledTonalButtonColors(colors.primary, colors.onPrimary)
            danger -> ButtonDefaults.filledTonalButtonColors(contentColor = colors.error)
            else -> ButtonDefaults.filledTonalButtonColors()
        },
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** A square button with only an icon. */
@Composable
fun TileIconButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalIconButton(onClick = onClick, modifier = modifier, shape = MaterialTheme.shapes.small) {
        Icon(painterResource(icon), contentDescription = description)
    }
}

/**
 * Text that changes while you look at it. The digits of Maven Pro differ in width, so each gets the room of the widest
 * one: a clock does not wobble.
 */
@Composable
fun SteadyText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val wide = remember(style, density) {
        with(density) { ('0'..'9').maxOf { measurer.measure(it.toString(), style).size.width }.toDp() }
    }
    Row(modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }) {
        text.forEach {
            Text(
                it.toString(),
                style = style,
                color = color,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = if (it.isDigit()) Modifier.width(wide) else Modifier,
            )
        }
    }
}

/** Two to four options in one strip. */
@Composable
fun <T> Choice(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(colors.background)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val chosen = option == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (chosen) colors.primary else Color.Transparent)
                    .selectable(chosen, role = Role.RadioButton) { onSelect(option) }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    label(option),
                    color = if (chosen) colors.onPrimary else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A word in a colour, on a hint of that colour. */
@Composable
fun Tag(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        color = color,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}
