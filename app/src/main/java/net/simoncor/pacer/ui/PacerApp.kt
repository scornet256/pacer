package net.simoncor.pacer.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.ui.history.HistoryScreen
import net.simoncor.pacer.ui.history.RunDetailScreen
import net.simoncor.pacer.ui.run.RunScreen
import net.simoncor.pacer.ui.settings.SettingsScreen

enum class Tab(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    RUN(R.string.tab_run, R.drawable.ic_line_run),
    HISTORY(R.string.tab_history, R.drawable.ic_line_history),
    SETTINGS(R.string.tab_settings, R.drawable.ic_line_settings),
}

// Room the floating bar takes at the bottom, above the system navigation bar, so content can scroll clear of it.
val FloatingBarClearance: Dp
    @Composable get() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp

val LocalFormatter = staticCompositionLocalOf { Formatter() }

@Composable
fun PacerApp() {
    var tab by rememberSaveable { mutableStateOf(Tab.RUN) }
    var openRunId by rememberSaveable { mutableStateOf<Long?>(null) }

    // Keeps each tab's scroll position and choices while another tab or a run is open.
    val tabStates = rememberSaveableStateHolder()

    DemoQuestion()
    ServerLinkDialog()
    NewRecoveryCode()

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        val runId = openRunId
        if (runId != null) {
            BackHandler { openRunId = null }
            RunDetailScreen(runId = runId, onBack = { openRunId = null })
            return@Surface
        }
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "tab",
            ) { current ->
                tabStates.SaveableStateProvider(current.name) {
                    when (current) {
                        Tab.RUN -> RunScreen(onOpenRun = { openRunId = it })
                        Tab.HISTORY -> HistoryScreen(onOpenRun = { openRunId = it })
                        Tab.SETTINGS -> SettingsScreen()
                    }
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
