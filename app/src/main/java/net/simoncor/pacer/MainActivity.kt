package net.simoncor.pacer

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.simoncor.pacer.domain.Formatter
import net.simoncor.pacer.settings.ClockFormat
import net.simoncor.pacer.settings.ThemeMode
import net.simoncor.pacer.settings.phoneDateOrder
import net.simoncor.pacer.sync.ServerLinking
import net.simoncor.pacer.ui.LocalFormatter
import net.simoncor.pacer.ui.PacerApp
import net.simoncor.pacer.ui.theme.PacerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as PacerApplication
        // Not again after a rotation.
        if (savedInstanceState == null) openLink(intent)
        var loaded = false
        setContent {
            // Nothing is drawn before the settings are read, so the app never opens in the wrong theme.
            val settings = app.settings.settings.collectAsStateWithLifecycle(null).value ?: return@setContent
            SideEffect { loaded = true }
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
                val formatter = Formatter(
                    settings.units,
                    settings.speedDisplay,
                    use24h,
                    settings.dateOrder ?: phoneDateOrder(),
                    settings.fahrenheit,
                )
                CompositionLocalProvider(LocalFormatter provides formatter) {
                    PacerApp()
                }
            }
        }
        // Until then Android's start screen stays up.
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (loaded) content.viewTreeObserver.removeOnPreDrawListener(this)
                    return loaded
                }
            },
        )
    }

    override fun onStart() {
        super.onStart()
        (application as PacerApplication).addWeather()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    private fun openLink(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) ServerLinking.incoming.value = intent.dataString
    }
}
