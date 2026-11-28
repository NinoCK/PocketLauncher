package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

sealed class Setting<T>(val key: String, val default: T)

class BoolSetting(key: String, default: Boolean) : Setting<Boolean>(key, default)

class IntSetting(key: String, default: Int, val range: IntRange) : Setting<Int>(key, default)

/** Every user setting, with its key and default. Named Prefs to avoid clashing with android.provider.Settings. */
object Prefs {
    val HomeRoleAsked = BoolSetting("home_role_asked", false)
    val UsageHintShown = BoolSetting("usage_hint_shown", false)
    val DrawerColumns = IntSetting("drawer_columns", 5, 3..7)
}

class SettingsStore(private val dataStore: DataStore<Preferences>) {
    @Suppress("UNCHECKED_CAST")
    fun <T> flow(s: Setting<T>): Flow<T> = when (s) {
        is BoolSetting -> {
            val k = booleanPreferencesKey(s.key)
            dataStore.data.map { it[k] ?: s.default }
        }
        is IntSetting -> {
            val k = intPreferencesKey(s.key)
            dataStore.data.map { (it[k] ?: s.default).coerceIn(s.range) }
        }
    }.distinctUntilChanged() as Flow<T>

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> set(s: Setting<T>, value: T) {
        when (s) {
            is BoolSetting -> dataStore.edit { it[booleanPreferencesKey(s.key)] = value as Boolean }
            is IntSetting -> dataStore.edit { it[intPreferencesKey(s.key)] = (value as Int).coerceIn(s.range) }
        }
    }
}
