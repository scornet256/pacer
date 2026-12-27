package net.simoncor.pacer.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import net.simoncor.pacer.domain.DateOrder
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
    val clock: ClockFormat = ClockFormat.SYSTEM,
    /** Null until chosen: then it follows the region of the phone. */
    val dateOrder: DateOrder? = null,
    val fahrenheit: Boolean = false,
    /** Look up the weather of a run. */
    val weather: Boolean = true,
    val autoBreaks: Boolean = true,
    val alarms: AlarmMode = AlarmMode.BOTH,
    val healthConnect: Boolean = false,
    val debugLog: Boolean = false,
)

/** [selected] is null for a free run. */
data class Plans(val schedules: List<Schedule>, val selected: Schedule?)

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private val theme = stringPreferencesKey("theme")
    private val units = stringPreferencesKey("units")
    private val speedDisplay = stringPreferencesKey("speed_display")

    // Named after what it was for: up to v0.27.0 every install got demo runs.
    private val demoAsked = booleanPreferencesKey("demo_seeded")
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val clock = stringPreferencesKey("clock")
    private val dateOrder = stringPreferencesKey("date_order")
    private val fahrenheit = booleanPreferencesKey("fahrenheit")
    private val weather = booleanPreferencesKey("weather")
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
            clock = p[clock]?.let { runCatching { ClockFormat.valueOf(it) }.getOrNull() } ?: ClockFormat.SYSTEM,
            dateOrder = p[dateOrder]?.let { runCatching { DateOrder.valueOf(it) }.getOrNull() },
            fahrenheit = p[fahrenheit] ?: false,
            weather = p[weather] ?: true,
            autoBreaks = p[autoBreaks] ?: true,
            alarms = p[alarms]?.let { runCatching { AlarmMode.valueOf(it) }.getOrNull() } ?: AlarmMode.BOTH,
            healthConnect = p[healthConnect] ?: false,
            debugLog = p[debugLog] ?: false,
        )
    }

    /** Your schedules (the starters until you change something) and the one picked on the Run tab. */
    val plans: Flow<Plans> = context.dataStore.data.map { p ->
        val list = p.schedules()
        val id = p[selectedKey] ?: Schedule.STARTER_DEFAULT
        Plans(list, list.firstOrNull { it.id == id })
    }.distinctUntilChanged()

    private fun Preferences.schedules(): List<Schedule> =
        this[schedulesKey]?.let { runCatching { PacerJson.decodeFromString<List<Schedule>>(it) }.getOrNull() }
            ?.filter { it.isUsable }
            ?: Schedule.starters

    suspend fun selectSchedule(id: String?) = context.dataStore.edit { it[selectedKey] = id ?: "" }

    suspend fun saveSchedule(schedule: Schedule) = context.dataStore.edit {
        val list = it.schedules()
        val updated = if (list.any { s -> s.id == schedule.id }) {
            list.map { s -> if (s.id == schedule.id) schedule else s }
        } else {
            list + schedule
        }
        it[schedulesKey] = PacerJson.encodeToString(updated)
        it[selectedKey] = schedule.id
    }

    suspend fun deleteSchedule(id: String) = context.dataStore.edit {
        it[schedulesKey] = PacerJson.encodeToString(it.schedules().filterNot { s -> s.id == id })
        if ((it[selectedKey] ?: Schedule.STARTER_DEFAULT) == id) it[selectedKey] = ""
    }

    /** The schedules once the user changed something; null while they are still the starters. */
    suspend fun ownSchedules(): List<Schedule>? = context.dataStore.data.first().let { p ->
        if (p[schedulesKey] == null) null else p.schedules()
    }

    /** Takes over schedules from the server; one that is already here stays as it is. */
    suspend fun addSchedules(schedules: List<Schedule>) = context.dataStore.edit {
        val usable = schedules.filter { s -> s.isUsable }.distinctBy { s -> s.id }
        if (usable.isEmpty()) return@edit
        val own = if (it[schedulesKey] == null) emptyList() else it.schedules()
        val ids = own.map { s -> s.id }.toSet()
        it[schedulesKey] = PacerJson.encodeToString(own + usable.filter { s -> s.id !in ids })
    }

    suspend fun setClock(value: ClockFormat) = context.dataStore.edit { it[clock] = value.name }

    suspend fun setDateOrder(value: DateOrder) = context.dataStore.edit { it[dateOrder] = value.name }

    suspend fun setFahrenheit(value: Boolean) = context.dataStore.edit { it[fahrenheit] = value }

    suspend fun setWeather(value: Boolean) = context.dataStore.edit { it[weather] = value }

    suspend fun setAutoBreaks(value: Boolean) = context.dataStore.edit { it[autoBreaks] = value }

    suspend fun setHealthConnect(value: Boolean) = context.dataStore.edit { it[healthConnect] = value }

    suspend fun setDebugLog(value: Boolean) = context.dataStore.edit { it[debugLog] = value }

    suspend fun setAlarms(value: AlarmMode) = context.dataStore.edit { it[alarms] = value.name }

    suspend fun setTheme(value: ThemeMode) = context.dataStore.edit { it[theme] = value.name }

    suspend fun setUnits(value: Units) = context.dataStore.edit { it[units] = value.name }

    suspend fun setSpeedDisplay(value: SpeedDisplay) = context.dataStore.edit { it[speedDisplay] = value.name }

    /** Random id for this install, sent with exports and later with sync; not tied to the person. */
    suspend fun deviceId(): String {
        context.dataStore.data.first()[deviceIdKey]?.let { return it }
        val id = java.util.UUID.randomUUID().toString()
        context.dataStore.edit { it[deviceIdKey] = id }
        return id
    }

    /** Whether a new install still has to ask if it should start with demo runs. */
    val demoUnasked: Flow<Boolean> = context.dataStore.data.map { it[demoAsked] != true }.distinctUntilChanged()

    suspend fun setDemoAsked() {
        context.dataStore.edit { it[demoAsked] = true }
    }
}
