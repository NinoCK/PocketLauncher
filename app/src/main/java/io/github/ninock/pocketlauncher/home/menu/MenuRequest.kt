package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp

/**
 * A menu drawn in the home window's own Compose tree, never in a popup window (spec §4.3): anchored to [anchor] (root
 * pixels, usually the icon it belongs to), above it when there is room and below it otherwise. Show it with
 * `HomeState.openMenu`; Back, HOME and a tap outside close it. Any part of the home window can use it (an icon's
 * long-press menu here; panel cards in Milestone F).
 *
 * [content] fills the menu: typically [MenuGroup]s of [MenuItem]s. Through [MenuScope] it can close the menu or
 * replace what it shows (an item's menu turns into its rename field, say).
 */
@Stable
class MenuRequest(
    val anchor: Rect,
    /** For tests and accessibility: the tag of the menu's surface. */
    val tag: String = MENU_TAG,
    /**
     * Also run when a tap outside closes the menu (not Back, nor an item that dismisses it): what was shown with the
     * menu goes too (a widget's resize handles, say).
     */
    val onOutsideTap: (() -> Unit)? = null,
    /**
     * A card-like menu's own width (the search bar's weather, say), within the window's margins; null for a menu as
     * wide as its items need, within the menus' usual bounds.
     */
    val width: Dp? = null,
    /**
     * For a menu as wide as its items need: how wide it may grow, when its items need more than the menus' usual
     * ceiling (a folder's size group, K1); null for the usual ceiling.
     */
    val maxWidth: Dp? = null,
    val content: @Composable MenuScope.() -> Unit,
)

/** What a menu's content can do to the menu it is in. */
interface MenuScope {
    /** Closes the menu. */
    fun dismiss()

    /** Shows [content] in this menu instead, keeping its anchor; the surface resizes on a spring. */
    fun replace(content: @Composable MenuScope.() -> Unit)
}

/** Test tag of the in-tree menu surface. */
const val MENU_TAG = "home_menu"
