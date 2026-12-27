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

/** The automatic sync. Android runs it once there is a connection, and again later when it failed. */
class ServerJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as PacerApplication
        work = app.appScope.launch {
            val retry = try {
                Log.i(TAG, "Synced, ${ServerSync.sync(app)} runs sent")
                false
            } catch (e: ServerSync.NotPaired) {
                // Trying again does not help; Settings asks the user to pair again.
                Log.w(TAG, "Sync stopped", e)
                false
            } catch (e: ServerSync.NoKey) {
                // Settings asks for the recovery code.
                Log.w(TAG, "Sync stopped", e)
                false
            } catch (e: IOException) {
                Log.w(TAG, "Sync failed, trying again later", e)
                true
            } catch (e: SQLException) {
                // Such as a full phone.
                Log.w(TAG, "Sync failed, trying again later", e)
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
        private const val ID = 1

        fun schedule(context: Context) {
            context.getSystemService(JobScheduler::class.java).schedule(
                JobInfo.Builder(ID, ComponentName(context, ServerJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build(),
            )
        }

        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(ID)
    }
}
