package net.simoncor.pacer.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/** The app's current locale, read so a composable recomposes when the language changes. */
@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]
