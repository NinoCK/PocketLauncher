package io.github.ninock.pocketlauncher.core.gestures

/** Where a swipe on home leads, once the root's arbiter has classified it. */
enum class HomeSwipe {
    /** Up: the drawer follows the finger. */
    DRAWER,

    /**
     * Down: the swipe-down gesture's action ([HomeGesture.SWIPE_DOWN], or [HomeGesture.SWIPE_DOWN_RIGHT] from the right
     * half: [swipeDownGesture]), once the finger has gone [DOWN_TRIGGER_SLOPS] slops. Claimed even when that is Nothing,
     * so the swipe never taps an icon.
     */
    SWIPE_DOWN,

    /** Up or down from an icon with a swipe action of its own that way ([IconSwipes]): that action, as [SWIPE_DOWN]. */
    ICON,

    /** Right on the first page, or from the left edge of any page: the left panel. */
    PANEL,

    /** Not the root's: the pager pages (sideways), or nothing happens (a layer is open, a drag owns the stream). */
    NONE,
}

/**
 * What home looks like when a swipe is classified: [layerOpen] (anything above the pages: the drawer, a menu, a
 * folder, edit mode, search…), [dragging] (B's drag controller owns the stream), [onFirstPage] (the pager can't go back
 * any further), [fromLeftEdge] (the gesture began in the left edge strip), [panelAvailable] (this build can open the
 * panel) and [icon] (the swipe actions of the icon the gesture began on, none elsewhere).
 */
data class SwipeContext(
    val layerOpen: Boolean = false,
    val dragging: Boolean = false,
    val onFirstPage: Boolean = false,
    val fromLeftEdge: Boolean = false,
    val panelAvailable: Boolean = false,
    val icon: IconSwipes = IconSwipes.NONE,
)

/**
 * The root arbiter's decision for a swipe in [direction] (spec §5.5, §6.2): up or down from an icon with a swipe
 * action of its own that way runs it; otherwise up opens the drawer and down runs the swipe-down gesture's action;
 * right on the first page or from the left edge opens the panel; anything else stays with the pager. Nothing is claimed
 * while a layer is open or a drag owns the stream. A widget that scrolls the swipe's way is decided before this
 * (`swipeOwnerOverWidget`) and keeps it.
 */
fun resolveHomeSwipe(direction: SwipeDirection, context: SwipeContext): HomeSwipe {
    if (context.layerOpen || context.dragging) return HomeSwipe.NONE
    if (context.icon.action(direction) != GestureAction.None) return HomeSwipe.ICON
    return when (direction) {
        SwipeDirection.UP -> HomeSwipe.DRAWER
        SwipeDirection.DOWN -> HomeSwipe.SWIPE_DOWN
        SwipeDirection.RIGHT ->
            if (context.panelAvailable && (context.onFirstPage || context.fromLeftEdge)) HomeSwipe.PANEL else HomeSwipe.NONE
        SwipeDirection.LEFT -> HomeSwipe.NONE
    }
}

/**
 * A claimed swipe down (or an icon's swipe up or down) runs its action once the finger has travelled this many touch
 * slops that way from where it went down: far enough that a wobble at the slop never pulls the shade, near enough that
 * it fires mid-swipe.
 */
const val DOWN_TRIGGER_SLOPS = 3f

/**
 * L18: the gesture a swipe down that began [startX] px from the left of a home [width] px wide runs: the right half's
 * ([HomeGesture.SWIPE_DOWN_RIGHT]) from the middle on, else [HomeGesture.SWIPE_DOWN]. The halves are the screen's own
 * left and right, whatever the language's direction, as the status bar's are.
 */
fun swipeDownGesture(startX: Float, width: Float): HomeGesture =
    if (width > 0f && startX >= width / 2f) HomeGesture.SWIPE_DOWN_RIGHT else HomeGesture.SWIPE_DOWN

/** True once a claimed swipe down, now [dy] px below its start, should run its action. */
fun downSwipeFires(dy: Float, touchSlop: Float): Boolean = dy >= DOWN_TRIGGER_SLOPS * touchSlop

