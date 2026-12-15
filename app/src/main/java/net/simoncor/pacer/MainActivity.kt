package net.simoncor.pacer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.settings.Settings
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.PacerApp
import net.simoncor.pacer.ui.theme.PacerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as PacerApplication
        setContent {
            val settings by app.settings.settings.collectAsStateWithLifecycle(Settings())
            PacerTheme(theme = settings.theme) {
                CompositionLocalProvider(LocalFormatter provides Formatter(settings.units, settings.speedDisplay)) {
                    PacerApp()
                }
            }
        }
    }
}
