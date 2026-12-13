package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.byteArrayPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import android.util.Log
import io.github.ninock.pocketlauncher.core.gestures.HomeGesture
import io.github.ninock.pocketlauncher.core.icons.ThemedIconMode
import io.github.ninock.pocketlauncher.core.layout.AUTO
import io.github.ninock.pocketlauncher.core.layout.GridLimits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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

/** A set of strings; empty by default. */
class StringSetSetting(key: String) : Setting<Set<String>>(key, emptySet())

/** One string, [default] until something is stored; what it holds is its owner's to encode (the bar's items, say). */
class StringSetting(key: String, default: String = "") : Setting<String>(key, default)

/**
 * A map of strings to strings, stored as a string set of `key<US>value` entries (US is the ASCII unit separator,
 * which never appears in package names, activity names or the labels people type: [sanitizeValue] drops control
 * characters). Empty by default.
 */
class StringMapSetting(key: String) : Setting<Map<String, String>>(key, emptyMap()) {
    fun encode(map: Map<String, String>): Set<String> =
        map.entries.mapTo(HashSet()) { (k, v) -> k + SEPARATOR + sanitizeValue(v) }

    fun decode(entries: Set<String>?): Map<String, String> = entries.orEmpty().mapNotNull { entry ->
        val at = entry.indexOf(SEPARATOR)
        if (at <= 0) null else entry.substring(0, at) to entry.substring(at + 1)
    }.toMap()

    companion object {
        const val SEPARATOR = '\u001F'

        /** [value] without control characters (tabs, newlines, the separator). */
        fun sanitizeValue(value: String): String = value.filterNot { it.isISOControl() }
    }
}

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

