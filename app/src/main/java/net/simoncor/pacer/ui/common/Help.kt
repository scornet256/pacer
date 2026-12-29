package net.simoncor.pacer.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import net.simoncor.pacer.R

/**
 * A small round "?" right after a title; a tap opens [content] below it, and a tap anywhere closes it. For what you
 * need to read once. Never for what everybody needs, for warnings or for errors.
 */
@Composable
fun Help(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.help)
    Box {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) { open = true }
                .semantics { contentDescription = label },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .sizeIn(minWidth = 20.dp, minHeight = 20.dp)
                    .background(colors.surfaceContainerHighest, CircleShape),
            ) {
                Text(
                    "?",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
        if (open) {
            val below = with(LocalDensity.current) { 38.dp.roundToPx() }
            Popup(
                offset = IntOffset(0, below),
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                val shape = MaterialTheme.shapes.small
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .padding(end = 10.dp, bottom = 10.dp)
                        .shadow(6.dp, shape)
                        .background(colors.surfaceContainer, shape)
                        .border(1.dp, colors.outline, shape)
                        .widthIn(max = 280.dp)
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    content = content,
                )
            }
        }
    }
}

/** A line of a [Help]. */
@Composable
fun HelpText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
}

/** What a [color] means, in a [Help]. */
@Composable
fun HelpColor(color: Color, text: String) = HelpMark(text) {
    Box(
        Modifier
            .size(10.dp)
            .background(color, CircleShape),
    )
}

/** What a line of a [color] means, in a [Help]; [dashed] like on the map. */
@Composable
fun HelpLine(color: Color, text: String, dashed: Boolean = false) = HelpMark(text) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.width(18.dp),
    ) {
        repeat(if (dashed) 3 else 1) {
            Box(
                Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(color, CircleShape),
            )
        }
    }
}

@Composable
private fun HelpMark(text: String, mark: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.widthIn(min = 18.dp), contentAlignment = Alignment.Center) { mark() }
        HelpText(text)
    }
}
