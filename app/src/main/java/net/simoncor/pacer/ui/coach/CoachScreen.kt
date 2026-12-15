package net.simoncor.pacer.ui.coach

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import net.simoncor.pacer.R
import net.simoncor.pacer.ui.common.EmptyState

@Composable
fun CoachScreen() {
    EmptyState(
        icon = Icons.Rounded.Insights,
        title = stringResource(R.string.coach_empty),
        hint = stringResource(R.string.coach_empty_hint),
    )
}
