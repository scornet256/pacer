package net.simoncor.pacer.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Units

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val units: Units = Units.METRIC,
    val speedDisplay: SpeedDisplay = SpeedDisplay.PACE,
    val stretchTips: Boolean = true,
)

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private val theme = stringPreferencesKey("theme")
    private val units = stringPreferencesKey("units")
    private val speedDisplay = stringPreferencesKey("speed_display")
    private val demoSeeded = booleanPreferencesKey("demo_seeded")
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val stretchTips = booleanPreferencesKey("stretch_tips")

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            theme = p[theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            units = p[units]?.let { runCatching { Units.valueOf(it) }.getOrNull() } ?: Units.METRIC,
            speedDisplay = p[speedDisplay]?.let { runCatching { SpeedDisplay.valueOf(it) }.getOrNull() }
                ?: SpeedDisplay.PACE,
            stretchTips = p[stretchTips] ?: true,
        )
    }

    suspend fun setTheme(value: ThemeMode) = context.dataStore.edit { it[theme] = value.name }

    suspend fun setUnits(value: Units) = context.dataStore.edit { it[units] = value.name }

    suspend fun setSpeedDisplay(value: SpeedDisplay) = context.dataStore.edit { it[speedDisplay] = value.name }

    suspend fun setStretchTips(value: Boolean) = context.dataStore.edit { it[stretchTips] = value }

    /** Random id for this install, sent with exports and later with sync; not tied to the person. */
    suspend fun deviceId(): String {
        context.dataStore.data.first()[deviceIdKey]?.let { return it }
        val id = java.util.UUID.randomUUID().toString()
        context.dataStore.edit { it[deviceIdKey] = id }
        return id
    }

    /** True once; demo runs are added a single time so removing them sticks. */
    suspend fun claimDemoSeed(): Boolean {
        if (context.dataStore.data.first()[demoSeeded] == true) return false
        context.dataStore.edit { it[demoSeeded] = true }
        return true
    }
}
