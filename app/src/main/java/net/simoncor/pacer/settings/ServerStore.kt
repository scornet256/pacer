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

    suspend fun clear() = context.serverStore.edit { it.clear() }
}