/** True once an icon's claimed swipe in [direction] (up or down), now [dy] px below its start, should run its action. */
fun iconSwipeFires(direction: SwipeDirection, dy: Float, touchSlop: Float): Boolean =
    downSwipeFires(if (direction == SwipeDirection.UP) -dy else dy, touchSlop)

/** The width of the left edge strip, in dp, from which a swipe right opens the panel on any page. */
const val LEFT_EDGE_DP = 20f

/**
 * How tall the stretch of the left edge is that home asks the system to keep its back gesture off, in dp: Android
 * honours at most 200 dp of exclusion per edge (spec §5.4: "exclude the left edge from system gestures where
 * allowed").
 */
const val LEFT_EDGE_EXCLUSION_DP = 200f

/**
 * Whether a widget under a swipe in [direction] may keep it by D's rule (it scrolls that way): not a swipe right that
 * began in the left edge strip ([fromLeftEdge]) while the panel can open, which is always the panel's. Only an armed
 * drag or an open layer stops that one ([resolveHomeSwipe]).
 */
fun widgetMayKeepSwipe(direction: SwipeDirection, fromLeftEdge: Boolean, panelAvailable: Boolean): Boolean =
    !(panelAvailable && fromLeftEdge && direction == SwipeDirection.RIGHT)

/** Whether a swipe on the open panel closes it, following the finger: left. Up and down scroll its lists. */
fun panelCloseSwipe(direction: SwipeDirection): Boolean = direction == SwipeDirection.LEFT

/** How a system action that may need the launcher's accessibility service gets carried out. */
enum class SystemRoute {
    /** The platform's own call (the status bar's expand, for notifications). */
    PLATFORM,

    /** The accessibility service's global action. */
    SERVICE,

    /** The service is off: the one-time in-tree hint offering to turn it on. */
    HINT,

    /** The service is off and the hint was already shown: a short message naming the setting. */
    MESSAGE,
}

/**
 * The next way to try opening the notifications (spec §5.5), or the quick settings: the platform's expand while it is
 * [platformUsable] (it turns itself off after its first failure, and the caller asks again), then the accessibility
 * service when it is [serviceOn], then the hint once, then a message.
 */
fun notificationsRoute(platformUsable: Boolean, serviceOn: Boolean, hintShown: Boolean): SystemRoute = when {
    platformUsable -> SystemRoute.PLATFORM
    else -> serviceRoute(serviceOn, hintShown)
}

/**
 * Locking (and showing the recent apps) has no platform call a normal app may make: the accessibility service, else the
 * hint once, else a message.
 */
fun lockRoute(serviceOn: Boolean, hintShown: Boolean): SystemRoute = serviceRoute(serviceOn, hintShown)

private fun serviceRoute(serviceOn: Boolean, hintShown: Boolean): SystemRoute = when {
    serviceOn -> SystemRoute.SERVICE
    !hintShown -> SystemRoute.HINT
    else -> SystemRoute.MESSAGE
}

/** Whether a double tap on empty home space runs its [action]: only when it has one, and with nothing open above the pages. */
fun doubleTapRuns(action: GestureAction, layerOpen: Boolean): Boolean = action != GestureAction.None && !layerOpen

/**
 * The text a hardware key typed on home starts search with (spec §5.3), or null when the key doesn't type: [char] is
 * the key's Unicode character with its modifiers applied (`KeyEvent.getUnicodeChar`, 0 for none; a dead key's accent
 * has the sign bit set). Control and whitespace characters, Ctrl or Meta shortcuts, and auto-repeats don't count.
 */
fun typedSearchText(char: Int, ctrl: Boolean, meta: Boolean, repeatCount: Int): String? {
    if (char <= 0 || ctrl || meta || repeatCount > 0) return null
    if (!Character.isValidCodePoint(char) || Character.isISOControl(char) || Character.isWhitespace(char)) return null
    val type = Character.getType(char)
    if (type == Character.UNASSIGNED.toInt() || type == Character.PRIVATE_USE.toInt()) return null
    return String(Character.toChars(char))
}
