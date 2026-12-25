package net.simoncor.pacer.sync

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.settings.Server

/**
 * Keeps the paired server up to date with the runs and schedules on this phone. It only ever sends, apart from the names
 * runs got on the website; getting runs back happens when asked for, with [restore].
 */
object ServerSync {
    private const val TAG = "Pacer"

    private val lock = Mutex()

    /** This phone is not paired, or the server does not know it any more. */
    class NotPaired : IOException("not paired with a server")

    /** Sends what the server does not have yet and returns how many runs that were. */
    suspend fun sync(app: PacerApplication): Int = withServer(app) { client ->
        app.runs.compareWith(client.runs())
        var sent = 0
        for (run in app.runs.pendingSync()) {
            // Deleted since the list was made.
            val detail = app.runs.detail(run.id) ?: continue
            try {
                client.save(RunDocument.from(detail))
                app.runs.markSynced(run.uuid)
                sent++
            } catch (e: ServerException) {
                when (e.status) {
                    // Deleted on the website: it stays on the phone, and is not sent again.
                    HttpURLConnection.HTTP_GONE -> app.runs.markLocal(run.uuid)
                    // Something about this run; the others can still go.
                    HTTP_UNPROCESSABLE, HttpURLConnection.HTTP_ENTITY_TOO_LARGE ->
                        Log.w(TAG, "The server refused run ${run.uuid}", e)
                    else -> throw e
                }
            }
        }
        app.settings.ownSchedules()?.let(client::saveSchedules)
        app.server.setSynced(System.currentTimeMillis())
        sent
    }

    private fun ServerClient.ids(): Set<String> = runs().map { it.id }.toSet()

    /** The ids of runs on the server that are not on this phone. */
    suspend fun missing(app: PacerApplication): Set<String> =
        withServer(app) { client -> client.ids() - app.runs.uuids() }

    /** Gets the runs that are not on this phone, and returns how many. */
    suspend fun restore(app: PacerApplication): Int = withServer(app) { client ->
        var restored = 0
        for (id in client.ids() - app.runs.uuids()) {
            val run = RunImport.toRecordedRun(client.run(id))
            if (run == null) {
                Log.w(TAG, "Run $id from the server does not convert")
                continue
            }
            app.runs.save(run, synced = true)
            restored++
        }
        restored
    }

    /** After the QR code of [link] was scanned: what it is for, and a ticket to confirm it with. */
    suspend fun scan(app: PacerApplication, link: ServerLink): Scan = withContext(Dispatchers.IO) {
        // The key goes to its own server only, whatever address is in a QR code.
        ServerClient(link.base, app.server.keyFor(link.base)).scan(link.token)
    }

    /** Sends the typed [code]. Returns whether that connected this phone; if not, it only logged a browser in. */
    suspend fun confirm(app: PacerApplication, link: ServerLink, scan: Scan, code: String): Boolean =
        withContext(Dispatchers.IO) {
            val key = app.server.keyFor(link.base)
            val done = ServerClient(link.base, key).confirm(scan.ticket, code, phoneName(app))
            if (scan.isLogin && app.server.current()?.refused == false) return@withContext false
            // Without a new key the server never heard that this phone disconnected, so the old one still works.
            val newKey = done.key ?: key ?: throw IOException("the server gave no key")
            app.server.set(Server(link.base, newKey, done.server))
            // Another server may miss runs that the last one had.
            app.runs.resetSync()
            try {
                app.settings.addSchedules(ServerClient(link.base, newKey).schedules())
            } catch (e: IOException) {
                Log.w(TAG, "The schedules on the server were not read", e)
            }
            true
        }

    /** Ends the connection, and tells the server when it can be reached. Scanning its QR code again brings it back. */
    suspend fun disconnect(app: PacerApplication) = lock.withLock {
        withContext(Dispatchers.IO) {
            val server = app.server.current() ?: return@withContext
            try {
                ServerClient(server.base, server.key).unpair()
            } catch (e: IOException) {
                Log.w(TAG, "The server still lists this phone", e)
            }
            app.server.leave()
        }
    }

    private suspend fun <T> withServer(app: PacerApplication, work: suspend (ServerClient) -> T): T = lock.withLock {
        withContext(Dispatchers.IO) {
            val server = app.server.current() ?: throw NotPaired()
            try {
                work(ServerClient(server.base, server.key))
            } catch (e: ServerException) {
                if (e.status != HttpURLConnection.HTTP_UNAUTHORIZED) throw e
                app.server.setRefused()
                throw NotPaired()
            }
        }
    }

    /** The name the user gave the phone, for the list of phones on the website. */
    private fun phoneName(context: Context): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL

    private const val HTTP_UNPROCESSABLE = 422
}
