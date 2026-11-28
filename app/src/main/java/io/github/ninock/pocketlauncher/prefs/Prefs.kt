package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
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

/** One of [entries], stored by its name. A missing or unknown name (say, from a newer version) reads as [default]. */
class EnumSetting<E : Enum<E>>(key: String, default: E, val entries: List<E>) : Setting<E>(key, default) {
    fun parse(name: String?): E = entries.firstOrNull { it.name == name } ?: default
}

inline fun <reified E : Enum<E>> enumSetting(key: String, default: E): EnumSetting<E> =
    EnumSetting(key, default, enumValues<E>().toList())

/** Light, dark, or whatever the system uses. */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    ;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

/** What every search entry point opens (spec §5.3). Milestone E reads it. */
enum class SearchProvider {
    /** PocketSearch's overlay when it is installed; the built-in search when it is not. */
    POCKET_SEARCH,

    /** Always the built-in search, even with PocketSearch installed. */
    BUILT_IN,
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

    /** Light, dark or follow the system; switched live, without recreating any activity. */
    val ThemeMode = enumSetting("theme_mode", io.github.ninock.pocketlauncher.prefs.ThemeMode.SYSTEM)

    /** Colours from the wallpaper (API 31+); otherwise, and below API 31, the brand scheme. */
    val DynamicColor = BoolSetting("dynamic_color", true)

    /** Which search the entry points open. */
    val SearchProvider = enumSetting("search_provider", io.github.ninock.pocketlauncher.prefs.SearchProvider.POCKET_SEARCH)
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
        is EnumSetting<*> -> {
            val k = stringPreferencesKey(s.key)
            dataStore.data.map { s.parse(it[k]) }
        }
    }.distinctUntilChanged() as Flow<T>

    @Suppress("UNCHECKED_CAST")
    suspend fun <T> set(s: Setting<T>, value: T) {
        when (s) {
            is BoolSetting -> dataStore.edit { it[booleanPreferencesKey(s.key)] = value as Boolean }
            is IntSetting -> dataStore.edit { it[intPreferencesKey(s.key)] = s.sanitize(value as Int) }
            is EnumSetting<*> -> dataStore.edit { it[stringPreferencesKey(s.key)] = (value as Enum<*>).name }
        }
    }
}
