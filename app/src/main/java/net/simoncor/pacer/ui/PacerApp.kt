package net.simoncor.pacer.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.simoncor.pacer.R
import net.simoncor.pacer.ui.coach.CoachScreen
import net.simoncor.pacer.ui.history.HistoryScreen
import net.simoncor.pacer.ui.run.RunScreen

enum class Tab(@StringRes val label: Int, val icon: ImageVector) {
    RUN(R.string.tab_run, Icons.AutoMirrored.Rounded.DirectionsRun),
    HISTORY(R.string.tab_history, Icons.Rounded.History),
    COACH(R.string.tab_coach, Icons.Rounded.Insights),
}

// Room the floating bar takes at the bottom, so screen content can scroll clear of it.
val FloatingBarClearance = 96.dp

@Composable
fun PacerApp() {
    var tab by rememberSaveable { mutableStateOf(Tab.RUN) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "tab",
            ) { current ->
                when (current) {
                    Tab.RUN -> RunScreen()
                    Tab.HISTORY -> HistoryScreen()
                    Tab.COACH -> CoachScreen()
                }
            }
            FloatingTabBar(
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            )
        }
    }
}
