package io.github.ninock.pocketlauncher.core.widgets

import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.home.homeAllows

/** One row of a widget's long-press menu (I4), on home and on a panel widget card alike. */
enum class WidgetMenuEntry {
    /** Shows the resize frame on home, or the height handle on a panel card. */
    RESIZE,

    /** Padding: On (inset in its cells or card) / Off (edge to edge). */
    PADDING,

    /** The provider's configure screen again (a stack's: the widget it shows). */
    RECONFIGURE,

    /** Add to stack: the widget picker, whose widget joins this widget or stack at its span (home only). */
    ADD_TO_STACK,

    /** Edit stack: its widgets in order, to reorder or remove one (a stack only). */
    EDIT_STACK,

    /** Bring to front (home, only while it overlaps another item). */
    TO_FRONT,

    /** Send to back (home, only while it overlaps another item). */
    TO_BACK,

    /** Remove, with Undo. */
    REMOVE,
}

/** A menu row: its [entry], and whether it can be chosen now (Resize is shown greyed for a widget of one size). */
data class WidgetMenuRow(val entry: WidgetMenuEntry, val enabled: Boolean = true)

/**
 * What a widget's menu shows:
 * - [bound]: its id still has a provider (else it is a placeholder, and only Remove applies);
 * - [resizable]: the provider's sizes and resize modes allow another size here;
 * - [reconfigurable]: it has a configure screen it can be shown again ([widgetReconfigurable]);
 * - [overlapping]: on home, it overlaps another item (stacking matters);
 * - [locked]: the home screen is locked (`:core`'s [homeAllows]);
 * - [stackable]: on a home page, so another widget can join it in a stack;
 * - [stack]: it is a widget stack (the menu is the stack's; the facts above are about the stack as a whole, and
 *   [reconfigurable] about the widget it shows).
 */
data class WidgetMenuFacts(
    val bound: Boolean,
    val resizable: Boolean,
    val reconfigurable: Boolean,
    val overlapping: Boolean = false,
    val locked: Boolean = false,
    val stackable: Boolean = false,
    val stack: Boolean = false,
)

/**
 * The rows of a widget's long-press menu, in order: Resize (always shown for a bound widget, so it can be found;
 * greyed when the provider allows no other size), Padding, Reconfigure, Add to stack (on a home page), Edit stack (a
 * stack), Bring to front and Send to back (overlapping only), Remove (a stack's removes all its widgets). While home is
 * locked only Reconfigure is left, which changes nothing on home; the list is then empty for a widget without one, and
 * home shows its "locked" message instead of a menu.
 */
fun widgetMenuRows(facts: WidgetMenuFacts): List<WidgetMenuRow> = buildList {
    val locked = facts.locked
    if (facts.bound && homeAllows(HomeAction.WIDGET_RESIZE, locked)) add(WidgetMenuRow(WidgetMenuEntry.RESIZE, enabled = facts.resizable))
    if (facts.bound && homeAllows(HomeAction.WIDGET_PADDING, locked)) add(WidgetMenuRow(WidgetMenuEntry.PADDING))
    if (facts.bound && facts.reconfigurable && homeAllows(HomeAction.WIDGET_RECONFIGURE, locked)) add(WidgetMenuRow(WidgetMenuEntry.RECONFIGURE))
    if (facts.bound && facts.stackable && homeAllows(HomeAction.ADD_WIDGET, locked)) add(WidgetMenuRow(WidgetMenuEntry.ADD_TO_STACK))
    if (facts.stack && homeAllows(HomeAction.STACK_EDIT, locked)) add(WidgetMenuRow(WidgetMenuEntry.EDIT_STACK))
    if (facts.bound && facts.overlapping && homeAllows(HomeAction.WIDGET_STACKING, locked)) {
        add(WidgetMenuRow(WidgetMenuEntry.TO_FRONT))
        add(WidgetMenuRow(WidgetMenuEntry.TO_BACK))
    }
    if (homeAllows(HomeAction.REMOVE, locked)) add(WidgetMenuRow(WidgetMenuEntry.REMOVE))
}

/**
 * True when a placed widget can be configured again from its menu: the provider has a configure activity, and either
 * declares `WIDGET_FEATURE_RECONFIGURABLE` or runs on Android before 12 ([sdk] below 31), where providers rarely
 * declared it although their configure screens can be shown again.
 */
fun widgetReconfigurable(hasConfigureActivity: Boolean, declaresReconfigurable: Boolean, sdk: Int): Boolean =
    hasConfigureActivity && (declaresReconfigurable || sdk < ANDROID_12)

private const val ANDROID_12 = 31
