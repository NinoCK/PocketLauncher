package io.github.ninock.pocketlauncher.widgets

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Outline
import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.StackView
import androidx.core.view.children
import androidx.core.view.isVisible
import kotlin.math.hypot

/**
 * The launcher's view of one widget (spec §6.6), always created with the application context:
 * - **Long press:** a timer started on every down fires at the long-press timeout, unless the finger moved past touch
 *   slop, lifted, or the content started scrolling, and reports it ([Listener.onLongPress]). Home then opens the
 *   widget's menu and arms a drag; the root takes the stream from there, so the content gets a cancel, never a click.
 * - **Taps in edit mode:** with [blockContent] the content gets no touches at all; a tap is reported instead.
 * - **Padding** of the view itself is always zero (the framework re-applies its default after every `setAppWidget`):
 *   a widget's Padding (I4) is the launcher's inset around the view, so the view's size is the size the widget is
 *   drawn at, which is the size it reports.
 * - **Corners** (API 31+, K1): clipped to the system's widget radius around the widget's own background (the view its
 *   provider marked `@android:id/background`, else the one its content draws as a background), not around this view:
 *   a background that doesn't fill the view (shorter after a resize, until or unless its provider lays itself out to
 *   the new size) still gets the same radius on all four corners. When the provider clips its background to its own outline it
 *   rounds its own corners, and the launcher clips nothing. Worked out again after every layout (a resize, new
 *   content). The framework's own outline writes are ignored while the launcher owns the outline.
 * - **Scrolling:** a child calling `requestDisallowInterceptTouchEvent(true)` means the content scrolls under the
 *   finger; that is reported to [touch], so home's gestures stand down for the rest of the gesture. [canScrollAt]
 *   tells whether content under a point can scroll a given way, before it has.
 * - **Sizes:** every size change is reported ([onSize]), so the provider hears its real size.
 */
