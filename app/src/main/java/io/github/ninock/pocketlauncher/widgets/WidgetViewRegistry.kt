package io.github.ninock.pocketlauncher.widgets

import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import androidx.annotation.MainThread

/**
 * The widget views, keyed by widget id, kept outside composition (spec §6.6): a widget's view is created once and
 * reused by every `AndroidView` that shows it, so it is never recreated on recomposition, and a page paged away and
 * back gets the very same view (with its scroll position and state).
 *
 * [attach] hands the view out detached from any old parent (the holder of an `AndroidView` that left composition);
 * [detach] only takes it off its parent, which the `AndroidView`'s release does. [release] forgets a view, once its
 * widget id is deleted.
 */
@MainThread
class WidgetViewRegistry<V : View> {
    private val views = HashMap<Int, V>()

    /** The view of [widgetId], made with [create] the first time; detached from any old parent, ready to attach. */
    fun attach(widgetId: Int, create: () -> V): V {
        val view = views.getOrPut(widgetId, create)
        detach(view)
        return view
    }

    /** The view of [widgetId] when one was made. */
    fun peek(widgetId: Int): V? = views[widgetId]

    /** Takes [view] off its parent, if it has one. */
    fun detach(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
    }

    /**
     * Takes [view] off [parent] when it is still there (an `AndroidView` letting go of it); false, leaving it be, when
     * another holder has taken it meanwhile.
     */
    fun detachFrom(view: View, parent: ViewParent?): Boolean {
        if (parent == null || view.parent !== parent) return false
        (parent as? ViewGroup)?.removeView(view)
        return true
    }

    /** Forgets the view of [widgetId] (its id was deleted), detaching it first. */
    fun release(widgetId: Int): V? = views.remove(widgetId)?.also(::detach)

    val size: Int get() = views.size
}
