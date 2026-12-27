package net.simoncor.pacer.sync

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.security.GeneralSecurityException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.seal.LinkLock
import net.simoncor.pacer.seal.ProfileKey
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
        agreeOnKey(app, client)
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

    /** Gives a profile without a key one, and notices when this phone has the wrong one. */
    private suspend fun agreeOnKey(app: PacerApplication, client: ServerClient) {
        val there = client.status().keyId ?: return
        val here = app.server.current()?.code?.let(ProfileKey::of)
        if (there.isEmpty()) {
            val key = here ?: ProfileKey.new().also { app.server.setCode(it.code, isNew = true) }
            client.saveProof(key.proof)
        } else if (here != null && here.id != there) {
            app.server.forgetCode()
        }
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

    /** The profile has a key already, and this phone does not have it. */
    class NoKey : IOException("this phone does not have the key of its profile")

    /** After the QR code of [link] was scanned: what it is for, and a ticket to confirm it with. */
    suspend fun scan(app: PacerApplication, link: ServerLink, lock: LinkLock): Scan = withContext(Dispatchers.IO) {
        // The key goes to its own server only, whatever address is in a QR code.
        val key = app.server.keyFor(link.base)
        val code = app.server.codeFor(link.base)
        val scan = ServerClient(link.base, key).scan(link.token, lock.publicKey, needsKey = key != null && code == null)
        if (scan.phoneGives && scan.keyId.isNotEmpty() && code == null) throw NoKey()
        scan
    }

    /**
     * Sends the typed [code]. Returns whether that connected this phone; if not, it only logged a browser in, or got the
     * key of its profile.
     */
    suspend fun confirm(app: PacerApplication, link: ServerLink, lock: LinkLock, scan: Scan, code: String): Boolean =
        this.lock.withLock {
            withContext(Dispatchers.IO) {
                val key = app.server.keyFor(link.base)
                val known = app.server.codeFor(link.base)
                val given = if (scan.phoneGives) known?.let(ProfileKey::of) ?: ProfileKey.new() else null
                val isNew = given != null && known == null
                val connected = app.server.current()?.let { it.base == link.base && !it.refused } == true
                // Kept before the server hears of it, so that it is not lost with the answer.
                if (connected && isNew) app.server.setCode(given.code, isNew = true)

                val done = ServerClient(link.base, key).confirm(
                    Confirmation(
                        scan.ticket,
                        code,
                        phoneName(app),
                        box = given?.let { lock.give(scan.publicKey, it.code) },
                        proof = given?.proof,
                    ),
                )
                val recovery = given?.code ?: taken(lock, scan, done)
                if (connected && done.key == null) {
                    if (given == null) app.server.setCode(recovery)
                    return@withContext false
                }
                // Without a new key the server never heard that this phone disconnected, so the old one still works.
                val newKey = done.key ?: key ?: throw IOException("the server gave no key")
                app.server.set(Server(link.base, newKey, done.server, code = recovery, codeIsNew = isNew))
                // Another server may miss runs that the last one had.
                app.runs.resetSync()
                try {
                    app.settings.addSchedules(ServerClient(link.base, newKey).schedules())
                } catch (e: IOException) {
                    Log.w(TAG, "The schedules on the server were not read", e)
                }
                true
            }
        }

    private fun taken(lock: LinkLock, scan: Scan, done: Confirmed): String = try {
        val code = lock.take(scan.publicKey, done.box ?: throw IOException("the browser gave no key"))
        ProfileKey.of(code)?.code ?: throw IOException("the browser gave something else than a key")
    } catch (e: GeneralSecurityException) {
        throw IOException("the key of the browser does not open", e)
    }

    /** Takes a typed recovery [code]; false when it is not the one of this profile. */
    suspend fun recover(app: PacerApplication, code: ProfileKey): Boolean = withServer(app) { client ->
        val right = client.status().keyId == code.id
        if (right) app.server.setCode(code.code)
        right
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
