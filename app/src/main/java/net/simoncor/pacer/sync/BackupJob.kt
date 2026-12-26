package net.simoncor.pacer.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.database.SQLException
import android.util.Log
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.simoncor.pacer.PacerApplication

/** The automatic backup. Unlike [ServerJob] it needs no connection, unless the folder is one of an app that does. */
class BackupJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as PacerApplication
        work = app.appScope.launch {
            val retry = try {
                Log.i(TAG, "Backed up ${FolderBackup.run(app, onlyChanges = true)} runs")
                false
            } catch (ignored: FolderBackup.NoFolder) {
                // Trying again does not help; the user has to pick a folder.
                false
            } catch (ignored: IOException) {
                true
            } catch (e: SQLException) {
                Log.w(TAG, "The automatic backup failed", e)
                true
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val TAG = "Pacer"
        private const val ID = 2

        /** Several changes shortly after each other, such as a run and then its weather, end up in one backup. */
        private const val SETTLE_MS = 30_000L

        fun schedule(context: Context, online: Boolean) {
            context.getSystemService(JobScheduler::class.java).schedule(
                JobInfo.Builder(ID, ComponentName(context, BackupJob::class.java))
                    .setMinimumLatency(SETTLE_MS)
                    .setRequiredNetworkType(if (online) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_NONE)
                    .build(),
            )
        }

        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(ID)
    }
}
