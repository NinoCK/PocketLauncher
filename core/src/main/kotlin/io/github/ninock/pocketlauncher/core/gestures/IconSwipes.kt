package io.github.ninock.pocketlauncher.core.gestures

import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem

/**
 * An icon's own swipe actions (L6): what a swipe [up] and a swipe [down] that start on an app or shortcut icon on home
 * or in the dock run, [GestureAction.None] for "as home does" (up the drawer, down the swipe-down gesture's action).
 * They are kept in the item's extras under [UP_KEY] and [DOWN_KEY], as [GestureAction.encode] writes them, and set
 * from the icon's long-press menu › Swipe actions.
 */
data class IconSwipes(val up: GestureAction = GestureAction.None, val down: GestureAction = GestureAction.None) {
    /** True when neither swipe has an action of its own: the icon behaves exactly as an icon without any. */
    val isEmpty: Boolean get() = up == GestureAction.None && down == GestureAction.None

    /** The action of a swipe in [direction], None for sideways ones (they page) and for a swipe without one. */
    fun action(direction: SwipeDirection): GestureAction = when (direction) {
        SwipeDirection.UP -> up
        SwipeDirection.DOWN -> down
        SwipeDirection.LEFT, SwipeDirection.RIGHT -> GestureAction.None
    }

    companion object {
        /** The extras key of the swipe up's action. */
        const val UP_KEY = "gesture.swipe_up"

        /** The extras key of the swipe down's action. */
        const val DOWN_KEY = "gesture.swipe_down"

        /** No swipe actions. */
        val NONE = IconSwipes()

        /** The swipe actions [extras] hold; a missing or unreadable value is None. */
        fun of(extras: Map<String, String>): IconSwipes = IconSwipes(
            up = GestureAction.decode(extras[UP_KEY]) ?: GestureAction.None,
            down = GestureAction.decode(extras[DOWN_KEY]) ?: GestureAction.None,
        )

        /** The swipe actions [item] uses: its own, when it is an app or a shortcut on a page or in the dock; else none. */
        fun of(item: LayoutItem): IconSwipes = if (canHave(item)) of(item.extras) else NONE

        /**
         * Whether [item] can have swipe actions: an app or a shortcut on a page or in the dock. A folder's members keep
         * theirs while inside (it comes back when they leave) but don't use them: a swipe in a folder scrolls it.
         */
        fun canHave(item: LayoutItem): Boolean =
            item.isIcon && (item.container is Container.Page || item.container == Container.Dock)

        /**
         * [extras] with the action of a swipe in [direction] (up or down) set to [action]: stored, or removed for
         * None. Every other key stays as it is.
         */
        fun withAction(extras: Map<String, String>, direction: SwipeDirection, action: GestureAction): Map<String, String> {
            val key = when (direction) {
                SwipeDirection.UP -> UP_KEY
                SwipeDirection.DOWN -> DOWN_KEY
                SwipeDirection.LEFT, SwipeDirection.RIGHT -> return extras
            }
            return if (action == GestureAction.None) extras - key else extras + (key to GestureAction.encode(action))
        }
    }
}

/**
 * Sets the action of a swipe in [direction] on item [itemId]'s icon to [action] (None removes it). The layout is
 * returned unchanged when the item is missing, can't have swipe actions ([IconSwipes.canHave]), or already has it.
 */
fun setIconSwipe(layout: Layout, itemId: String, direction: SwipeDirection, action: GestureAction): Layout {
    val item = layout.item(itemId) ?: return layout
    if (!IconSwipes.canHave(item)) return layout
    val extras = IconSwipes.withAction(item.extras, direction, action)
    if (extras == item.extras) return layout
    return layout.copy(items = layout.items.map { if (it.id == itemId) it.copy(extras = extras) else it })
}
