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
import net.simoncor.pacer.R
import net.simoncor.pacer.domain.Countries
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

    /** The server is from before routes were sealed, and nothing readable goes there any more. */
    class OldServer : IOException("the server is too old")

    /** Sends what the server does not have yet and returns how many runs that were. */
    suspend fun sync(app: PacerApplication): Int = withServer(app) { client ->
        val key = agreeOnKey(app, client)
        sealReadable(app, client, key)
        app.runs.compareWith(client.runs().map { named(it, key) })
        // Only opened when it is needed: the borders take some memory.
        val countries by lazy { app.resources.openRawResource(R.raw.borders).use(::Countries) }
        var sent = 0
        for (run in app.runs.pendingSync()) {
            // Deleted since the list was made.
            val detail = app.runs.detail(run.id) ?: continue
            try {
                val country = detail.run.country
                    ?: detail.points.firstOrNull()?.let { countries.at(it.position) }
                client.save(run.uuid, SealedRun.of(RunDocument.from(detail), country, key))
                app.runs.markSynced(detail.run)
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

    /** The key of the profile. One without a key gets it here; [NoKey] when this phone has none or the wrong one. */
    private suspend fun agreeOnKey(app: PacerApplication, client: ServerClient): ProfileKey {
        val there = client.status().keyId ?: throw OldServer()
        val here = app.server.current()?.code?.let(ProfileKey::of)
        if (there.isEmpty()) {
            val key = here ?: ProfileKey.new().also { app.server.setCode(it.code, isNew = true) }
            client.saveProof(key.proof)
            return key
        }
        if (here?.id == there) return here
        if (here != null) app.server.forgetCode()
        throw NoKey()
    }

    /** Brings back sealed what the server can still read: runs from before v0.36.0, also those in its trash. */
    private suspend fun sealReadable(app: PacerApplication, client: ServerClient, key: ProfileKey) {
        for (id in client.readable()) {
            try {
                val (run, country) = client.readable(id)
                client.seal(id, SealedRun.of(run, country, key))
            } catch (e: ServerException) {
                // Sealed by another phone or deleted since the list was made, or something about this run.
                if (e.status != HttpURLConnection.HTTP_NOT_FOUND && e.status != HTTP_UNPROCESSABLE) throw e
                Log.w(TAG, "Run $id is not sealed", e)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Run $id cannot be sealed", e)
            }
        }
        app.server.setAllSealed()
    }

    /** With the name that is in the box; one that does not open counts as a run without a name. */
    private fun named(run: ListedRun, key: ProfileKey): ServerRun = try {
        ServerRun(run.id, run.place?.let { SealedRun.place(key, run.id, it).name }, run.namedAt)
    } catch (e: IOException) {
        Log.w(TAG, "No name for run ${run.id}", e)
        ServerRun(run.id)
    }

    private fun ServerClient.ids(): Set<String> = runs().map { it.id }.toSet()

    /** The ids of runs on the server that are not on this phone. */
    suspend fun missing(app: PacerApplication): Set<String> =
        withServer(app) { client -> client.ids() - app.runs.uuids() }

    /** Gets the runs that are not on this phone, and returns how many. */
    suspend fun restore(app: PacerApplication): Int = withServer(app) { client ->
        val key = agreeOnKey(app, client)
        sealReadable(app, client, key)
        var restored = 0
        for (id in client.ids() - app.runs.uuids()) {
            val run = try {
                RunImport.toRecordedRun(client.run(id).open(key, id))
            } catch (e: ServerException) {
                throw e
            } catch (e: IOException) {
                Log.w(TAG, "Run $id does not open", e)
                continue
            } catch (e: OutOfMemoryError) {
                // Only this run was too large, and it is let go of here.
                Log.w(TAG, "Run $id does not fit in memory", e)
                continue
            }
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
                val box = given?.let { boxed(lock, scan, it) }
                val connected = app.server.current()?.let { it.base == link.base && !it.refused } == true
                // Kept before the server hears of it, so that it is not lost with the answer.
                if (connected && isNew) app.server.setCode(given.code, isNew = true)

                val done = ServerClient(link.base, key).confirm(
                    Confirmation(
                        scan.ticket,
                        code,
                        phoneName(app),
                        box = box,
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

    internal fun boxed(lock: LinkLock, scan: Scan, key: ProfileKey): String = try {
        lock.give(scan.publicKey, key.code)
    } catch (e: GeneralSecurityException) {
        throw IOException("the browser has no usable public key", e)
    }

    internal fun taken(lock: LinkLock, scan: Scan, done: Confirmed): String = try {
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