/**
 * What home's search entry points open (spec §5.3), read each time search opens, so a change applies at once. The
 * drawer's field always filters the drawer itself; with PocketSearch, its results end in a row that hands the text on.
 */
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

    /** The size of app names on home and in the drawer, as a percentage of the theme's label size (spec §5.6). */
    val LabelSizePercent = IntSetting("label_size_percent", 100, 80..130)

    /**
     * The outline of every app icon (spec §5.6): the device's own adaptive-icon mask by default, or a geometric or
     * Material shape. Adaptive icons are reshaped from their layers; legacy ones sit on a plate of the shape.
     */
    val IconShape = enumSetting("icon_shape", io.github.ninock.pocketlauncher.core.icons.IconShape.SYSTEM)

    /**
     * Internal: the first-run flow (spec §5.1) was finished or skipped. It shows on home, once, until then; when the
     * launcher is already the default home app its home-app step reads as done.
     */
    val OnboardingDone = BoolSetting("onboarding_done", false)

    val SearchPillVisible = BoolSetting("search_pill_visible", true)

    /** The page Home returns to, by index; clamped to the pages that exist when used. */
    val DefaultPage = IntSetting("default_page", 0, 0..99)

    /** Light, dark or follow the system; switched live, without recreating any activity. */
    val ThemeMode = enumSetting("theme_mode", io.github.ninock.pocketlauncher.prefs.ThemeMode.SYSTEM)

    /** Which search the entry points open. */
    val SearchProvider = enumSetting("search_provider", io.github.ninock.pocketlauncher.prefs.SearchProvider.POCKET_SEARCH)

    /**
     * Apps hidden from the drawer, its sections and recents, as flattened `AppKey`s. Their items stay on home if
     * already placed. Listed, with Unhide, in Settings › Hidden apps.
     */
    val HiddenApps = StringSetSetting("hidden_apps")

    /** The drawer's label overrides, flattened `AppKey` → label; set with Edit in an app's long-press menu. */
    val AppLabels = StringMapSetting("app_labels")

    /**
     * Internal: the in-tree hint offering to turn on the accessibility service (when a gesture needs it) was shown.
     * It shows once; later a short message names the setting instead.
     */
    val ServiceHintShown = BoolSetting("service_hint_shown", false)

    /**
     * Internal, read only: what the left panel showed before it had pages (2.2.0 and earlier). While [PanelPages] isn't
     * stored, the pages are this mode's (`PanelPages.decode`); nothing writes it any more.
     */
    val PanelMode = enumSetting("panel_mode", io.github.ninock.pocketlauncher.core.panel.PanelMode.BOTH)

    /**
     * L20: the left panel's pages, in order, each on or off, as core `PanelPages.encode` writes them; empty for those
     * of [PanelMode] (Cards then News by default). Google's Discover is always the last.
     */
    val PanelPages = StringSetting("panel_pages")

    /**
     * A tap on a News headline opens its link in the phone's default browser instead of PocketNews's reader (off by
     * default).
     */
    val NewsInBrowser = BoolSetting("news_in_browser", false)

    /**
     * Internal: the panel's built-in cards (media and calendar) were added to a new panel, once; one the user removed
     * later stays removed (Add card brings it back).
     */
    val PanelCardsSeeded = BoolSetting("panel_cards_seeded", false)

    // H1: themed icons for every app, the drawer's own search, the keyboard when the drawer opens

    /**
     * Themed icons (Android 13+): off; apps that ship a monochrome icon drawn in the theme's colours, the others keeping
     * their own; or every app, those without one given an icon generated from their own artwork. Replaces the on/off
     * `themed_icons` of 1.0.0, which [SettingsMigrations.ThemedIconsChoice] moves here (on is Apps that support it).
     */
    val ThemedIcons = enumSetting("themed_icons_mode", ThemedIconMode.OFF)

    /** The keyboard comes up, on the drawer's search field, once the drawer has settled open (off by default). */
    val DrawerKeyboard = BoolSetting("drawer_keyboard", false)

    // H2: the first-run flow's step

    /**
     * Internal: the step the first-run flow (spec §5.1) has reached, written on every change. Home's layer and the
     * setup screen both open the flow at it, so the flow survives the new task, window or process that granting the
     * home role can bring, and never starts over at the welcome.
     */
    val OnboardingStep = enumSetting("onboarding_step", io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep.WELCOME)

    // I2: the drawer's letter bar

    /** The drawer's letter bar along its right edge (spec §5.2), on by default; off, the grid takes the whole width. */
    val DrawerLetterBar = BoolSetting("drawer_letter_bar", true)

    // K2: the drawer's search field at the bottom

    /** Where the drawer's search field sits; at the bottom its results line up from the bottom too (one hand). */
    val DrawerSearchPosition = enumSetting("drawer_search_position", io.github.ninock.pocketlauncher.core.drawer.DrawerSearchPosition.TOP)

    // K3: the full-screen folder's background

    /** What a large folder open full screen shows under it: the wallpaper blurred (the default), as it is, or a colour. */
    val FolderBackground = enumSetting("folder_background", io.github.ninock.pocketlauncher.core.home.FolderBackground.BLUR)

    /** The colour of the Colour background. */
    val FolderTint = enumSetting("folder_tint", io.github.ninock.pocketlauncher.core.home.FolderTint.BLACK)

    /** How opaque the Colour background is, in percent. */
    val FolderTintOpacity = IntSetting(
        "folder_tint_opacity",
        io.github.ninock.pocketlauncher.core.home.FOLDER_TINT_OPACITY_DEFAULT,
        io.github.ninock.pocketlauncher.core.home.FOLDER_TINT_OPACITY_RANGE,
    )

    // I4: lock the home screen

    /**
     * Settings › Home › Lock home screen (off by default): while on, nothing on home, in the dock, in folders, from
     * the drawer or in the left panel's cards changes the layout (`:core`'s HomeLock). Opening things, an app's
     * shortcuts and App info still work, and other apps' pin requests still show their card.
     */
    val LockHome = BoolSetting("lock_home", false)

    // I1: the search bar's position and items, and the weather

    /** Where home's search bar sits: below the dock (the default, as in 1.0.0) or under the status bar. */
    val SearchBarPosition = enumSetting("search_bar_position", io.github.ninock.pocketlauncher.core.searchbar.SearchBarPosition.BOTTOM)

    /**
     * The search bar's items, in order, each on or off, as core `SearchBarItems.encode` writes them; empty for the
     * defaults (voice search only). At most three show at once.
     */
    val SearchBarItems = StringSetting("search_bar_items")

    /** Where the weather is for: the phone's approximate location (asked for from the setting), or a chosen city. */
    val WeatherLocation = enumSetting("weather_location", io.github.ninock.pocketlauncher.core.weather.WeatherLocationMode.DEVICE)

    /** The city the weather is for, as core `encodePlace` writes it; empty until one is chosen. */
    val WeatherPlace = StringSetting("weather_place")

    /** °C or °F; by default the region's (°F in the US). */
    val WeatherUnits = enumSetting("weather_units", io.github.ninock.pocketlauncher.core.weather.TemperatureChoice.BY_REGION)

    // L12: the drawer's top row

    /** What the drawer's top row shows: the recent apps (the default), the apps suggested for now, or nothing. */
    val DrawerTopRow = enumSetting("drawer_top_row", io.github.ninock.pocketlauncher.core.drawer.TopRowMode.RECENT)
    // L10: app shortcuts in search

    /** Settings › Search › App shortcuts in search (on by default): the built-in search and the drawer's field also find app shortcuts. */
    val ShortcutsInSearch = BoolSetting("shortcuts_in_search", true)
    // L9: new apps

    /**
     * Settings › Home › Add new apps to home (off by default): an app installed while this is on gets an icon on home,
     * on the default page or the next with room. Never while home is locked, never for hidden apps.
     */
    val AddNewAppsToHome = BoolSetting("add_new_apps_to_home", false)
    // L16: focus schedules and the apps they pause

    /** The focus schedules, as core `encodeSchedules` writes them; empty for none. */
    val FocusSchedules = StringSetting("focus_schedules")

    /** The apps Focus pauses, as flattened app keys. */
    val FocusApps = StringSetSetting("focus_apps")

    /** Focus now, as core `FocusNow.encode` writes it: empty when it is off. */
    val FocusNow = StringSetting("focus_now")

    /**
     * Internal: the 5-minute allowances of "Open for 5 minutes", flattened app key to the time it ends (epoch ms), kept
     * so a restart of the launcher doesn't end one early.
     */
    val FocusAllowances = StringMapSetting("focus_allowances")
    // L17: look options

    /**
     * The theme's colours: the wallpaper's (API 31+, the default) or one seed colour's scheme. Where the system has no
     * wallpaper colours the seed is the launcher's own blue-violet. Replaces the on/off `dynamic_color` of 1.6, which
     * [SettingsMigrations.AccentChoice] moves here (off is the blue-violet).
     */
    val AccentColor = enumSetting("accent_color", io.github.ninock.pocketlauncher.core.look.AccentColor.WALLPAPER)

    /** The typeface of every text in the launcher, icon labels included: the system's, or one of its own families. */
    val AppFont = enumSetting("app_font", io.github.ninock.pocketlauncher.core.look.AppFont.SYSTEM)

    /** What the app drawer has behind its apps: its theme surface (the default), the wallpaper blurred, dimmed, or bare. */
    val DrawerBackground = enumSetting("drawer_background", io.github.ninock.pocketlauncher.core.look.DrawerBackground.THEME)

    /** How home's pages move as they are dragged and settle; slide is the pager's own. */
    val PageTransition = enumSetting("page_transition", io.github.ninock.pocketlauncher.core.look.PageTransition.SLIDE)
    // L1: notification dots

    /**
     * Settings › Icons & look › Notification dots: Off (the default), Dot, or Dot with count on the icons of apps with
     * notifications. While it is off, the launcher keeps no notifications at all, not even in memory.
     */
    val NotificationDots = enumSetting("notification_dots", io.github.ninock.pocketlauncher.core.notifications.DotMode.OFF)
    // L4: icon packs and custom icons

    /**
     * Settings › Icons & look › Icon pack: the package of the icon pack apps are drawn from; empty (the default) for
     * System icons. A pack that is no longer installed draws nothing, and comes back if it is installed again.
     */
    val IconPack = StringSetting("icon_pack")

    /** Off by default: apps the chosen pack has no icon for keep their own; on, the pack's plate, mask and overlay style them. */
    val IconPackStyleUnthemed = BoolSetting("icon_pack_style_unthemed", false)

    /**
     * Apps' custom icons, flattened `AppKey` → a pack's drawable (core `IconRef.encode`), chosen with Edit in an app's
     * long-press menu; shown on home, in the dock, in folders and in the drawer. A folder's or a pinned shortcut's own
     * custom icon is in its item's extras instead.
     */
    val AppIcons = StringMapSetting("app_icons")
    // L6: gesture actions

    /**
     * What a swipe down on home does (spec §5.5), as core `GestureAction.encode` writes it; empty for the default (the
     * notifications). 1.6 kept NOTIFICATIONS or SEARCH under the same key, which [HomeGesture.read] reads as the same
     * actions.
     */
    val SwipeDown = StringSetting("swipe_down")

    /**
     * L18: what a swipe down that begins on the right half of home does, like [SwipeDown]; empty until it is chosen, and
     * then it does what [SwipeDown] does ([HomeGesture.SWIPE_DOWN_RIGHT] follows [HomeGesture.SWIPE_DOWN]).
     */
    val SwipeDownRight = StringSetting("swipe_down_right")

    /** What a double tap on empty home space does, like [SwipeDown] (default nothing; 1.6's OFF and LOCK_SCREEN read as before). */
    val DoubleTap = StringSetting("double_tap")

    /** What two fingers swiping up together on home do, like [SwipeDown] (default nothing). */
    val TwoFingerSwipeUp = StringSetting("two_finger_swipe_up")

    /** What two fingers swiping down together on home do, like [SwipeDown] (default nothing). */
    val TwoFingerSwipeDown = StringSetting("two_finger_swipe_down")

    /** What a pinch in on home does, like [SwipeDown] (default edit mode). */
    val PinchIn = StringSetting("pinch_in")

    /** What a pinch out on home does, like [SwipeDown] (default nothing). */
    val PinchOut = StringSetting("pinch_out")

    /** The setting that keeps [gesture]'s action. */
    fun gesture(gesture: HomeGesture): StringSetting = when (gesture) {
        HomeGesture.SWIPE_DOWN -> SwipeDown
        HomeGesture.SWIPE_DOWN_RIGHT -> SwipeDownRight
        HomeGesture.DOUBLE_TAP -> DoubleTap
        HomeGesture.TWO_FINGER_SWIPE_UP -> TwoFingerSwipeUp
        HomeGesture.TWO_FINGER_SWIPE_DOWN -> TwoFingerSwipeDown
        HomeGesture.PINCH_IN -> PinchIn
        HomeGesture.PINCH_OUT -> PinchOut
    }
    // L15: locked hidden apps

    /**
     * Settings › Hidden apps › "Require fingerprint or screen lock": hidden apps then show, in the drawer's Hidden apps
     * container and in the list in Settings, only once the person has proved it's them. Off by default, as before.
     */
    val HiddenAppsLocked = BoolSetting("hidden_apps_locked", false)
    // L5: sharing hidden apps, renamed labels and app shortcuts with PocketSearch

    /**
     * Settings › Search › Share with PocketSearch (on by default): while on, and while the launcher is the home app,
     * PocketSearch may read the hidden apps, the renamed labels and the shared apps' shortcuts, and open those
     * shortcuts through the launcher (`search/LauncherStateProvider`).
     */
    val ShareWithPocketSearch = BoolSetting("share_with_pocketsearch", true)
    // L11: drawer sorting, custom tabs and drawer folders

    /** How the drawer orders its apps: A to Z (the default, with the letter bar), most used, or recently installed. */
    val DrawerSort = enumSetting("drawer_sort", io.github.ninock.pocketlauncher.core.drawer.DrawerSort.ALPHABETICAL)

    /** The drawer's custom tabs and folders, as core `DrawerGroups.encode` writes them; empty for none. */
    val DrawerGroups = StringSetting("drawer_groups")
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
        is StringSetSetting -> {
            val k = stringSetPreferencesKey(s.key)
            dataStore.data.map { it[k] ?: s.default }
        }
        is StringMapSetting -> {
            val k = stringSetPreferencesKey(s.key)
            dataStore.data.map { s.decode(it[k]) }
        }
        is StringSetting -> {
            val k = stringPreferencesKey(s.key)
            dataStore.data.map { it[k] ?: s.default }
        }
    }.distinctUntilChanged() as Flow<T>

    /**
     * Stores [value]. Returns false, changing nothing, when it could not be written (a full disk, say): a failed
     * write is logged, never thrown, so it can't take down the shared process. Callers tell the user.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun <T> set(s: Setting<T>, value: T): Boolean = guarded(s.key) {
        when (s) {
            is BoolSetting -> dataStore.edit { it[booleanPreferencesKey(s.key)] = value as Boolean }
            is IntSetting -> dataStore.edit { it[intPreferencesKey(s.key)] = s.sanitize(value as Int) }
            is EnumSetting<*> -> dataStore.edit { it[stringPreferencesKey(s.key)] = (value as Enum<*>).name }
            is StringSetSetting -> dataStore.edit { it[stringSetPreferencesKey(s.key)] = value as Set<String> }
            is StringMapSetting -> dataStore.edit { it[stringSetPreferencesKey(s.key)] = s.encode(value as Map<String, String>) }
            is StringSetting -> dataStore.edit { it[stringPreferencesKey(s.key)] = value as String }
        }
    }

    /** Like [update], for a string setting: [change] gets what is stored (or the default) and returns what to store. */
    suspend fun update(s: StringSetting, change: (String) -> String): Boolean = guarded(s.key) {
        dataStore.edit {
            val k = stringPreferencesKey(s.key)
            it[k] = change(it[k] ?: s.default)
        }
    }

    /**
     * Changes the stored value of [s] with [change], reading and writing in one DataStore transaction, so two
     * changes made at once never lose each other. False when it could not be written.
     */
    suspend fun update(s: StringSetSetting, change: (Set<String>) -> Set<String>): Boolean = guarded(s.key) {
        dataStore.edit {
            val k = stringSetPreferencesKey(s.key)
            it[k] = change(it[k] ?: s.default)
        }
    }

    /** Like [update], for a map setting. */
    suspend fun update(s: StringMapSetting, change: (Map<String, String>) -> Map<String, String>): Boolean = guarded(s.key) {
        dataStore.edit {
            val k = stringSetPreferencesKey(s.key)
            it[k] = s.encode(change(s.decode(it[k])))
        }
    }

    /**
     * Everything stored, by key, as it is stored: Boolean, Int, Long, Float, Double, String, `Set<String>` or
     * ByteArray values. Unknown keys (from a newer version) are included. For whole-store backups, such as the test
     * guard's, which puts the owner's settings back after a test.
     */
    suspend fun readAll(): Map<String, Any> = dataStore.data.first().asMap().mapKeys { it.key.name }

    /**
     * Replaces everything stored with [values] (as [readAll] gives them), in one transaction: keys not in [values] are
     * removed. False, changing nothing, when it couldn't be written or a value has a type the store doesn't hold.
     */
    suspend fun replaceAll(values: Map<String, Any>): Boolean = guarded("(all)") {
        dataStore.edit { stored ->
            stored.clear()
            values.forEach { (key, value) ->
                when (value) {
                    is Boolean -> stored[booleanPreferencesKey(key)] = value
                    is Int -> stored[intPreferencesKey(key)] = value
                    is Long -> stored[longPreferencesKey(key)] = value
                    is Float -> stored[floatPreferencesKey(key)] = value
                    is Double -> stored[doublePreferencesKey(key)] = value
                    is String -> stored[stringPreferencesKey(key)] = value
                    is ByteArray -> stored[byteArrayPreferencesKey(key)] = value
                    is Set<*> -> stored[stringSetPreferencesKey(key)] = value.mapTo(HashSet()) { it as String }
                    else -> throw IllegalArgumentException("Setting $key has a value of an unknown type")
                }
            }
        }
    }

    private suspend fun guarded(key: String, write: suspend () -> Unit): Boolean = try {
        write()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Could not store setting $key", e)
        false
    }

    private companion object {
        const val TAG = "SettingsStore"
    }
}
