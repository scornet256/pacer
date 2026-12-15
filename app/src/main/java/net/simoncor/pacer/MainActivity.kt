package net.simoncor.pacer

import android.graphics.Color
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.settings.ClockFormat
import net.simoncor.pacer.settings.Settings
import net.simoncor.pacer.settings.ThemeMode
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
            val dark = when (settings.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            // Status bar icons follow the app's theme, not only the system's.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            PacerTheme(theme = settings.theme) {
                val use24h = when (settings.clock) {
                    ClockFormat.SYSTEM -> DateFormat.is24HourFormat(this)
                    ClockFormat.H24 -> true
                    ClockFormat.H12 -> false
                }
                val formatter = Formatter(settings.units, settings.speedDisplay, use24h)
                CompositionLocalProvider(LocalFormatter provides formatter) {
                    PacerApp()
                }
            }
        }
    }
}
