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
    /** The recovery code of the profile, null until this phone has it. */
    val code: String? = null,
    /** This phone made that code, and the user did not see it yet. */
    val codeIsNew: Boolean = false,
    /** The server has no runs left from before routes were sealed. */
    val allSealed: Boolean = false,
)

private val Context.serverStore by preferencesDataStore(name = "server")

/** Apart from the other settings, because the key has to stay out of Google's cloud backup of the phone. */
class ServerStore(private val context: Context) {
    private val base = stringPreferencesKey("base")
    private val key = stringPreferencesKey("key")
    private val name = stringPreferencesKey("name")
    private val lastSync = longPreferencesKey("last_sync")
    private val refused = booleanPreferencesKey("refused")
    private val code = stringPreferencesKey("code")
    private val codeIsNew = booleanPreferencesKey("code_is_new")
    private val allSealed = booleanPreferencesKey("all_sealed")
    private val formerCode = stringPreferencesKey("former_code")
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
            code = p[code],
            codeIsNew = p[codeIsNew] ?: false,
            allSealed = p[allSealed] ?: false,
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

    /** The recovery code that goes with [keyFor]. */
    suspend fun codeFor(address: String): String? {
        val p = context.serverStore.data.first()
        return when (address) {
            p[base] -> p[code]
            p[formerBase] -> p[formerCode]
            else -> null
        }
    }

    suspend fun setCode(value: String, isNew: Boolean = false) = context.serverStore.edit {
        it[code] = value
        it[codeIsNew] = isNew
    }

    suspend fun setAllSealed() = context.serverStore.edit { it[allSealed] = true }

    suspend fun setCodeSeen() = context.serverStore.edit { it.remove(codeIsNew) }

    /** It turned out to be the code of something else. */
    suspend fun forgetCode() = context.serverStore.edit {
        it.remove(code)
        it.remove(codeIsNew)
    }

    suspend fun set(server: Server) = context.serverStore.edit {
        it.clear()
        it[base] = server.base
        it[key] = server.key
        it[name] = server.name
        server.code?.let { value -> it[code] = value }
        it[codeIsNew] = server.codeIsNew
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
        val oldCode = it[code]
        it.clear()
        if (from != null && old != null) {
            it[formerBase] = from
            it[formerKey] = old
            if (oldCode != null) it[formerCode] = oldCode
        }
    }
}
