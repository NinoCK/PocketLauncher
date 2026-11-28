package io.github.ninock.pocketlauncher.core.gestures

/** Who takes a swipe that started on a widget. */
enum class SwipeOwner {
    /** Home's own gestures: the root's claim (up opens the drawer) or, sideways, the pager. */
    HOME,

    /** The widget: it scrolls, and home stands down for the rest of the gesture. */
    WIDGET,
}

/**
 * How a widget's content would have to scroll to follow a finger moving in [direction]: along the vertical axis or
 * not, and which way, as `View.canScrollVertically` / `canScrollHorizontally` take it (1 toward the end, -1 toward
 * the start). A finger moving up scrolls content toward its end.
 */
data class ContentScroll(val vertical: Boolean, val direction: Int)

fun contentScrollFor(direction: SwipeDirection): ContentScroll = when (direction) {
    SwipeDirection.UP -> ContentScroll(vertical = true, direction = 1)
    SwipeDirection.DOWN -> ContentScroll(vertical = true, direction = -1)
    SwipeDirection.LEFT -> ContentScroll(vertical = false, direction = 1)
    SwipeDirection.RIGHT -> ContentScroll(vertical = false, direction = -1)
}

/**
 * The rule for a swipe that started on a widget, decided once, when the swipe is classified (spec §6.2: "a widget
 * that scrolls keeps its own gesture"):
 * - a widget whose content gets no touches ([contentBlocked]: edit mode) never takes it: it couldn't scroll anyway;
 * - otherwise the widget takes it when it already asked its parents not to intercept during this gesture
 *   ([widgetScrolled]: a child called `requestDisallowInterceptTouchEvent(true)`), or when content under the finger
 *   can scroll the way the finger moves ([canScroll]);
 * - otherwise home does: vertically the root may claim it, sideways the pager pages.
 *
 * So a list widget keeps vertical swipes while it can scroll that way and gives them back at its end, and a static
 * widget never takes any; sideways swipes page unless the widget scrolls sideways.
 */
fun swipeOwnerOverWidget(widgetScrolled: Boolean, canScroll: Boolean, contentBlocked: Boolean = false): SwipeOwner = when {
    contentBlocked -> SwipeOwner.HOME
    widgetScrolled || canScroll -> SwipeOwner.WIDGET
    else -> SwipeOwner.HOME
}
