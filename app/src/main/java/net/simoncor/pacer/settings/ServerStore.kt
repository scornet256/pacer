package net.simoncor.pacer.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The server this phone is paired with. [refused]: it does not know this phone any more. */
data class Server(
    val base: String,
    val key: String,
    val name: String,
    val lastSync: Long? = null,
    val refused: Boolean = false,
)

private val Context.serverStore by preferencesDataStore(name = "server")

/** Apart from the other settings, because the key has to stay out of Google's cloud backup of the phone. */
class ServerStore(private val context: Context) {
    private val base = stringPreferencesKey("base")
    private val key = stringPreferencesKey("key")
    private val name = stringPreferencesKey("name")
    private val lastSync = longPreferencesKey("last_sync")
    private val refused = booleanPreferencesKey("refused")
    private val formerBase = stringPreferencesKey("former_base")
    private val formerKey = stringPreferencesKey("former_key")

    /** Null when no server is paired. */
    val server: Flow<Server?> = context.serverStore.data.map { p ->
        Server(
            base = p[base] ?: return@map null,
            key = p[key] ?: return@map null,
            name = p[name].orEmpty(),
            lastSync = p[lastSync],
            refused = p[refused] ?: false,
        )
    }

    suspend fun current(): Server? = server.first()

    /** The key for the server at [address]; after disconnecting that is the old one, which leads back to the same runs. */
    suspend fun keyFor(address: String): String? {
        val p = context.serverStore.data.first()
        return when (address) {
            p[base] -> p[key]?.takeIf { p[refused] != true }
            p[formerBase] -> p[formerKey]
            else -> null
        }
    }

    suspend fun set(server: Server) = context.serverStore.edit {
        it.clear()
        it[base] = server.base
        it[key] = server.key
        it[name] = server.name
    }

    suspend fun setSynced(at: Long) = context.serverStore.edit {
        it[lastSync] = at
        it[refused] = false
    }

    suspend fun setRefused() = context.serverStore.edit { it[refused] = true }

    /** Disconnects, but remembers the way back. */
    suspend fun leave() = context.serverStore.edit {
        val from = it[base]
        val old = it[key]
        it.clear()
        if (from != null && old != null) {
            it[formerBase] = from
            it[formerKey] = old
        }
    }
}
