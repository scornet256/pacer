package net.simoncor.pacer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import net.simoncor.pacer.ui.PacerApp
import net.simoncor.pacer.ui.theme.PacerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            PacerTheme {
                PacerApp()
            }
        }
    }
}
