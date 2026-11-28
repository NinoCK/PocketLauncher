package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import io.github.ninock.pocketlauncher.core.layout.AUTO
import io.github.ninock.pocketlauncher.core.layout.GridLimits
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

sealed class Setting<T>(val key: String, val default: T)

class BoolSetting(key: String, default: Boolean) : Setting<Boolean>(key, default)

/**
 * An integer clamped to [range]. When [auto] is set, that value is also allowed and means "work it out" (for example
 * from the screen size); it passes through unclamped.
 */
class IntSetting(key: String, default: Int, val range: IntRange, val auto: Int? = null) : Setting<Int>(key, default) {
    /** [value] clamped to [range], unless it is the [auto] value. */
    fun sanitize(value: Int): Int = if (auto != null && value == auto) value else value.coerceIn(range)
}

/** Every user setting, with its key and default. Named Prefs to avoid clashing with android.provider.Settings. */
object Prefs {
    val HomeRoleAsked = BoolSetting("home_role_asked", false)
    val UsageHintShown = BoolSetting("usage_hint_shown", false)
    val DrawerColumns = IntSetting("drawer_columns", 5, 3..7)

    /** Home grid columns; [AUTO] picks them from the screen width. */
    val HomeColumns = IntSetting("home_columns", AUTO, GridLimits.COLUMNS, auto = AUTO)

    /** Home grid rows; [AUTO] fills the height above the dock. */
    val HomeRows = IntSetting("home_rows", AUTO, GridLimits.ROWS, auto = AUTO)

    /** Dock slots; [AUTO] uses the column count. */
    val DockSlots = IntSetting("dock_slots", AUTO, GridLimits.DOCK_SLOTS, auto = AUTO)

    /** Home and dock icon size, as a percentage of 56dp. */
    val IconSizePercent = IntSetting("icon_size_percent", 100, 70..130)

    /** One-line labels under home icons (the dock never shows labels). */
    val ShowLabels = BoolSetting("show_labels", true)

    val SearchPillVisible = BoolSetting("search_pill_visible", true)

    /** The page Home returns to, by index; clamped to the pages that exist when used. */
    val DefaultPage = IntSetting("default_page", 0, 0..99)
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
            dataStore.data.map { s.sanitize(it[k] ?: s.default) }
        }
    }.distinctUntilChanged() as Flow<T>

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> set(s: Setting<T>, value: T) {
        when (s) {
            is BoolSetting -> dataStore.edit { it[booleanPreferencesKey(s.key)] = value as Boolean }
            is IntSetting -> dataStore.edit { it[intPreferencesKey(s.key)] = s.sanitize(value as Int) }
        }
    }
}
