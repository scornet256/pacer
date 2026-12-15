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
import org.json.JSONArray
import org.maplibre.android.MapLibre

class PacerApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val runs: RunRepository by lazy { RunRepository(PacerDatabase.create(this).runDao()) }
    val settings: SettingsRepository by lazy { SettingsRepository(this) }

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        appScope.launch { if (settings.claimDemoSeed()) addDemoRuns() }
        // A run from a process that was killed mid-run; the service never outlives its process.
        appScope.launch { Checkpoints.recover(this@PacerApplication)?.let { runs.save(it) } }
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
