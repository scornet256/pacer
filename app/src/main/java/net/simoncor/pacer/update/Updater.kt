package net.simoncor.pacer.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.simoncor.pacer.ui.settings.USER_AGENT

/** Where the in-app update is: idle, downloading (0..1), handed to Android, or failed. */
sealed interface UpdateState {
    data object Idle : UpdateState

    data class Downloading(val progress: Float) : UpdateState

    data object Installing : UpdateState

    data class Failed(val reason: Reason) : UpdateState
}

enum class Reason { DOWNLOAD, INSTALL }

/**
 * Downloads a release APK into the cache and installs it with [PackageInstaller]. Android only accepts it when it is
 * signed with the same key as the installed app; the file is removed after the attempt and again at the next start.
 */
object Updater {
    private const val TAG = "Updater"
    private const val TIMEOUT_MS = 15_000
    private const val ACTION_RESULT = "net.simoncor.pacer.UPDATE_RESULT"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = _state.asStateFlow()

    private fun dir(context: Context) = File(context.cacheDir, "update")

    /** Removes a downloaded APK left behind by an update that finished, failed or was cancelled. */
    fun cleanup(context: Context) {
        dir(context).deleteRecursively()
    }

    /** False until the user allows "Install unknown apps" for Pacer. */
    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun start(context: Context, url: String, size: Long) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch {
            _state.value = UpdateState.Downloading(0f)
            val file = try {
                download(app, url, size)
            } catch (e: IOException) {
                Log.w(TAG, "download failed", e)
                cleanup(app)
                _state.value = UpdateState.Failed(Reason.DOWNLOAD)
                return@launch
            }
            _state.value = UpdateState.Installing
            try {
                install(app, file)
            } catch (e: IOException) {
                Log.w(TAG, "install failed", e)
                failed(app)
            } catch (e: SecurityException) {
                Log.w(TAG, "install refused", e)
                failed(app)
            }
        }
    }

    internal fun failed(context: Context) {
        cleanup(context)
        _state.value = UpdateState.Failed(Reason.INSTALL)
    }

    /** Done or cancelled at Android's prompt: back to the plain button. */
    internal fun cancelled(context: Context) {
        cleanup(context)
        _state.value = UpdateState.Idle
    }

    private fun download(context: Context, url: String, size: Long): File {
        val file = File(dir(context).apply { mkdirs() }, "pacer.apk")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("User-Agent", USER_AGENT)
        try {
            if (connection.responseCode !=
                HttpURLConnection.HTTP_OK
            ) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            val total = if (size > 0) size else connection.contentLengthLong
            var read = 0L
            connection.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        read += n
                        if (total > 0) _state.value = UpdateState.Downloading((read.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
            if (size > 0 && read != size) throw IOException("got $read of $size bytes")
        } finally {
            connection.disconnect()
        }
        return file
    }

    private fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(file.length())
            // Skips Android's prompt once Pacer installed itself before; the first time it still asks.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("pacer.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, UpdateReceiver::class.java).setAction(ACTION_RESULT)
            val pending = PendingIntent.getBroadcast(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
        }
        // The session holds its own copy now.
        cleanup(context)
    }
}

/** Android's answer to an install session: show its prompt, or note why it failed. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val prompt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                prompt?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            // A self-update ends this process; the new version opens fresh.
            PackageInstaller.STATUS_SUCCESS -> Updater.cancelled(context)
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.cancelled(context)
            else -> {
                Log.w("Updater", "install status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Updater.failed(context)
            }
        }
    }
}
