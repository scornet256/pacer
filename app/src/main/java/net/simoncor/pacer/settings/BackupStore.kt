package net.simoncor.pacer.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** What stays in the folder. [count] is the number of daily files, null for all of them. */
enum class Keep(val count: Int?) { LATEST(1), WEEK(7), MONTH(30), ALL(null) }

enum class BackupProblem { NO_FOLDER, FAILED, OTHER_APP }

/** The automatic backup. [mark] says which runs are in the last one, see `RunRepository.backupMark`. */
data class AutoBackup(
    val folder: String? = null,
    val keep: Keep = Keep.WEEK,
    val lastAt: Long? = null,
    val mark: String? = null,
    val problem: BackupProblem? = null,
)

private val Context.backupStore by preferencesDataStore(name = "backup")

class BackupStore(private val context: Context) {
    private val folder = stringPreferencesKey("folder")
    private val keep = stringPreferencesKey("keep")
    private val lastAt = longPreferencesKey("last_at")
    private val mark = stringPreferencesKey("mark")
    private val problem = stringPreferencesKey("problem")
    private val failures = intPreferencesKey("failures")

    /** Without a folder it is off. */
    val state: Flow<AutoBackup> = context.backupStore.data.map { p ->
        AutoBackup(
            folder = p[folder],
            keep = Keep.entries.find { it.name == p[keep] } ?: Keep.WEEK,
            lastAt = p[lastAt],
            mark = p[mark],
            problem = BackupProblem.entries.find { it.name == p[problem] },
        )
    }

    suspend fun current(): AutoBackup = state.first()

    /** Another folder starts from nothing; null turns the backup off. */
    suspend fun setFolder(uri: String?) = context.backupStore.edit {
        val kept = it[keep]
        it.clear()
        if (kept != null) it[keep] = kept
        if (uri != null) it[folder] = uri
    }

    suspend fun setKeep(value: Keep) = context.backupStore.edit { it[keep] = value.name }

    /** [runs]: the mark of what is in it. */
    suspend fun setDone(at: Long, runs: String) = context.backupStore.edit {
        it[lastAt] = at
        it[mark] = runs
        it.remove(problem)
        it.remove(failures)
    }

    suspend fun clearProblem() = context.backupStore.edit {
        it.remove(problem)
        it.remove(failures)
    }

    /** Returns how many times in a row it went wrong. */
    suspend fun setProblem(value: BackupProblem): Int {
        var count = 0
        context.backupStore.edit {
            count = (it[failures] ?: 0) + 1
            it[failures] = count
            it[problem] = value.name
        }
        return count
    }
}
