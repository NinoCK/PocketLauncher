package io.github.ninock.pocketlauncher.usage

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.usage.LaunchRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Launches made through this launcher, persisted as one `flatKey<TAB>millis` line each. */
class LaunchLog(private val dataStore: DataStore<Preferences>) {
    private val launches = stringPreferencesKey("launches")

    /** Newest last, at most [MAX_RECORDS]. */
    val records: Flow<List<LaunchRecord>> = dataStore.data.map { decode(it[launches]) }

    /**
     * Records a launch. A failed write (a full disk, say) is logged and dropped, never thrown: it runs after every
     * launch, in the process home and settings share, and losing one record is harmless. False when it failed.
     */
    suspend fun record(key: AppKey, atMillis: Long): Boolean = try {
        dataStore.edit { prefs ->
            val updated = (decode(prefs[launches]) + LaunchRecord(key, atMillis)).takeLast(MAX_RECORDS)
            prefs[launches] = updated.joinToString("\n") { "${it.key.flatten()}\t${it.atMillis}" }
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Launch not recorded", e)
        false
    }

    private fun decode(raw: String?): List<LaunchRecord> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val tab = line.lastIndexOf('\t')
            if (tab < 0) return@mapNotNull null
            val key = AppKey.parse(line.substring(0, tab)) ?: return@mapNotNull null
            val at = line.substring(tab + 1).toLongOrNull() ?: return@mapNotNull null
            LaunchRecord(key, at)
        }.toList().takeLast(MAX_RECORDS)
    }

    private companion object {
        const val TAG = "LaunchLog"
        const val MAX_RECORDS = 50
    }
}
