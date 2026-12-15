package net.simoncor.pacer.ui.history

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import net.simoncor.pacer.R
import net.simoncor.pacer.ui.common.EmptyState

@Composable
fun HistoryScreen() {
    EmptyState(
        icon = Icons.Rounded.History,
        title = stringResource(R.string.history_empty),
        hint = stringResource(R.string.history_empty_hint),
    )
}
