package net.simoncor.pacer

import android.app.Application
import android.database.SQLException
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.simoncor.pacer.data.PacerDatabase
import net.simoncor.pacer.data.RunRepository
import net.simoncor.pacer.demo.DemoRuns
import net.simoncor.pacer.health.HealthConnect
import net.simoncor.pacer.settings.BackupStore
import net.simoncor.pacer.settings.ServerStore
import net.simoncor.pacer.settings.SettingsRepository
import net.simoncor.pacer.sync.FolderBackup
import net.simoncor.pacer.sync.ServerJob
import net.simoncor.pacer.sync.WeatherLookup
import net.simoncor.pacer.tracking.DebugTrace
import net.simoncor.pacer.tracking.RunJournal
import net.simoncor.pacer.update.Updater

class PacerApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val runs: RunRepository by lazy { RunRepository(PacerDatabase.create(this).runDao()) }
    val settings: SettingsRepository by lazy { SettingsRepository(this) }
    val server: ServerStore by lazy { ServerStore(this) }
    val backup: BackupStore by lazy { BackupStore(this) }

    /** True while the demo runs are being added or removed. */
    val demoBusy = MutableStateFlow(false)
    private val weather by lazy { WeatherLookup(runs) }

    override fun onCreate() {
        super.onCreate()
        Updater.cleanup(this)
        // Runs from a process that was killed mid-run; the service never outlives its process. Listed here, before a
        // new run can start its own journal.
        val leftBehind = RunJournal.leftBehind(filesDir)
        RunJournal.write(appScope) {
            leftBehind.forEach { recover(it) }
            shareRuns()
            syncRuns()
        }
        appScope.launch { runs.fillCountries { resources.openRawResource(R.raw.borders) } }
        appScope.launch { FolderBackup.watch(this@PacerApplication) }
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

    /** Sends runs that are waiting to Health Connect, apart from whatever the caller goes on with. */
    fun shareRuns() {
        appScope.launch { HealthConnect.share(this@PacerApplication, runs) }
    }

    /** Looks up the weather of runs that have none yet, unless that is turned off. */
    fun addWeather() {
        appScope.launch(Dispatchers.IO) {
            if (!settings.settings.first().weather) return@launch
            weather.fill()
            syncRuns() // the server does not look it up
        }
    }

    /** Plans a sync when there is a server and something to send, or something there that is not sealed yet. */
    suspend fun syncRuns() {
        val paired = server.current() ?: return
        if (!paired.refused && (!paired.allSealed || runs.pendingSync().isNotEmpty())) ServerJob.schedule(this)
    }

    /** Saves the run in [journal]; the journal stays for the next start when that fails. */
    private suspend fun recover(journal: RunJournal) {
        try {
            val run = journal.read()?.takeIf { it.worthKeeping }
            if (run != null) {
                runs.save(run, toHealth = settings.settings.first().healthConnect)
                DebugTrace.append(
                    DebugTrace.dir(this),
                    run.startTime,
                    "recovered",
                    mapOf("points" to run.points.size, "end" to run.endTime),
                )
            }
            journal.delete()
        } catch (e: IOException) {
            Log.e("Pacer", "Recovering a run failed", e)
        } catch (e: SQLException) {
            Log.e("Pacer", "Recovering a run failed", e)
        }
    }

    /** Adds the demo runs, or removes them all. */
    fun setDemoRuns(present: Boolean) {
        if (!demoBusy.compareAndSet(expect = false, update = true)) return
        // Not in the scope of a screen: leaving that would stop halfway.
        appScope.launch(Dispatchers.IO) {
            try {
                if (present) {
                    val file = { resources.openRawResource(R.raw.demo_runs) }
                    DemoRuns.read(file, System.currentTimeMillis()) { run -> runBlocking { runs.save(run) } }
                } else {
                    runs.deleteDemoRuns()
                }
            } finally {
                demoBusy.value = false
            }
        }
    }
}
