package io.github.ninock.pocketlauncher.widgets

import androidx.annotation.MainThread
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.gestures.SwipeOwner
import io.github.ninock.pocketlauncher.core.gestures.keepingScrolls
import io.github.ninock.pocketlauncher.core.gestures.swipeOwnerOverWidget
import java.lang.ref.WeakReference

/**
 * The widget the current gesture started on, for home's root gesture arbiter (spec §6.2: "a widget that scrolls keeps
 * its own gesture"). The root's pointer input sees each event before any widget does, so it resets this at every down
 * ([onGestureStart]); the widget's view then reports the down, and whether its content started scrolling. When the
 * root classifies the swipe it asks [owner]; the rule itself is `:core`'s [swipeOwnerOverWidget].
 *
 * Main thread only: touch dispatch and the root's pointer input both run there.
 */
@MainThread
class WidgetTouch {
    private var view: WeakReference<LauncherWidgetHostView>? = null
    private var x = 0f
    private var y = 0f
    private var scrolled = false

    /** A new gesture began (the root saw its down, before any widget did). */
    fun onGestureStart() {
        view = null
        scrolled = false
    }

    internal fun onDown(view: LauncherWidgetHostView, x: Float, y: Float) {
        this.view = WeakReference(view)
        this.x = x
        this.y = y
        scrolled = false
    }

    internal fun onScrolled(view: LauncherWidgetHostView) {
        if (this.view?.get() === view) scrolled = true
    }

    internal fun onEnd(view: LauncherWidgetHostView) {
        if (this.view?.get() === view) {
            this.view = null
            scrolled = false
        }
    }

    /** True while the current gesture is on a widget. */
    val onWidget: Boolean get() = view?.get() != null

    /**
     * Who takes a swipe in [direction] in the current gesture: home, unless it started on a widget that scrolls. A
     * widget whose content under the finger scrolls vertically at all keeps every vertical swipe, either way; sideways
     * it keeps the swipe only when it can scroll that way ([keepingScrolls]). A widget whose content is blocked (edit
     * mode) never takes it: its content couldn't scroll.
     */
    fun owner(direction: SwipeDirection): SwipeOwner {
        val widget = view?.get() ?: return SwipeOwner.HOME
        if (widget.blockContent) return swipeOwnerOverWidget(scrolled, canScroll = false, contentBlocked = true)
        val canScroll = keepingScrolls(direction).any { widget.canScrollAt(x, y, it.vertical, it.direction) }
        return swipeOwnerOverWidget(scrolled, canScroll)
    }

    /**
     * Gives the rest of the current gesture to its widget: its view asks its parents not to intercept, so Compose's
     * interop dispatches to it first and consumes every change, and the pager never pages on it.
     */
    fun handOver() {
        view?.get()?.requestDisallowInterceptTouchEvent(true)
    }
}
