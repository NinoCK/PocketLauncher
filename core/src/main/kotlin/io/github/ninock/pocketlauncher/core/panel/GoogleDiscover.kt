package io.github.ninock.pocketlauncher.core.panel

/**
 * Google's Discover overlay as the left panel (L19; spec `2026-12-11-google-discover-panel-design.md`). Google has no
 * public API for it: the Google app served its launcher overlay only to system launchers, Google-signed ones and
 * debuggable apps, so a release PocketLauncher reaches it through PocketLauncher Feed, a small debuggable bridge app
 * signed with the launcher's key (`:feedbridge`, `docs/contracts/feed-bridge.md`). Since Google app 17.82 (December
 * 2026) the overlay service answers a bridge that isn't a system app with no binder at all; PocketLauncher then opens
 * Google's Discover screen instead ([GoogleReach.SCREEN], L21).
 *
 * The values here are the protocol's facts (the Google app's binder interfaces and their transaction codes); the
 * code that speaks it is our own.
 */
object GoogleOverlayContract {
    const val GOOGLE_PACKAGE = "com.google.android.googlequicksearchbox"

    /** The overlay service's action, bound with an [overlayUri] that names the caller. */
    const val ACTION = "com.android.launcher3.WINDOW_OVERLAY"

    /** The service's meta-data with its API version (1 when absent). */
    const val API_META = "service.api.version"

    const val OVERLAY_DESCRIPTOR = "com.google.android.libraries.launcherclient.ILauncherOverlay"
    const val CALLBACK_DESCRIPTOR = "com.google.android.libraries.launcherclient.ILauncherOverlayCallback"

    // ILauncherOverlay's transactions; every one is sent one-way.
    const val START_SCROLL = 1
    const val ON_SCROLL = 2
    const val END_SCROLL = 3
    const val WINDOW_ATTACHED = 4
    const val WINDOW_DETACHED = 5
    const val CLOSE_OVERLAY = 6
    const val ON_PAUSE = 7
    const val ON_RESUME = 8
    const val OPEN_OVERLAY = 9
    const val WINDOW_ATTACHED_2 = 14
    const val SET_ACTIVITY_STATE = 16

    // ILauncherOverlayCallback's transactions.
    const val OVERLAY_SCROLL_CHANGED = 1
    const val OVERLAY_STATUS_CHANGED = 2

    /** `client_options`: the feed on (1), with the three other bits a Pixel-style launcher sends (2, 4, 8). */
    const val CLIENT_OPTIONS = 1 or 2 or 4 or 8

    /** `openOverlay` / `closeOverlay` option: animate. */
    const val ANIMATE = 1

    // `windowAttached2`'s bundle keys.
    const val KEY_LAYOUT_PARAMS = "layout_params"
    const val KEY_CONFIGURATION = "configuration"
    const val KEY_CLIENT_OPTIONS = "client_options"

    // PocketLauncher Feed, the bridge (docs/contracts/feed-bridge.md).
    const val BRIDGE_PACKAGE = "io.github.ninock.pocketlauncher.feed"
    const val BRIDGE_SERVICE = "io.github.ninock.pocketlauncher.feed.FeedBridgeService"
    const val BRIDGE_DESCRIPTOR = "io.github.ninock.pocketlauncher.feed.IFeedBridge"
    const val BRIDGE_CALLBACK_DESCRIPTOR = "io.github.ninock.pocketlauncher.feed.IFeedBridgeCallback"
    const val BRIDGE_CONNECT = 1
    const val BRIDGE_ON_CONNECTED = 1
    const val BRIDGE_ON_DISCONNECTED = 2
}

/** The overlay service's bind Uri for the app [packageName] running as [uid], with the protocol versions we speak. */
fun overlayUri(packageName: String, uid: Int): String = "app://$packageName:$uid?v=7&cv=9"

/** How the launcher reaches Google's overlay: itself, as a debuggable build, or through the bridge. */
enum class GoogleRoute { DIRECT, BRIDGE }

/** Whether Google's panel can be had, and if not, what is missing. */
enum class GoogleFeedStatus { AVAILABLE, NO_GOOGLE_APP, NO_BRIDGE }

/**
 * Where Google's Discover stands: how its overlay can be had ([status], [route]), and whether the Google app has a
 * Discover screen to open instead ([screen]: its minus-one activity, or the app itself, which opens on Discover).
 */
data class GoogleCheck(val status: GoogleFeedStatus, val route: GoogleRoute?, val screen: Boolean = false) {
    /** Google's Discover can be shown one way or the other. */
    val usable: Boolean get() = status == GoogleFeedStatus.AVAILABLE || screen
}

/**
 * Where Google's panel stands: the Google app's overlay service must be there ([googleServiceFound]); then a
 * debuggable launcher ([selfDebuggable], a debug build) binds it itself, and any other needs the bridge installed
 * ([bridgeFound]) and signed with the launcher's own certificate ([bridgeSigned]), so no other app can stand in for it.
 */
fun googleCheck(selfDebuggable: Boolean, googleServiceFound: Boolean, bridgeFound: Boolean, bridgeSigned: Boolean): GoogleCheck = when {
    !googleServiceFound -> GoogleCheck(GoogleFeedStatus.NO_GOOGLE_APP, null)
    selfDebuggable -> GoogleCheck(GoogleFeedStatus.AVAILABLE, GoogleRoute.DIRECT)
    bridgeFound && bridgeSigned -> GoogleCheck(GoogleFeedStatus.AVAILABLE, GoogleRoute.BRIDGE)
    else -> GoogleCheck(GoogleFeedStatus.NO_BRIDGE, null)
}

/** From API 3 the window is attached with a bundle (`windowAttached2`), before with its layout params alone. */
fun usesWindowAttached2(apiVersion: Int): Boolean = apiVersion >= 3

/** From API 4 the activity's state is sent as bits (`setActivityState`), before as `onResume` / `onPause`. */
fun usesActivityState(apiVersion: Int): Boolean = apiVersion >= 4

/** `setActivityState`'s bits: 1 while started, 2 while resumed. */
fun overlayActivityState(started: Boolean, resumed: Boolean): Int = (if (started) 1 else 0) or (if (resumed) 2 else 0)

/** Google's panel can be used: the overlay is connected and its last status had bit 0 (the overlay attached). */
fun overlayReady(connected: Boolean, status: Int): Boolean = connected && status and 1 != 0

/** Where a panel swipe's next movement goes: our panel, the external one (Google's), or nowhere. */
enum class PanelDragTarget { OURS, EXTERNAL, DROP }

/**
 * A swipe stays with whoever got its first movement. A new one goes to the external panel when it is there
 * ([externalPresent]) and ours is closed ([ourProgress]); ours, open, keeps its own swipes. A swipe that went to the
 * external panel ([externalSwipeRunning]) is dropped if that panel goes, so our panel is never left half open.
 */
fun panelDragTarget(externalPresent: Boolean, externalSwipeRunning: Boolean, ourProgress: Float): PanelDragTarget = when {
    externalSwipeRunning -> if (externalPresent) PanelDragTarget.EXTERNAL else PanelDragTarget.DROP
    externalPresent && ourProgress <= 0f -> PanelDragTarget.EXTERNAL
    else -> PanelDragTarget.OURS
}

/** A swipe's travel, as a fraction of the window's width, as the overlay's scroll: 0 closed to 1 open. */
fun overlayScroll(travelFraction: Float): Float = travelFraction.coerceIn(0f, 1f)
