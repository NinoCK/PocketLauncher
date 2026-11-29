package io.github.ninock.pocketlauncher.widgets

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Outline
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.StackView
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
 * - **Corners** (API 31+): clipped to the system's widget radius; the framework's own outline writes after each
 *   asynchronous apply are ignored while the launcher owns the outline.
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
        val radius = context.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
        super.setOutlineProvider(
            object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
            },
        )
        super.setClipToOutline(true)
        ownsOutline = true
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
