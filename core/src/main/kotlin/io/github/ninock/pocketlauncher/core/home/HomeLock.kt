package io.github.ninock.pocketlauncher.core.home

/**
 * What can be done on home, in the dock, in folders, in the drawer and in the left panel's cards, as the home screen
 * lock (I4, Settings › Home › Lock home screen) sees it: whether each one changes the layout.
 *
 * While home is locked, nothing that changes the layout can be done there, so nothing is moved or removed by a long
 * press by accident; opening things, an app's shortcuts and App info, and a widget's own settings still work. A pin
 * request (another app asking to add a shortcut or a widget) still shows its card, because the user confirms it there
 * explicitly. Uninstall stays too: it changes the apps, not the layout, and the system asks before it happens.
 */
enum class HomeAction(val changesLayout: Boolean) {
    /** Open an app, a shortcut or a widget's content. */
    LAUNCH(false),

    /** Open a folder (its card, or a large folder full screen). */
    OPEN_FOLDER(false),

    /** An app's shortcuts in its menu, and opening one. */
    SHORTCUTS(false),

    /** App info, from an app's menu. */
    APP_INFO(false),

    /** Uninstall, from an app's menu (the system asks first). */
    UNINSTALL(false),

    /** A widget's own settings (Reconfigure), on home or on a panel card. */
    WIDGET_RECONFIGURE(false),

    /** Another app's pin request (a shortcut or a widget), confirmed on its card. */
    PIN_REQUEST(false),

    /** A vertical swipe on a widget stack, showing another of its widgets: which one shows, never where things are. */
    STACK_SWIPE(false),

    /** Edit mode, from a long press on empty space or from accessibility. */
    EDIT_MODE(true),

    /** Dragging anything: on home, in the dock, out of or inside a folder, from the drawer to home. */
    DRAG(true),

    /** Remove from home (an app, a shortcut, a folder with its apps, a widget). */
    REMOVE(true),

    /** Hide an app from the drawer. */
    HIDE(true),

    /** Edit: rename an item on home, or an app's drawer label. */
    RENAME(true),

    /** Add to home, from the drawer's menu, and a newly installed app's icon added by itself (Settings › Home). */
    ADD_TO_HOME(true),

    /** Pin a shortcut to home from an app's menu. */
    PIN_SHORTCUT(true),

    /** Add a page (edit mode's add-page slot). */
    ADD_PAGE(true),

    /** The accessible moves: to another page, to the dock, out of a folder. */
    MOVE(true),

    /** Add a widget (the widget picker), to home or as a panel card. */
    ADD_WIDGET(true),

    /** Resize a widget on home. */
    WIDGET_RESIZE(true),

    /** A widget's Padding, on home or on a panel card. */
    WIDGET_PADDING(true),

    /** Bring to front and Send to back. */
    WIDGET_STACKING(true),

    /** Edit stack: reorder a widget stack's widgets, or remove one. */
    STACK_EDIT(true),

    /** A folder's size: Small, Large · 4, Large · 9. */
    FOLDER_SIZE(true),

    /** Rename a folder. */
    FOLDER_RENAME(true),

    /** L11: put a drawer app in a drawer folder, take it out, or remove a drawer folder. */
    DRAWER_FOLDER(true),

    /** Reorder the panel's cards. */
    PANEL_REORDER(true),

    /** Remove a panel card. */
    PANEL_REMOVE(true),

    /** Add a panel card ("Add card"). */
    PANEL_ADD(true),

    /** Change a widget card's height. */
    PANEL_RESIZE(true),

    /** An icon's swipe actions, from its menu (L6). */
    SWIPE_ACTIONS(true),
}

/** The one rule: while home is [locked], nothing that changes the layout is allowed. */
fun homeAllows(action: HomeAction, locked: Boolean): Boolean = !locked || !action.changesLayout

/** What a long press on empty home space does. */
enum class EmptySpacePress {
    /** Edit mode comes in. */
    EDIT_MODE,

    /** A short message, "Home screen is locked", with Unlock (which opens the setting). */
    LOCKED_MESSAGE,
}

fun emptySpacePress(locked: Boolean): EmptySpacePress =
    if (homeAllows(HomeAction.EDIT_MODE, locked)) EmptySpacePress.EDIT_MODE else EmptySpacePress.LOCKED_MESSAGE

/**
 * Something open on home only to change the layout. Turning the lock on closes whatever of these is open at once
 * ([lockCloses]): an edit mode opened before it (from edit mode's Settings, say) never survives it.
 */
enum class LayoutMode(val action: HomeAction) {
    /** Edit mode, with its add-page slot. */
    EDIT_MODE(HomeAction.EDIT_MODE),

    /** A drag, armed or under way. */
    DRAG(HomeAction.DRAG),

    /** A home widget's resize frame. */
    WIDGET_RESIZE(HomeAction.WIDGET_RESIZE),

    /** The widget picker (adding to home or as a panel card). */
    WIDGET_PICKER(HomeAction.ADD_WIDGET),

    /** A panel widget card's Resize (its height handle standing out). */
    PANEL_RESIZE(HomeAction.PANEL_RESIZE),

    /** The panel's edit mode (a long press on a card): cards reordered, resized, removed and added. */
    PANEL_EDIT(HomeAction.PANEL_REORDER),
}

/** Which of the [open] modes must close now that the lock is [locked]: each one the one rule no longer allows. */
fun lockCloses(open: Set<LayoutMode>, locked: Boolean): Set<LayoutMode> =
    open.filterTo(LinkedHashSet()) { !homeAllows(it.action, locked) }
