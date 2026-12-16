package net.simoncor.pacer.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.Schedule
import net.simoncor.pacer.domain.SpeedDisplay
import net.simoncor.pacer.domain.Units
import net.simoncor.pacer.sync.PacerJson

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class ClockFormat { SYSTEM, H24, H12 }

enum class AlarmMode { BOTH, SOUND, VIBRATION }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val units: Units = Units.METRIC,
    val speedDisplay: SpeedDisplay = SpeedDisplay.PACE,
    val stretchTips: Boolean = true,
    val clock: ClockFormat = ClockFormat.SYSTEM,
    val autoBreaks: Boolean = true,
    val alarms: AlarmMode = AlarmMode.BOTH,
    val healthConnect: Boolean = false,
    val debugLog: Boolean = false,
)

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private val theme = stringPreferencesKey("theme")
    private val units = stringPreferencesKey("units")
    private val speedDisplay = stringPreferencesKey("speed_display")
    private val demoSeeded = booleanPreferencesKey("demo_seeded")
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val stretchTips = booleanPreferencesKey("stretch_tips")
    private val clock = stringPreferencesKey("clock")
    private val autoBreaks = booleanPreferencesKey("auto_breaks")
    private val alarms = stringPreferencesKey("alarms")
    private val healthConnect = booleanPreferencesKey("health_connect")
    private val debugLog = booleanPreferencesKey("debug_log")
    private val schedulesKey = stringPreferencesKey("schedules")
    private val selectedKey = stringPreferencesKey("selected_schedule")

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            theme = p[theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            units = p[units]?.let { runCatching { Units.valueOf(it) }.getOrNull() } ?: Units.METRIC,
            speedDisplay = p[speedDisplay]?.let { runCatching { SpeedDisplay.valueOf(it) }.getOrNull() }
                ?: SpeedDisplay.PACE,
            stretchTips = p[stretchTips] ?: true,
            clock = p[clock]?.let { runCatching { ClockFormat.valueOf(it) }.getOrNull() } ?: ClockFormat.SYSTEM,
            autoBreaks = p[autoBreaks] ?: true,
            alarms = p[alarms]?.let { runCatching { AlarmMode.valueOf(it) }.getOrNull() } ?: AlarmMode.BOTH,
            healthConnect = p[healthConnect] ?: false,
            debugLog = p[debugLog] ?: false,
        )
    }

    /** Your schedules; the starters until you change something. */
    val schedules: Flow<List<Schedule>> = context.dataStore.data.map { p ->
        p[schedulesKey]?.let { runCatching { PacerJson.decodeFromString<List<Schedule>>(it) }.getOrNull() }
            ?: Schedule.starters
    }

    /** The schedule picked on the Run tab; null is a free run. */
    val selectedSchedule: Flow<Schedule?> = context.dataStore.data.map { p ->
        val id = p[selectedKey] ?: Schedule.STARTER_DEFAULT
        val list = p[schedulesKey]?.let { runCatching { PacerJson.decodeFromString<List<Schedule>>(it) }.getOrNull() }
            ?: Schedule.starters
        list.firstOrNull { it.id == id }
    }

    suspend fun selectSchedule(id: String?) = context.dataStore.edit { it[selectedKey] = id ?: "" }

    suspend fun saveSchedule(schedule: Schedule) {
        val list = schedules.first()
        val updated = if (list.any { it.id == schedule.id }) {
            list.map { if (it.id == schedule.id) schedule else it }
        } else {
            list + schedule
        }
        context.dataStore.edit {
            it[schedulesKey] = PacerJson.encodeToString(updated)
            it[selectedKey] = schedule.id
        }
    }

    suspend fun deleteSchedule(id: String) {
        val updated = schedules.first().filterNot { it.id == id }
        context.dataStore.edit {
            it[schedulesKey] = PacerJson.encodeToString(updated)
            if (it[selectedKey] == id ||
                (it[selectedKey] == null && id == Schedule.STARTER_DEFAULT)
            ) {
                it[selectedKey] = ""
            }
        }
    }

    suspend fun setClock(value: ClockFormat) = context.dataStore.edit { it[clock] = value.name }

    suspend fun setAutoBreaks(value: Boolean) = context.dataStore.edit { it[autoBreaks] = value }

    suspend fun setHealthConnect(value: Boolean) = context.dataStore.edit { it[healthConnect] = value }

    suspend fun setDebugLog(value: Boolean) = context.dataStore.edit { it[debugLog] = value }

    suspend fun setAlarms(value: AlarmMode) = context.dataStore.edit { it[alarms] = value.name }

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
