package net.simoncor.pacer.sync

import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import android.util.Log
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.simoncor.pacer.BuildConfig
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.settings.BackupProblem
import net.simoncor.pacer.settings.Keep
import net.simoncor.pacer.settings.phoneDateOrder

/** The automatic backup to a folder the user picked; it has nothing to do with the server. */
object FolderBackup {
    /** The folder is gone, or Pacer may not use it any more. */
    class NoFolder : IOException("the backup folder cannot be reached")

    private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val one = Mutex()

    /** Plans a backup whenever the runs are not the ones in the last backup. Does not return. */
    suspend fun watch(app: PacerApplication) = combine(app.runs.backupMark, app.backup.state) { runs, state ->
        // Without the problem and the time: a backup that failed has its own next try.
        state.folder?.takeIf { runs != null && runs != state.mark }?.let { Triple(it, runs, state.mark) }
    }.distinctUntilChanged().collect { plan ->
        if (plan != null) BackupJob.schedule(app, online = PickedFolder(app, plan.first.toUri()).remote)
    }

    /**
     * Makes one now. Returns the number of runs in it: 0 when nothing was written, because there are no runs or, with
     * [onlyChanges], because the last backup has the same ones.
     */
    suspend fun run(app: PacerApplication, onlyChanges: Boolean = false): Int = one.withLock {
        withContext(Dispatchers.IO) {
            val state = app.backup.current()
            val folder = PickedFolder(app, (state.folder ?: return@withContext 0).toUri())
            // An empty phone must not replace a backup that has runs.
            val mark = app.runs.backupMark.first() ?: return@withContext 0
            if (onlyChanges && mark == state.mark) return@withContext 0
            try {
                if (!folder.reachable()) throw NoFolder()
                val file = File(app.cacheDir, "backup.json.gz")
                try {
                    val count = GZIPOutputStream(file.outputStream()).use { export(app, it, app.runs.ownIds()) }
                    BackupFiles.publish(folder, file, state.keep, LocalDate.now())
                    app.backup.setDone(System.currentTimeMillis(), mark)
                    BackupNotice.cancel(app)
                    count
                } finally {
                    file.delete()
                }
            } catch (e: IOException) {
                Log.w("Pacer", "The automatic backup failed", e)
                val problem = when {
                    e is NoFolder -> BackupProblem.NO_FOLDER
                    folder.remote -> BackupProblem.OTHER_APP
                    else -> BackupProblem.FAILED
                }
                val times = app.backup.setProblem(problem)
                if (times == if (e is NoFolder) 1 else PATIENCE) BackupNotice.show(app, problem)
                throw e
            }
        }
    }

    /** Writes the runs with these [ids] as an export. */
    suspend fun export(app: PacerApplication, out: OutputStream, ids: List<Long>): Int {
        val header = ExportHeader(
            exportedAt = Instant.now().toString(),
            deviceId = app.settings.deviceId(),
            appVersion = BuildConfig.VERSION_NAME,
            units = ExportUnits.from(app.settings.settings.first(), DateFormat.is24HourFormat(app), phoneDateOrder()),
        )
        val left = ids.iterator()
        return RunExport.write(out, header) {
            // A run deleted since the list was made is skipped.
            var run: RunDocument? = null
            while (run == null && left.hasNext()) run = app.runs.detail(left.next())?.let(RunDocument::from)
            run
        }
    }

    /** Uses the folder at [uri] from now on; the first backup follows by itself. */
    suspend fun use(app: PacerApplication, uri: Uri) {
        val before = app.backup.current().folder
        app.backup.setFolder(uri.toString())
        if (before != null && before != uri.toString()) release(app, before.toUri())
        BackupNotice.cancel(app)
    }

    suspend fun turnOff(app: PacerApplication) {
        BackupJob.cancel(app)
        val before = app.backup.current().folder ?: return
        app.backup.setFolder(null)
        release(app, before.toUri())
        BackupNotice.cancel(app)
    }

    /** Without this Android forgets the permission when the phone restarts. */
    fun hold(app: PacerApplication, uri: Uri) = app.contentResolver.takePersistableUriPermission(uri, ACCESS)

    fun release(app: PacerApplication, uri: Uri) = try {
        app.contentResolver.releasePersistableUriPermission(uri, ACCESS)
    } catch (ignored: SecurityException) {
        // Android already took it away.
    }

    /** A backup that is in the folder already, with [runs] that are not on this phone. */
    data class Found(val file: Uri, val runs: Int)

    suspend fun find(app: PacerApplication, uri: Uri): Found? = withContext(Dispatchers.IO) {
        val folder = PickedFolder(app, uri)
        val files = folder.files()
        val name = BackupFiles.newest(files.map { it.name }) ?: return@withContext null
        val file = folder.uri(files.first { it.name == name })
        val result = RunImport.read(
            open = { app.contentResolver.openInputStream(file) ?: throw IOException("no input stream") },
            existingIds = app.runs.uuids(),
            save = {},
        )
        result?.imported?.takeIf { it > 0 }?.let { Found(file, it) }
    }

    /** How many days go away when only [keep] stay. The single file does not count: its runs are in the new one. */
    suspend fun outdated(app: PacerApplication, keep: Keep): Int = withContext(Dispatchers.IO) {
        val folder = PickedFolder(app, (app.backup.current().folder ?: return@withContext 0).toUri())
        val name = BackupFiles.name(keep, LocalDate.now())
        BackupFiles.outdated(folder.files().map { it.name }, keep, name).count { it != BackupFiles.LATEST }
    }

    /** Looks whether the folder is still there, for Settings. */
    suspend fun check(app: PacerApplication) = withContext(Dispatchers.IO) {
        val state = app.backup.current()
        val folder = state.folder ?: return@withContext
        val reachable = PickedFolder(app, folder.toUri()).reachable()
        if (!reachable && state.problem != BackupProblem.NO_FOLDER) app.backup.setProblem(BackupProblem.NO_FOLDER)
        if (reachable && state.problem == BackupProblem.NO_FOLDER) app.backup.clearProblem()
    }

    /** After this many failures in a row it is worth a notification. */
    private const val PATIENCE = 3
}
