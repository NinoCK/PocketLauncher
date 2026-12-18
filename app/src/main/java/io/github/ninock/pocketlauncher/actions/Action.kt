package io.github.ninock.pocketlauncher.actions

import android.app.PendingIntent
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.IntRect
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.panel.UpcomingEvent

/**
 * Everything a gesture, button, menu item or card can do (spec §6.2). Home, the drawer and later the gestures,
 * menus and panel cards all run these through one [ActionRunner].
 *
 * Bounds are in the coordinates of the root Compose view (`boundsInRoot`); the runner turns them into screen
 * coordinates for the launch animation.
 */
sealed interface Action {
    data object OpenDrawer : Action

    /**
     * Opens search, prefilled with [text] when given: the only way into search (spec §5.3). PocketSearch's overlay when
     * "Search with" is PocketSearch and it is installed, otherwise the built-in search layer.
     */
    data class OpenSearch(val text: String? = null) : Action

    /**
     * Opens the left panel (spec §5.4), sliding in. Home's swipe right on the first page, or from the left edge, doesn't
     * run this: the panel follows that finger itself; this is for everything else (a screen reader's action, say).
     */
    data object OpenPanel : Action

    /** The notification shade: the status bar's expand, else the accessibility service, else the hint to turn it on. */
    data object OpenNotifications : Action

    /** Locks the screen through the accessibility service, else the hint to turn it on. */
    data object LockScreen : Action

    /** Hands [query] to the app that handles web searches (`ACTION_WEB_SEARCH`); the launcher itself has no INTERNET. */
    data class SearchWeb(val query: String) : Action

    /** The system's accessibility settings, where the launcher's accessibility service is turned on. */
    data object OpenAccessibilitySettings : Action

    /** Starts [key]'s app, scaling up from [bounds] when given. */
    data class LaunchApp(val key: AppKey, val bounds: IntRect? = null) : Action

    /** Starts a pinned or published app shortcut. */
    data class LaunchShortcut(
        val packageName: String,
        val shortcutId: String,
        val userSerial: Long,
        val bounds: IntRect? = null,
    ) : Action

    /**
     * Opens the settings screen, at [section] when given (the root when null, or when that section has no rows yet).
     * The drawer's settings button, the search pill's long press and edit mode's "Settings" open the root.
     */
    data class OpenSettings(val section: SettingsSection? = null) : Action

    /** The system's wallpaper picker. */
    data object OpenWallpaperPicker : Action

    /** Scrolls home to page [index] (clamped to the pages that exist). */
    data class GoToPage(val index: Int) : Action

    /** The system's App info screen for [key]'s app, in its profile, scaling up from [bounds] when given. */
    data class OpenAppInfo(val key: AppKey, val bounds: IntRect? = null) : Action

    /**
     * Asks the system to uninstall [key]'s app (in its profile). The system confirms with the user; placed items go
     * only once the uninstall is confirmed (spec §6.4).
     */
    data class Uninstall(val key: AppKey) : Action

    /** The in-tree widget picker, adding to home (edit mode's Widgets button). */
    data object OpenWidgetPicker : Action

    /**
     * Opens headline [articleId] in the reader of the PocketNews build [packageName] (spec §6.9: an explicit
     * `OPEN_ARTICLE` intent); [link] is the headline's own link, which PocketNews opens when the story left its cache.
     */
    data class OpenArticle(val packageName: String, val articleId: String, val link: String) : Action

    /** Opens the web link [url] (http or https only) in the phone's default browser app. */
    data class OpenLink(val url: String) : Action

    /** L21: Google's Discover screen, the panel's last page while the Google app won't give its overlay. */
    data object OpenGoogleDiscover : Action

    /** Shares [text] (a headline's link) through the system's share sheet, with [subject] (its title) when given. */
    data class Share(val text: String, val subject: String? = null) : Action

    /** Opens [event] in the calendar app, at the instance the calendar card shows. */
    data class OpenCalendarEvent(val event: UpcomingEvent) : Action

    /** Opens the calendar app at [at] (epoch ms). */
    data class OpenCalendar(val at: Long) : Action

    /** The system's notification access settings, where the media card's access is given. */
    data object OpenNotificationAccess : Action

    /** The launcher's own App info screen, where a permission refused for good can still be given. */
    data object OpenLauncherAppInfo : Action

    /** Opens what the media card shows: its session's own activity, else its app. */
    data object OpenMediaSession : Action

    // L14: the people card

    /** Opens the dialer with [number] filled in (`ACTION_DIAL`: the user presses call, so no `CALL_PHONE`). */
    data class DialNumber(val number: String) : Action

    /** Opens the messaging app with a new message to [number] (`ACTION_SENDTO` on `smsto:`). */
    data class MessageNumber(val number: String) : Action

    /** Opens the contact [lookupUri] (a `ContactsContract` lookup URI the picker gave) in the contacts app. */
    data class OpenContact(val lookupUri: String) : Action

    // I1: the search bar's items

    /** The system's speech recogniser; what it hears is searched like typed text ([OpenSearch]). */
    data object VoiceSearch : Action

    /** Turns the flashlight on, or off. */
    data object ToggleFlashlight : Action

    // L16: the screen-time card

    /** The system's usage access settings, where the screen-time card's access is given. */
    data object OpenUsageAccess : Action

    /** Digital Wellbeing, when the phone has it; else the usage access settings. */
    data object OpenScreenTime : Action

    // L1: notification dots

    /**
     * Opens notification [key] from its app's menu, as the shade would, growing from [bounds] (root pixels) when given;
     * when it can't be (it has no intent of its own, or is gone), its app [app] opens instead.
     */
    data class OpenNotification(val key: String, val app: AppKey, val bounds: IntRect? = null) : Action

    // L6: gesture actions

    /** The quick settings: the status bar's expand, else the accessibility service, else the hint to turn it on. */
    data object OpenQuickSettings : Action

    /** The recent apps, through the accessibility service, else the hint to turn it on. */
    data object OpenRecents : Action

    /** Edit mode, as a long press on empty space opens it; while home is locked, the lock's message instead. */
    data object EditHome : Action

    // L13: Pocket cards

    /**
     * Sends [intent], what a Pocket card gave for a tap on its header, a line or a button
     * (`docs/contracts/pocket-cards.md`). The launcher is in front when the user taps, and lends the intent its right to
     * start an activity, so a card that opens its app does.
     */
    data class SendPendingIntent(val intent: PendingIntent) : Action
}

/** The sections of the settings screen (spec §5.7), for [Action.OpenSettings]. */
enum class SettingsSection { HOME, DOCK, DRAWER, SEARCH, PANEL, ICONS_AND_LOOK, GESTURES, HIDDEN_APPS, ABOUT, SEARCH_BAR, FOCUS, BACKUP }

/** Carries out [Action]s. */
fun interface ActionRunner {
    /**
     * Runs [action]. Returns true when it was carried out, false when it was refused (an app that can't be opened)
     * or isn't available in this build yet.
     */
    fun run(action: Action): Boolean

    /**
     * False for an action this build can't carry out yet (it would only return false from [run]), so the UI can leave
     * out the control that would run it, such as edit mode's Widgets button.
     */
    fun supports(action: Action): Boolean = true
}

/** The runner of the home window; provided at the root of `HomeScreen`. */
val LocalActionRunner = staticCompositionLocalOf<ActionRunner> { error("No ActionRunner provided") }