@SuppressLint("ViewConstructor")
class LauncherWidgetHostView(
    context: Context,
    private val touch: WidgetTouch,
    private val onSize: (widgetId: Int, widthPx: Int, heightPx: Int) -> Unit,
) : AppWidgetHostView(context) {
    /** What home does with this view's long presses and (in edit mode) taps; set while it is shown. */
    interface Listener {
        fun onLongPress(view: LauncherWidgetHostView, x: Float, y: Float)

        fun onTap(view: LauncherWidgetHostView)
    }

    var listener: Listener? = null

    /** True in edit mode: the widget's content gets no touches; a tap is reported to [listener] instead. */
    var blockContent: Boolean = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private val longPress = Runnable {
        longPressed = true
        listener?.onLongPress(this, downX, downY)
    }

    // Set once the launcher clips the corners; from then on the framework's outline writes are ignored.
    private var ownsOutline = false

    // The corner clip, in this view's coordinates (API 31+): the widget's background, or empty when nothing is clipped.
    private val corners = Rect()
    private val scratch = Rect()
    private var clipping = false

    init {
        super.setPadding(0, 0, 0, 0)
        clipCorners()
    }

    override fun setAppWidget(appWidgetId: Int, info: AppWidgetProviderInfo?) {
        super.setAppWidget(appWidgetId, info)
        super.setPadding(0, 0, 0, 0)
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) = super.setPadding(0, 0, 0, 0)

    override fun setPaddingRelative(start: Int, top: Int, end: Int, bottom: Int) = super.setPaddingRelative(0, 0, 0, 0)

    private fun clipCorners() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        super.setOutlineProvider(
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (corners.isEmpty) {
                        outline.setEmpty()
                    } else {
                        outline.setRoundRect(corners, view.resources.getDimension(android.R.dimen.system_app_widget_background_radius))
                    }
                }
            },
        )
        ownsOutline = true
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (ownsOutline) fitCorners()
    }

    /**
     * Puts the corner clip around the widget's background as it is laid out now ([widgetBackground]): no clip when the
     * provider clips that background to its own outline (it draws its own rounded corners); this whole view when no
     * background can be told apart.
     */
    private fun fitCorners() {
        val content = children.firstOrNull()
        val background = content?.let(::widgetBackground)
        val clip = background?.clipToOutline != true
        when {
            !clip -> scratch.setEmpty()
            background == null -> scratch.set(0, 0, width, height)
            else -> {
                scratch.set(0, 0, background.width, background.height)
                offsetDescendantRectToMyCoords(background, scratch)
                if (!scratch.intersect(0, 0, width, height)) scratch.set(0, 0, width, height)
            }
        }
        if (clip == clipping && scratch == corners) return
        corners.set(scratch)
        clipping = clip
        super.setClipToOutline(clip)
        invalidateOutline()
    }

    override fun setOutlineProvider(provider: ViewOutlineProvider?) {
        if (!ownsOutline) super.setOutlineProvider(provider)
    }

    override fun setClipToOutline(clipToOutline: Boolean) {
        if (!ownsOutline) super.setClipToOutline(clipToOutline)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                longPressed = false
                touch.onDown(this, ev.x, ev.y)
                removeCallbacks(longPress)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (hypot(ev.x - downX, ev.y - downY) > touchSlop) removeCallbacks(longPress)
            MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) touch.onEnd(this)
        return handled
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = blockContent || super.onInterceptTouchEvent(ev)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Keep the whole stream even where nothing in the widget takes the down, so the long-press timer always sees
        // the lift or the cancel.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) return true
        if (blockContent && event.actionMasked == MotionEvent.ACTION_UP && !longPressed &&
            hypot(event.x - downX, event.y - downY) <= touchSlop
        ) {
            performClick()
        }
        return super.onTouchEvent(event) || blockContent
    }

    override fun performClick(): Boolean {
        val handled = super.performClick()
        if (blockContent) listener?.onTap(this)
        return handled || blockContent
    }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept) {
            // The content scrolls: no long press, and home stands down.
            removeCallbacks(longPress)
            touch.onScrolled(this)
        }
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && appWidgetId > 0) onSize(appWidgetId, w, h)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }

    /**
     * True when a view of the widget's content under ([x], [y]) (this view's coordinates) can scroll [direction]
     * (1 toward the end, -1 toward the start) along the vertical axis when [vertical], else the horizontal one. A
     * stack of cards (StackView) counts as scrolling both ways vertically: it is swiped up and down.
     */
    fun canScrollAt(x: Float, y: Float, vertical: Boolean, direction: Int): Boolean = scrolls(this, x, y, vertical, direction)

    /**
     * The view that draws a widget's background, in [content] (its provider's views): the one view marked
     * `@android:id/background` (Android 12's widget guidelines); else, going down from [content] through views that draw
     * no background and hold exactly one visible child, the first that draws a background of its own. Null when there
     * is none to tell apart (several marked, or the content branches before anything draws a background).
     */
    private fun widgetBackground(content: View): View? {
        var marked: View? = null
        var count = 0
        fun visit(view: View) {
            if (count > 1 || !view.isVisible) return
            if (view.id == android.R.id.background) {
                marked = view
                count++
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        visit(content)
        if (count == 1) return marked
        var view = content
        while (view.isVisible) {
            if (view.background != null) return view
            val group = view as? ViewGroup ?: return null
            var only: View? = null
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (!child.isVisible) continue
                if (only != null) return null
                only = child
            }
            view = only ?: return null
        }
        return null
    }

    private fun scrolls(view: View, x: Float, y: Float, vertical: Boolean, direction: Int): Boolean {
        if (view !== this && view.isShown) {
            val can = if (vertical) view.canScrollVertically(direction) || view is StackView else view.canScrollHorizontally(direction)
            if (can) return true
        }
        if (view !is ViewGroup) return false
        for (i in view.childCount - 1 downTo 0) {
            val child = view.getChildAt(i)
            val cx = x + view.scrollX - child.left
            val cy = y + view.scrollY - child.top
            if (cx >= 0 && cy >= 0 && cx < child.width && cy < child.height && scrolls(child, cx, cy, vertical, direction)) return true
        }
        return false
    }
}
