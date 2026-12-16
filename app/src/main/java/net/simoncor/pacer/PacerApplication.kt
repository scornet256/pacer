package net.simoncor.pacer

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.simoncor.pacer.data.PacerDatabase
import net.simoncor.pacer.data.RunRepository
import net.simoncor.pacer.demo.DemoRuns
import net.simoncor.pacer.domain.LatLon
import net.simoncor.pacer.settings.SettingsRepository
import net.simoncor.pacer.tracking.Checkpoints
import net.simoncor.pacer.tracking.DebugTrace
import net.simoncor.pacer.update.Updater
import org.json.JSONArray
import org.maplibre.android.MapLibre

class PacerApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val runs: RunRepository by lazy { RunRepository(PacerDatabase.create(this).runDao()) }
    val settings: SettingsRepository by lazy { SettingsRepository(this) }

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        Updater.cleanup(this)
        appScope.launch { if (settings.claimDemoSeed()) addDemoRuns() }
        // A run from a process that was killed mid-run; the service never outlives its process.
        appScope.launch {
            Checkpoints.recover(this@PacerApplication)?.let {
                runs.save(it)
                DebugTrace.append(
                    DebugTrace.dir(this@PacerApplication),
                    it.startTime,
                    "recovered",
                    mapOf("points" to it.points.size, "end" to it.endTime),
                )
            }
        }
        // A crash during a run with the debug log on lands in that log first.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            DebugTrace.current?.let {
                try {
                    it.event("crash", mapOf("thread" to thread.name, "error" to error.stackTraceToString()))
                    it.flush()
                } catch (ignored: Throwable) {
                    // Best effort: the crash itself still goes to the previous handler below.
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    suspend fun addDemoRuns() {
        demoRuns().defaults().forEach { runs.save(it) }
    }

    private fun demoRuns(): DemoRuns {
        val json = resources.openRawResource(R.raw.demo_loop).bufferedReader().use { it.readText() }
        val array = JSONArray(json)
        return DemoRuns(
            List(array.length()) {
                array.getJSONArray(it).let { p -> LatLon(p.getDouble(0), p.getDouble(1)) }
            },
        )
    }
}
