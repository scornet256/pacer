package net.simoncor.pacer.sync

import android.database.SQLException
import android.net.Uri
import android.util.Log
import android.widget.Toast
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.simoncor.pacer.BuildConfig
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R

/** Export and import from Settings. They belong to the app, not the screen: leaving Settings does not cut them off. */
object Backup {
    private val _busy = MutableStateFlow(false)

    /** An export or import is going on. */
    val busy = _busy.asStateFlow()

    fun export(app: PacerApplication, uri: Uri) = start(app) {
        try {
            val ids = app.runs.ids().iterator()
            val header = ExportHeader(
                exportedAt = Instant.now().toString(),
                deviceId = app.settings.deviceId(),
                appVersion = BuildConfig.VERSION_NAME,
            )
            // "wt" also empties the file, for when an older, longer export is replaced.
            val out = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("no output stream")
            val count = out.use {
                RunExport.write(it, header) {
                    // A run deleted since the list was made is skipped.
                    var run: RunDocument? = null
                    while (run == null && ids.hasNext()) run = app.runs.detail(ids.next())?.let(RunDocument::from)
                    run
                }
            }
            app.resources.getQuantityString(R.plurals.backup_done, count, count)
        } catch (e: IOException) {
            failed(app, e, R.string.backup_failed)
        } catch (e: SecurityException) {
            failed(app, e, R.string.backup_failed)
        }
    }

    fun import(app: PacerApplication, uri: Uri) = start(app) {
        try {
            val result = RunImport.read(
                open = { app.contentResolver.openInputStream(uri) ?: throw IOException("no input stream") },
                existingIds = app.runs.uuids(),
                // Reading is one long blocking call on an IO thread, so each save may block it too.
                save = { run -> runBlocking { app.runs.save(run) } },
            )
            if (result == null) app.getString(R.string.import_not_pacer) else message(app, result)
        } catch (e: IOException) {
            failed(app, e, R.string.import_failed)
        } catch (e: SecurityException) {
            failed(app, e, R.string.import_failed)
        } catch (e: SQLException) {
            failed(app, e, R.string.import_failed)
        }
    }

    private fun message(app: PacerApplication, result: RunImport.Result): String {
        val res = app.resources
        return listOfNotNull(
            res.getQuantityString(R.plurals.import_done, result.imported, result.imported),
            result.duplicates.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.import_duplicates, it, it) },
            result.invalid.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.import_invalid, it, it) },
            app.getString(R.string.import_incomplete).takeIf { !result.complete },
        ).joinToString(" · ")
    }

    private fun failed(app: PacerApplication, error: Exception, message: Int): String {
        Log.w("Pacer", "Backup failed", error)
        return app.getString(message)
    }

    private fun start(app: PacerApplication, work: suspend () -> String) {
        if (!_busy.compareAndSet(expect = false, update = true)) return
        app.appScope.launch(Dispatchers.IO) {
            try {
                val message = work()
                withContext(Dispatchers.Main) { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
            } finally {
                _busy.value = false
            }
        }
    }
}
