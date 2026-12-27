package net.simoncor.pacer.sync

import android.database.SQLException
import android.net.Uri
import android.util.Log
import android.widget.Toast
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R

/** Export, import and sync from Settings. They belong to the app, not the screen: leaving Settings does not cut them off. */
object Backup {
    private val _busy = MutableStateFlow(false)

    /** One of them is going on. */
    val busy = _busy.asStateFlow()

    fun export(app: PacerApplication, uri: Uri) = start(app) {
        try {
            // "wt" also empties the file, for when an older, longer export is replaced.
            val out = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("no output stream")
            val count = out.use { FolderBackup.export(app, it, app.runs.ids()) }
            app.resources.getQuantityString(R.plurals.backup_done, count, count)
        } catch (e: IOException) {
            failed(app, e, R.string.backup_failed)
        } catch (e: SecurityException) {
            failed(app, e, R.string.backup_failed)
        }
    }

    /** [then] follows when the whole file was read. */
    fun import(app: PacerApplication, uri: Uri, then: suspend () -> Unit = {}) = start(app) {
        try {
            val result = RunImport.read(
                open = { app.contentResolver.openInputStream(uri) ?: throw IOException("no input stream") },
                existingIds = app.runs.uuids(),
                // Reading is one long blocking call on an IO thread, so each save may block it too.
                save = { run -> runBlocking { app.runs.save(run) } },
            )
            app.syncRuns()
            app.addWeather()
            if (result?.complete == true) then()
            if (result == null) app.getString(R.string.import_not_pacer) else message(app, result)
        } catch (e: IOException) {
            failed(app, e, R.string.import_failed)
        } catch (e: SecurityException) {
            failed(app, e, R.string.import_failed)
        } catch (e: SQLException) {
            failed(app, e, R.string.import_failed)
        }
    }

    /** The automatic backup, but now. */
    fun toFolder(app: PacerApplication) = start(app) {
        try {
            val count = FolderBackup.run(app)
            if (count == 0) {
                app.getString(R.string.auto_backup_none)
            } else {
                app.resources.getQuantityString(R.plurals.auto_backup_done, count, count)
            }
        } catch (e: FolderBackup.NoFolder) {
            failed(app, e, R.string.auto_backup_no_folder)
        } catch (e: IOException) {
            failed(app, e, R.string.auto_backup_failed)
        } catch (e: SQLException) {
            failed(app, e, R.string.auto_backup_failed)
        }
    }

    fun sync(app: PacerApplication) = start(app) {
        server(app, R.string.server_sync_failed) {
            val sent = ServerSync.sync(app)
            if (sent == 0) {
                app.getString(R.string.server_up_to_date)
            } else {
                app.resources.getQuantityString(R.plurals.server_sent, sent, sent)
            }
        }
    }

    /** Gets the runs from the server that are not on this phone. */
    fun restore(app: PacerApplication) = start(app) {
        server(app, R.string.server_restore_failed) {
            val count = ServerSync.restore(app)
            app.addWeather()
            app.resources.getQuantityString(R.plurals.server_restored, count, count)
        }
    }

    private suspend fun server(app: PacerApplication, message: Int, work: suspend () -> String): String = try {
        work()
    } catch (e: ServerSync.NotPaired) {
        failed(app, e, R.string.server_refused)
    } catch (e: ServerSync.NoKey) {
        failed(app, e, R.string.server_sync_no_key)
    } catch (e: ServerSync.OldServer) {
        failed(app, e, R.string.server_too_old)
    } catch (e: IOException) {
        failed(app, e, message)
    } catch (e: SQLException) {
        failed(app, e, message)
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
