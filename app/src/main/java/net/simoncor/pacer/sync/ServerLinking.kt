package net.simoncor.pacer.sync

import android.util.Log
import android.widget.Toast
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.simoncor.pacer.PacerApplication
import net.simoncor.pacer.R
import net.simoncor.pacer.seal.LinkLock
import net.simoncor.pacer.ui.mayUseLocalNetwork

/**
 * Pairing with a server, or logging a browser in: a QR code was scanned, the browser now shows 6 digits, and the user
 * types them here. Belongs to the app, so looking up the digits in a browser on the same phone does not end it.
 */
object ServerLinking {
    /** The digits to type; [mistakes] so far, [busy] while the server looks at them. */
    data class Ask(
        val link: ServerLink,
        val lock: LinkLock,
        val scan: Scan,
        val mistakes: Int = 0,
        val busy: Boolean = false,
    )

    private val _ask = MutableStateFlow<Ask?>(null)
    val ask = _ask.asStateFlow()

    private val _connecting = MutableStateFlow(false)

    /** Waiting for the server's answer to a scan. */
    val connecting = _connecting.asStateFlow()

    /** A link that another app opened Pacer with, until it is picked up. */
    val incoming = MutableStateFlow<String?>(null)

    /** Starts with the [text] of a QR code. */
    fun open(app: PacerApplication, text: String) {
        app.appScope.launch {
            val link = ServerLink.parse(text)
            val paired = app.server.current()?.takeIf { !it.refused }
            if (link == null) {
                say(app, R.string.server_not_a_code)
                return@launch
            }
            if (paired != null && paired.base != link.base) {
                say(app, R.string.server_another)
                return@launch
            }
            _connecting.value = true
            try {
                val lock = LinkLock(link.secret)
                _ask.value = Ask(link, lock, ServerSync.scan(app, link, lock))
            } catch (e: IOException) {
                Log.w("Pacer", "Scanning a server code failed", e)
                say(app, message(app, e))
            } finally {
                _connecting.value = false
            }
        }
    }

    fun type(app: PacerApplication, code: String) {
        val now = _ask.value ?: return
        if (now.busy) return
        _ask.value = now.copy(busy = true)
        app.appScope.launch {
            try {
                val connected = ServerSync.confirm(app, now.link, now.lock, now.scan, code)
                _ask.value = null
                when {
                    connected -> Backup.sync(app)
                    now.scan.phoneGives -> say(app, R.string.server_logged_in)
                    else -> say(app, R.string.server_has_key)
                }
            } catch (e: IOException) {
                Log.w("Pacer", "Confirming a server code failed", e)
                if (e is ServerException && e.error == "wrong_code") {
                    _ask.value = now.copy(mistakes = now.mistakes + 1)
                } else {
                    _ask.value = null
                    say(app, message(app, e))
                }
            }
        }
    }

    fun cancel() {
        _ask.value = null
    }

    private fun message(app: PacerApplication, e: IOException): Int = when {
        e is ServerSync.NoKey || e is ServerException && e.error == "other_key" -> R.string.server_no_key
        e !is ServerException && !mayUseLocalNetwork(app) -> R.string.server_local_network
        e !is ServerException -> R.string.server_unreachable
        e.status == HttpURLConnection.HTTP_GONE -> R.string.server_expired
        e.error == "same_profile" -> R.string.server_already
        e.error == "not_paired" -> R.string.server_not_paired
        else -> R.string.server_failed
    }

    private suspend fun say(app: PacerApplication, message: Int) = withContext(Dispatchers.Main) {
        Toast.makeText(app, message, Toast.LENGTH_LONG).show()
    }
}
