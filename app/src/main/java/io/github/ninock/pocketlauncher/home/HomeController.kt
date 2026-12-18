package io.github.ninock.pocketlauncher.home

import android.appwidget.AppWidgetProviderInfo
import android.content.res.Resources
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.roundToIntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.actions.toAction
import io.github.ninock.pocketlauncher.apps.AppShortcut
import io.github.ninock.pocketlauncher.core.panel.PanelShortcut
import io.github.ninock.pocketlauncher.panel.CardAdd
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.IconSwipes
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.gestures.setIconSwipe as withIconSwipe
import io.github.ninock.pocketlauncher.core.home.opensFullScreen
import io.github.ninock.pocketlauncher.core.search.ShortcutEntry
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.icons.IconRef
import io.github.ninock.pocketlauncher.core.icons.setItemCustomIcon
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.addPage
import io.github.ninock.pocketlauncher.core.layout.moveToDock
import io.github.ninock.pocketlauncher.core.layout.moveToPage
import io.github.ninock.pocketlauncher.core.layout.placeOnPage
import io.github.ninock.pocketlauncher.core.layout.removeEmptyPages
import io.github.ninock.pocketlauncher.core.layout.removeFromStack as withoutStackWidget
import io.github.ninock.pocketlauncher.core.layout.removeItem
import io.github.ninock.pocketlauncher.core.layout.reorderInStack
import io.github.ninock.pocketlauncher.core.layout.renameItem
import io.github.ninock.pocketlauncher.core.layout.resizeFolder
import io.github.ninock.pocketlauncher.core.layout.undoRemoval
import io.github.ninock.pocketlauncher.core.drag.Drop
import io.github.ninock.pocketlauncher.core.notifications.ActiveNotification
import io.github.ninock.pocketlauncher.core.widgets.CellBounds
import io.github.ninock.pocketlauncher.core.widgets.bringToFront as raisedAbove
import io.github.ninock.pocketlauncher.core.widgets.newWidgetItem
import io.github.ninock.pocketlauncher.core.widgets.overlapsAnother
import io.github.ninock.pocketlauncher.core.widgets.resizeEdges
import io.github.ninock.pocketlauncher.core.widgets.resizeWidget
import io.github.ninock.pocketlauncher.core.widgets.sendToBack as loweredBelow
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuFacts
import io.github.ninock.pocketlauncher.core.widgets.WidgetSpans
import io.github.ninock.pocketlauncher.core.widgets.joinsStack
import io.github.ninock.pocketlauncher.core.widgets.setWidgetPadding as paddedOrNot
import io.github.ninock.pocketlauncher.core.widgets.stackSpans
import io.github.ninock.pocketlauncher.core.widgets.widgetMenuRows
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.drawer.DrawerFolderActions
import io.github.ninock.pocketlauncher.home.drag.DragController
import io.github.ninock.pocketlauncher.home.drag.DragHost
import io.github.ninock.pocketlauncher.home.drag.PickUp
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.home.menu.AppMenu
import io.github.ninock.pocketlauncher.home.menu.FolderMenu
import io.github.ninock.pocketlauncher.home.menu.FolderMenuMaxWidth
import io.github.ninock.pocketlauncher.home.menu.ICON_PICKER_TAG
import io.github.ninock.pocketlauncher.home.menu.IconPicker
import io.github.ninock.pocketlauncher.home.menu.IconPickerWidth
import io.github.ninock.pocketlauncher.home.menu.IconTarget
import io.github.ninock.pocketlauncher.home.menu.SearchShortcutMenu
import io.github.ninock.pocketlauncher.home.menu.ShortcutMenu
import io.github.ninock.pocketlauncher.home.widget.StackSwipes
import io.github.ninock.pocketlauncher.home.widget.WidgetMenu
import io.github.ninock.pocketlauncher.widgets.WidgetController
import io.github.ninock.pocketlauncher.widgets.WidgetProvider
import io.github.ninock.pocketlauncher.widgets.WidgetTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** Where a long-pressed or tapped item lives, as its menu and actions need it. */
enum class ItemPlace { HOME, DOCK, FOLDER, DRAWER }

/**
 * The home window's interactions in one place: taps, long presses (menu, then drag), the menus' actions, folders,
 * edit mode, and the accessible alternatives to dragging. It owns the [drag] controller and is its [DragHost]. Every
 * layout change goes through [HomeViewModel.editor] (written once, refusals reported in-tree).
 *
 * Provided to the tree as [LocalHomeController]; composables built without one (tests, the settings preview) fall
 * back to plain taps.
 */
@Stable
class HomeController(
    val state: HomeState,
    private val vm: HomeViewModel,
    private val runner: ActionRunner,
    private val scope: CoroutineScope,
    private val snackbar: SnackbarHostState,
    private val resources: Resources,
) : DragHost {
    lateinit var drag: DragController
        internal set

    /** The home pager, set by the workspace; null before it is composed. */
    var pager: PagerState? = null

    /** L11: the drawer's folders: opening one, its menu, and putting apps in and out. */
    val drawerFolders: DrawerFolderActions = DrawerFolderActions(this, vm, scope)

    /** Pages added with the add-page slot in this edit-mode session: kept, even while empty, until edit mode closes. */
    private var addedPages: Set<String> by mutableStateOf(emptySet())

    /**
     * The key of the page after the last one (shown while dragging and in edit mode), and the id the page made from it
     * gets: a drop onto it, or the add-page button, makes a page under the very key the pager already shows. Renewed
     * once that page exists.
     */
    var newPageKey: String by mutableStateOf(newId())
        private set

    /** The page after the last became a real page: the next one gets a fresh key. */
    fun renewNewPageKey() {
        newPageKey = newId()
    }

    // DragHost.

    override fun shown(): HomeModel? = vm.home.value

    /** What home shows now, followed live (a menu showing an item's stored state reads it). */
    val model: StateFlow<HomeModel?> get() = vm.home

    override suspend fun edit(undoable: Boolean, transform: (Layout, HomeGeometry) -> Layout?): EditResult =
        vm.editor.edit(undoable = undoable, transform = transform)

    override suspend fun awaitShown(layout: Layout) {
        withTimeoutOrNull(SHOW_TIMEOUT_MS) { vm.home.first { it?.source === layout } }
    }

    override fun keepPages(): Set<String> = addedPages

    override fun newPageId(): String = newPageKey

    override fun currentPage(): Int = pager?.currentPage ?: 0

    override fun pageCount(): Int = pager?.pageCount ?: 1

    override fun showPage(index: Int) = state.goToPage(index, animate = true)

    override fun uninstall(key: AppKey) {
        if (!runner.run(Action.Uninstall(key))) vm.say(R.string.home_uninstall_failed)
    }

    override fun say(message: Int) = vm.say(message)

    override fun removed(before: Layout, after: Layout) = offerUndo(R.string.home_removed, before, after)

    init {
        // I4: the home screen lock follows its setting (once it has loaded); a refused action says so. Turning it on
        // closes edit mode and the rest of what changes the layout (HomeState.setLock).
        state.onLocked = ::showLocked
        scope.launch { vm.homeLocked.filterNotNull().collect(state::setLock) }
    }

    /** The pager settled on page [pageId] (null for the page after the last). */
    fun onPageShown(pageId: String?) {
        if (pageId != null) vm.onPageShown(pageId)
    }

    // Taps.

    /**
     * A tap on a home, dock or folder tile: open it, unless edit mode is up (a tap on a page leaves edit mode). A small
     * folder opens as its pop-up card; a large one full screen, growing out of its card (`:core` opensFullScreen).
     */
    fun onTileTap(tile: HomeTile, icon: LayoutCoordinates?) {
        if (state.editMode) {
            state.exitEditMode()
            return
        }
        val bounds = icon?.let(::rootBoundsOrNull)
        when (tile.kind) {
            ItemKind.APP -> tile.app?.let { launch(Action.LaunchApp(it, bounds?.roundToIntRect())) }
            ItemKind.SHORTCUT -> tile.shortcut?.let { launch(Action.LaunchShortcut(it.packageName, it.shortcutId, it.userSerial, bounds?.roundToIntRect())) }
            ItemKind.FOLDER -> if (bounds != null) state.openFolder(OpenFolder(tile.id, bounds, fullScreen = opensFullScreen(tile.folderStyle)))
            ItemKind.WIDGET, ItemKind.STACK -> Unit
        }
    }

    private fun launch(action: Action) {
        if (!runner.run(action)) vm.say(R.string.launch_failed)
    }

    // Long presses.

    /**
     * A long press on a placed tile at [at] (root pixels): its menu opens, and moving on drags it. While home is locked
     * an app still shows its menu (shortcuts, App info) and nothing drags; a folder or a shortcut, whose menus only
     * change the layout, shows the "locked" message instead.
     */
    fun onTileLongPress(tile: HomeTile, icon: LayoutCoordinates, at: Offset, picture: @Composable () -> Unit) {
        val item = vm.home.value?.layout?.item(tile.id) ?: return
        val place = placeOf(item)
        val uninstallable = tile.app?.takeIf { tile.kind == ItemKind.APP && vm.catalog.canUninstall(it) }
        val menu = menuFor(tile, place, icon)
        drag.longPress(PickUp(item, isNew = false, uninstall = uninstallable, icon = icon, picture = picture, menu = menu), at)
        if (menu == null && state.locked) showLocked()
    }

    /** Opens a tile's menu without arming a drag (an accessibility long click). */
    fun showMenu(tile: HomeTile, icon: LayoutCoordinates) {
        val item = vm.home.value?.layout?.item(tile.id) ?: return
        val menu = menuFor(tile, placeOf(item), icon)
        if (menu != null) state.openMenu(menu) else if (state.locked) showLocked()
    }

    /** A long press on a drawer app: its menu; moving on closes the drawer and drags a new item onto home. */
    fun onDrawerLongPress(entry: AppEntry, icon: LayoutCoordinates, at: Offset, picture: @Composable () -> Unit) {
        val item = newAppItem(entry.key)
        val uninstallable = entry.key.takeIf { vm.catalog.canUninstall(it) }
        val pickUp = PickUp(
            item = item,
            isNew = true,
            uninstall = uninstallable,
            icon = icon,
            picture = picture,
            menu = drawerMenu(entry, icon),
            onDragStart = { state.closeDrawer() },
        )
        drag.longPress(pickUp, at)
    }

    fun showDrawerMenu(entry: AppEntry, icon: LayoutCoordinates) {
        drawerMenu(entry, icon)?.let(state::openMenu)
    }

    private fun menuFor(tile: HomeTile, place: ItemPlace, icon: LayoutCoordinates): MenuRequest? {
        val anchor = rootBoundsOrNull(icon) ?: return null
        return when (tile.kind) {
            ItemKind.APP -> tile.app?.let { key -> MenuRequest(anchor) { AppMenu(this@HomeController, key, tile, place, icon) } }
            // Edit and Remove, and a folder's rename, remove and size, all change the layout.
            ItemKind.SHORTCUT -> if (state.locked) null else MenuRequest(anchor) { ShortcutMenu(this@HomeController, tile) }
            // K1: a folder's menu may grow wide enough for its size group's longest label on one line.
            ItemKind.FOLDER -> if (state.locked) null else MenuRequest(anchor, maxWidth = FolderMenuMaxWidth) { FolderMenu(this@HomeController, tile) }
            ItemKind.WIDGET, ItemKind.STACK -> null
        }
    }

    private fun drawerMenu(entry: AppEntry, icon: LayoutCoordinates): MenuRequest? {
        val anchor = rootBoundsOrNull(icon) ?: return null
        return MenuRequest(anchor) {
            AppMenu(this@HomeController, entry.key, tile = null, place = ItemPlace.DRAWER, icon = icon, drawerLabel = entry.label)
        }
    }

    // What the menus do.

    /** Shortcuts for [key]'s menu (binder calls: call off the main thread). */
    fun shortcutsFor(key: AppKey): List<AppShortcut> = vm.shortcuts.forApp(key)

    /** [shortcutsFor]'s last answer for [key] when it is still current; no binder call. */
    fun cachedShortcutsFor(key: AppKey): List<AppShortcut>? = vm.shortcuts.cachedForApp(key)

    fun canUninstall(key: AppKey): Boolean = vm.catalog.canUninstall(key)

    /** [icon] may have left the screen while the menu was open (its tile went away): then no launch animation. */
    fun launchShortcut(shortcut: AppShortcut, icon: LayoutCoordinates?) =
        launch(Action.LaunchShortcut(shortcut.packageName, shortcut.id, shortcut.userSerial, boundsOf(icon)))

    fun openAppInfo(key: AppKey, icon: LayoutCoordinates?) {
        if (!runner.run(Action.OpenAppInfo(key, boundsOf(icon)))) vm.say(R.string.home_app_info_failed)
    }

    fun uninstallApp(key: AppKey) = uninstall(key)

    /** L1: opens [notification] of [key]'s app from its menu, growing from [icon] while it is still on screen. */
    fun openNotification(notification: ActiveNotification, key: AppKey, icon: LayoutCoordinates?) =
        launch(Action.OpenNotification(notification.key, key, boundsOf(icon)))

    /** L1: dismisses [notification] from its app's menu. */
    fun dismissNotification(notification: ActiveNotification) = vm.dismissNotification(notification.key)

    /** Places [shortcut] on the page in view (its first free cell, else a later or new page); pinned by merging. */
    fun pinToHome(shortcut: AppShortcut) = pinToHome(shortcut.packageName, shortcut.id, shortcut.userSerial, shortcut.label)

    private fun pinToHome(packageName: String, shortcutId: String, userSerial: Long, label: String) {
        if (!allowed(HomeAction.PIN_SHORTCUT)) return
        val item = LayoutItem(
            id = UUID.randomUUID().toString(),
            kind = ItemKind.SHORTCUT,
            container = Container.Page(""),
            target = ItemTarget.shortcut(packageName, shortcutId, userSerial),
            label = label,
        )
        placeNew(item, R.string.home_added_to_page)
    }

    /**
     * A long press on a shortcut found by search (L10): its menu, Add to home, anchored to its row's [icon]; while home
     * is locked it says so instead, as a placed shortcut's long press does.
     */
    fun showSearchShortcutMenu(entry: ShortcutEntry, label: String, icon: LayoutCoordinates) {
        if (state.locked) return showLocked()
        val anchor = rootBoundsOrNull(icon) ?: return
        state.openMenu(MenuRequest(anchor) { SearchShortcutMenu { pinToHome(entry.packageName, entry.id, entry.userSerial, label) } })
    }

    /**
     * "Add to panel" on a shortcut of an app's menu (L14): [shortcut] goes on the panel's first shortcuts card, which is
     * made when the panel has none. Says how it went.
     */
    fun addToPanel(shortcut: AppShortcut) {
        if (!allowed(HomeAction.PANEL_ADD)) return
        scope.launch {
            val entry = PanelShortcut.Shortcut(shortcut.packageName, shortcut.id, shortcut.userSerial, shortcut.label)
            when (vm.panel.addShortcut(null, entry)) {
                CardAdd.ADDED -> vm.say(R.string.panel_shortcut_added)
                CardAdd.FULL -> vm.say(R.string.panel_shortcuts_full)
                CardAdd.DUPLICATE -> vm.say(R.string.panel_shortcuts_duplicate)
                CardAdd.UNREADABLE, CardAdd.FAILED -> vm.say(R.string.home_save_failed)
            }
        }
    }

    /** Adds [key]'s app to the page in view (the drawer menu's Add to home, and its accessibility action). */
    fun addToHome(key: AppKey) {
        if (allowed(HomeAction.ADD_TO_HOME)) placeNew(newAppItem(key), R.string.home_added_to_page)
    }

    private fun placeNew(item: LayoutItem, done: Int) {
        val page = currentRealPage()
        scope.launch {
            val result = vm.editor.edit { layout, geometry -> placeOnPage(layout, item, page, geometry.grid, ::newId) }
            report(result) {
                val index = it.layout.pages.indexOfFirst { p -> it.layout.itemsOnPage(p.id).any { i -> i.id == item.id } }
                vm.say(done, index + 1)
            }
        }
    }

    /** Removes the item [id] from home, offering Undo (a widget keeps its id until the offer lapses). */
    fun remove(id: String) {
        if (!allowed(HomeAction.REMOVE)) return
        scope.launch {
            val result = vm.editor.edit(undoable = true) { layout, _ -> removeItem(layout, id).let { removeEmptyPages(it, addedPages) } }
            report(result) { offerUndo(R.string.home_removed, it.before, it.layout) }
        }
    }

    /**
     * Hides [key]'s app from the drawer; when it came from a placed item [itemId], that item leaves home too. All or
     * nothing: the item is taken off first, and if that can't be saved nothing is hidden; if hiding can't be saved,
     * the item goes back. Then it offers Undo, which shows the app again and puts the item back.
     */
    fun hide(key: AppKey, itemId: String?) {
        if (!allowed(HomeAction.HIDE)) return
        scope.launch {
            val removal = itemId?.let { id -> vm.editor.edit { layout, _ -> removeItem(layout, id).let { removeEmptyPages(it, addedPages) } } }
            if (removal is EditResult.Refused) {
                // The item stays on home, so the app isn't hidden either: one honest message.
                vm.say(R.string.home_save_failed)
                return@launch
            }
            val saved = removal as? EditResult.Saved
            if (!vm.editor.setHidden(key, true)) {
                saved?.let { undo(it.before, it.layout) }
                vm.say(R.string.home_save_failed)
                return@launch
            }
            val choice = snackbar.showSnackbar(
                resources.getString(R.string.home_hidden),
                actionLabel = resources.getString(R.string.home_undo),
                duration = SnackbarDuration.Short,
            )
            if (choice == SnackbarResult.ActionPerformed) {
                if (!vm.editor.setHidden(key, false)) vm.say(R.string.home_save_failed)
                if (saved != null) undo(saved.before, saved.layout)
            }
        }
    }

    /** Renames placed item [id] ([original]: what it shows without an override). */
    fun rename(id: String, label: String, original: String?) {
        val kind = vm.home.value?.layout?.item(id)?.kind
        if (!allowed(if (kind == ItemKind.FOLDER) HomeAction.FOLDER_RENAME else HomeAction.RENAME)) return
        scope.launch { report(vm.editor.edit { layout, _ -> renameItem(layout, id, label, original) }) {} }
    }

    /**
     * Makes folder [id] small, Large · 4 or Large · 9 (its menu's size choice), through `:core`'s fit and push logic.
     * When its page has no room for a large folder nothing changes, and the snackbar says so.
     */
    fun setFolderStyle(id: String, style: FolderStyle) {
        if (!allowed(HomeAction.FOLDER_SIZE)) return
        scope.launch {
            val result = vm.editor.edit { layout, geometry -> resizeFolder(layout, id, style, geometry.grid) }
            if (result is EditResult.NotPossible) vm.say(R.string.folder_size_no_room) else report(result) {}
        }
    }

    /** Sets the drawer label of [key]'s app; blank restores its own label. */
    fun renameApp(key: AppKey, label: String) {
        if (!allowed(HomeAction.RENAME)) return
        scope.launch { if (!vm.editor.setAppLabel(key, label, vm.originalLabel(key))) vm.say(R.string.home_save_failed) }
    }

    /** The label [key]'s app shows in the drawer (its override, else its own). */
    fun drawerLabel(key: AppKey): String = vm.appLabel(key) ?: vm.originalLabel(key) ?: key.packageName

    fun originalLabel(key: AppKey): String? = vm.originalLabel(key)

    /** L4: turns the menu showing into the icon picker for [target], where the menu was (its Edit's icon). */
    fun openIconPicker(target: IconTarget) {
        val anchor = state.menu?.anchor ?: return
        state.openMenu(MenuRequest(anchor, tag = ICON_PICKER_TAG, width = IconPickerWidth) { IconPicker(this@HomeController, target) })
    }

    /**
     * L4: sets [target]'s custom icon to [icon], or back to its own with null: an app's everywhere it shows, a placed
     * shortcut's or folder's its own. Gated like renaming it.
     */
    fun setCustomIcon(target: IconTarget, icon: IconRef?) {
        when (target) {
            is IconTarget.App -> {
                if (!allowed(HomeAction.RENAME)) return
                scope.launch { if (!vm.editor.setAppIcon(target.key, icon)) vm.say(R.string.home_save_failed) }
            }
            is IconTarget.Item -> {
                val kind = vm.home.value?.layout?.item(target.id)?.kind
                if (!allowed(if (kind == ItemKind.FOLDER) HomeAction.FOLDER_RENAME else HomeAction.RENAME)) return
                scope.launch { report(vm.editor.edit { layout, _ -> setItemCustomIcon(layout, target.id, icon) }) {} }
            }
        }
    }

    // Edit mode.

    /** The add-page slot: a new empty page after the last, kept until edit mode closes. Never while home is locked. */
    fun addPage() {
        if (!allowed(HomeAction.ADD_PAGE)) return
        val id = newPageKey
        scope.launch {
            val result = vm.editor.edit { layout, _ -> addPage(layout, id) }
            report(result) {
                addedPages = addedPages + id
                state.goToPage(it.layout.pages.lastIndex, animate = true)
            }
        }
    }

    /** Edit mode closed: pages left empty go (never the last). */
    fun onEditModeClosed() {
        addedPages = emptySet()
        scope.launch {
            val result = vm.editor.edit { layout, _ -> removeEmptyPages(layout) }
            if (result is EditResult.Refused) vm.say(R.string.home_save_failed)
        }
    }

    // Widgets.

    /** The home window's widgets: the add flow, Reconfigure, and the shared host with its views. */
    val widgets: WidgetController get() = vm.widgets

    /** A launchable activity of [packageName] in profile [userSerial], for its icon; null when it has none. */
    fun appKeyFor(packageName: String, userSerial: Long): AppKey? =
        vm.catalog.state.value.apps.firstOrNull { it.key.packageName == packageName && it.key.userSerial == userSerial }?.key

    /**
     * A long press on the placed widget [tile] at [at] (root pixels), whose view sits at [view] (spec §5.1): its menu
     * opens and, when it can be resized, its resize handles show with it; moving on drags it instead (pushing others
     * aside, the menu and the handles giving way); [picture] is a snapshot of the widget. The menu is on top, so Back
     * closes it first and then the handles; a tap outside closes both; dragging a handle closes the menu.
     */
    /** [beforeDrag] runs as a drag starts from this long press, before the widget is lifted (not for a menu alone). */
    fun onWidgetLongPress(
        tile: HomeTile,
        view: LayoutCoordinates,
        at: Offset,
        beforeDrag: () -> Unit = {},
        picture: @Composable () -> Unit,
    ) {
        val item = vm.home.value?.layout?.item(tile.id) ?: return
        val pageId = (item.container as? Container.Page)?.pageId
        val handles = pageId != null && state.allows(HomeAction.WIDGET_RESIZE) && hasResizeHandles(tile)
        val menu = widgetMenu(tile, view, clearOfHandles = handles, onOutsideTap = if (handles) state::stopResize else null)
        val pickUp = PickUp(item, isNew = false, uninstall = null, icon = view, picture = picture, menu = menu, onDragStart = {
            beforeDrag()
            state.stopResize()
        })
        drag.longPress(pickUp, at)
        if (menu == null && state.locked) showLocked()
        if (handles && menu != null && state.menu === menu) {
            state.startResize(WidgetResize(tile.id, pageId))
            // The menu goes back on top of the handles' layer.
            state.openMenu(menu)
        }
    }

    /** True when [tile]'s widget can be resized here: its provider (loaded already: the tile shows it) allows it. */
    private fun hasResizeHandles(tile: HomeTile): Boolean = canResize(tile, cachedOnly = true)

    /**
     * True when [tile]'s widget can take another size on home: its provider's sizes and resize modes (with its
     * Padding's inset counted; for a stack, what all its widgets allow) leave room to change along some axis. See
     * [resizeLimits].
     */
    fun canResize(tile: HomeTile, cachedOnly: Boolean = false): Boolean {
        if (tile.container !is Container.Page) return false
        val limits = resizeLimits(tile, cachedOnly) ?: return false
        return resizeEdges(limits.minSpan, limits.maxSpan).isNotEmpty()
    }

    /**
     * The spans [tile] may be resized to: its provider's, its Padding's inset counted; for a widget stack (L7), what
     * every one of its widgets' providers allows (`:core`'s stackSpans). Null while none is known. With [cachedOnly]
     * only providers known already count (no binder call); otherwise the others are asked, so call it off the main
     * thread.
     */
    fun resizeLimits(tile: HomeTile, cachedOnly: Boolean = false): WidgetSpans? {
        val padding = tile.widget?.padding ?: true
        val members = if (tile.kind == ItemKind.STACK) tile.stackMembers else listOf(tile)
        val spans = members.mapNotNull { member ->
            val id = member.widget?.widgetId ?: return@mapNotNull null
            val info: AppWidgetProviderInfo? = if (cachedOnly) widgets.host.cachedInfo(id) else widgets.host.info(id)
            info?.let { widgets.spansFor(widgets.host.sizeSpecOf(it), padding) }
        }
        return if (tile.kind == ItemKind.STACK) stackSpans(tile.span, spans) else spans.singleOrNull()
    }

    /** Opens a widget's menu without arming a drag (an accessibility action). */
    fun showWidgetMenu(tile: HomeTile, view: LayoutCoordinates) {
        val menu = widgetMenu(tile, view)
        if (menu != null) state.openMenu(menu) else if (state.locked) showLocked()
    }

    /**
     * [tile]'s menu, anchored to its widget; with [clearOfHandles], far enough from the widget's edges that the resize
     * handles on them and the menu never cover each other.
     */
    private fun widgetMenu(
        tile: HomeTile,
        view: LayoutCoordinates,
        clearOfHandles: Boolean = false,
        onOutsideTap: (() -> Unit)? = null,
    ): MenuRequest? {
        if (state.locked && !lockedWidgetHasMenu(tile)) return null
        val bounds = rootBoundsOrNull(view) ?: return null
        val anchor = if (clearOfHandles) bounds.inflate(HANDLE_CLEARANCE_DP * resources.displayMetrics.density) else bounds
        return MenuRequest(anchor, onOutsideTap = onOutsideTap) { WidgetMenu(this@HomeController, tile) }
    }

    /** While home is locked, a widget's menu has something to show only when it can be reconfigured. */
    private fun lockedWidgetHasMenu(tile: HomeTile): Boolean {
        val id = tile.widget?.widgetId ?: return false
        val info = widgets.host.cachedInfo(id)
        val facts = WidgetMenuFacts(bound = info != null, resizable = false, reconfigurable = info != null && widgets.host.canReconfigure(info), locked = true)
        return widgetMenuRows(facts).isNotEmpty()
    }

    /** True when the item [id] overlaps another on its page: its menu then offers Bring to front and Send to back. */
    fun overlaps(id: String): Boolean = vm.home.value?.layout?.let { overlapsAnother(it, id) } ?: false

    /** The widget's menu's Resize: its handles show (or stay, after a long press), over home. */
    fun startResize(tile: HomeTile) {
        if (!allowed(HomeAction.WIDGET_RESIZE)) return
        val pageId = (vm.home.value?.layout?.item(tile.id)?.container as? Container.Page)?.pageId ?: return
        state.startResize(WidgetResize(tile.id, pageId))
    }

    /**
     * The widget menu's Padding (I4): the widget [id] inset in its cells ([padding] on) or edge to edge, written once;
     * the widget is laid out again at its new size and tells its provider.
     */
    fun setWidgetPadding(id: String, padding: Boolean) {
        if (!allowed(HomeAction.WIDGET_PADDING)) return
        scope.launch { report(vm.editor.edit { layout, _ -> paddedOrNot(layout, id, padding) }) {} }
    }

    /**
     * Writes a widget's new bounds (a resize handle let go), pushing what they cover aside; the widget then reports its
     * new size to its provider. A refusal is told in the snackbar; [onResult] gets the outcome, so the frame can spring
     * back when it wasn't saved.
     */
    fun resizeTo(id: String, bounds: CellBounds, onResult: (EditResult) -> Unit = {}) {
        if (!allowed(HomeAction.WIDGET_RESIZE)) {
            vm.home.value?.layout?.let { onResult(EditResult.Unchanged(it)) }
            return
        }
        scope.launch {
            val result = vm.editor.edit { layout, geometry -> resizeWidget(layout, id, bounds, geometry.grid) }
            report(result) {}
            onResult(result)
        }
    }

    fun bringToFront(id: String) {
        if (!allowed(HomeAction.WIDGET_STACKING)) return
        scope.launch { report(vm.editor.edit { layout, _ -> raisedAbove(layout, id) }) {} }
    }

    fun sendToBack(id: String) {
        if (!allowed(HomeAction.WIDGET_STACKING)) return
        scope.launch { report(vm.editor.edit { layout, _ -> loweredBelow(layout, id) }) {} }
    }

    /**
     * A tap on a widget in the picker: added to the picker's target (home: the page in view's first fitting spot).
     * Nothing is added while home is locked (the picker closes).
     */
    fun addWidget(provider: WidgetProvider) {
        val target = when (val t = state.pickerTarget) {
            PickerTarget.Home -> WidgetTarget.HomePage(currentRealPage())
            is PickerTarget.PanelCard -> WidgetTarget.PanelCard(t.position, pageId = t.pageId)
            is PickerTarget.Stack -> WidgetTarget.Stack(t.itemId)
        }
        state.closeWidgetPicker()
        if (!allowed(if (target is WidgetTarget.PanelCard) HomeAction.PANEL_ADD else HomeAction.ADD_WIDGET)) return
        // A widget joining a stack is drawn with the stack's Padding, so its sizes count that.
        val padding = (target as? WidgetTarget.Stack)?.let { vm.home.value?.layout?.item(it.itemId)?.widgetPadding } ?: true
        vm.widgets.add(provider, target, padding)
    }

    /**
     * A long press on a widget in the picker (adding to home): moving on closes the picker and drags the widget, at
     * its size on home, to place it exactly; the drop runs the add flow there.
     */
    fun onPickerLongPress(provider: WidgetProvider, preview: LayoutCoordinates, at: Offset, picture: @Composable () -> Unit) {
        if (state.pickerTarget != PickerTarget.Home || !allowed(HomeAction.ADD_WIDGET)) return
        val spans = vm.widgets.spansFor(provider.size)
        val item = newWidgetItem(newId(), 0, provider.choice.provider, provider.choice.userSerial, spans.span, spans.minSpan)
        val size = cellSizePx()?.let { Size(it.width * spans.span.w, it.height * spans.span.h) }
        val pickUp = PickUp(
            item = item,
            isNew = true,
            uninstall = null,
            icon = preview,
            picture = picture,
            menu = null,
            onDragStart = { state.closeWidgetPicker() },
            size = size,
            place = { drop, newPageId -> placeDropped(provider, drop, newPageId) },
        )
        drag.longPress(pickUp, at)
    }

    private fun placeDropped(provider: WidgetProvider, drop: Drop, newPageId: String) {
        if (!allowed(HomeAction.ADD_WIDGET)) return
        val target = when (drop) {
            is Drop.OnPage -> WidgetTarget.HomeCell(drop.pageId, drop.cell.x, drop.cell.y)
            is Drop.OnNewPage -> WidgetTarget.HomeNewPage(newPageId, drop.cell.x, drop.cell.y)
            else -> return
        }
        vm.widgets.add(provider, target)
    }

    /** One cell of the page in view, as drawn now (root pixels). */
    private fun cellSizePx(): Size? {
        val model = vm.home.value ?: return null
        val page = model.pages.getOrNull(currentRealPage()) ?: return null
        val bounds = drag.targetBounds("page:${page.id}") ?: return null
        val grid = model.geometry.grid
        return Size(bounds.width / grid.columns, bounds.height / grid.rows)
    }

    // L7: widget stacks.

    /** Home's widget stacks, for the swipe that shows another of a stack's widgets. */
    val stacks = StackSwipes()

    /** A widget's or a stack's Add to stack: the picker, listing only the widgets that fit [tile]'s span. */
    fun addToStack(tile: HomeTile) {
        if (!allowed(HomeAction.ADD_WIDGET)) return
        state.stopResize()
        state.openWidgetPicker(PickerTarget.Stack(tile.id))
    }

    /**
     * Whether the picker lists [provider] now: always, except when it adds to a stack, which takes only a widget whose
     * smallest size (with the stack's Padding) fits its span (`:core`'s joinsStack).
     */
    fun pickerLists(provider: WidgetProvider): Boolean {
        val target = state.pickerTarget as? PickerTarget.Stack ?: return true
        val item = vm.home.value?.layout?.item(target.itemId) ?: return false
        return joinsStack(widgets.spansFor(provider.size, item.widgetPadding), item.span)
    }

    /**
     * Stack [stackId] showing its widget [memberId], its swipe having settled there: stored as just that, lock or not
     * (HomeAction.STACK_SWIPE moves nothing). Returns once home shows it, or a moment later.
     */
    suspend fun showInStack(stackId: String, memberId: String) {
        val result = vm.editor.showInStack(stackId, memberId)
        if (result is EditResult.Saved) awaitShown(result.layout) else report(result) {}
    }

    /** Edit stack's new order: stack [stackId]'s widgets as [ids], first to last. */
    fun reorderStack(stackId: String, ids: List<String>) {
        if (!allowed(HomeAction.STACK_EDIT)) return
        scope.launch {
            report(vm.editor.edit { layout, _ -> ids.foldIndexed(layout) { rank, acc, id -> reorderInStack(acc, stackId, id, rank) } }) {}
        }
    }

    /**
     * Edit stack's remove: the widget [memberId] taken out of stack [stackId], offering Undo (its id is freed once the
     * offer lapses). A stack left with one widget turns back into it.
     */
    fun removeFromStack(stackId: String, memberId: String) {
        if (!allowed(HomeAction.STACK_EDIT)) return
        scope.launch {
            val result = vm.editor.edit(undoable = true) { layout, _ -> withoutStackWidget(layout, stackId, memberId) }
            report(result) { offerUndo(R.string.home_removed, it.before, it.layout) }
        }
    }

    // Accessibility: a simple alternative to dragging.

    /** The custom accessibility actions of a placed tile: moves, Remove, App info and Hide. */
    fun tileActions(tile: HomeTile, icon: () -> LayoutCoordinates?): List<CustomAccessibilityAction> {
        val model = vm.home.value ?: return emptyList()
        val item = model.layout.item(tile.id) ?: return emptyList()
        val actions = ArrayList<CustomAccessibilityAction>()
        val pageIndex = (item.container as? Container.Page)?.let { model.layout.pageIndex(it.pageId) }
        // While home is locked (I4), only App info is left: the moves, Remove and Hide change the layout.
        val moves = state.allows(HomeAction.MOVE)
        if (moves && item.container !is Container.Folder) {
            if (pageIndex != null && pageIndex > 0) actions += action(R.string.a11y_move_previous_page) { move(tile.id, pageIndex - 1) }
            if (pageIndex != null) actions += action(R.string.a11y_move_next_page) { move(tile.id, pageIndex + 1) }
            if (item.container == Container.Dock) {
                actions += action(R.string.a11y_move_to_page) { move(tile.id, currentRealPage()) }
            } else if (!item.showsWidget && !item.folderStyle.isLarge) {
                actions += action(R.string.a11y_move_to_dock) { moveToDock(tile.id) }
            }
        } else if (moves) {
            actions += action(R.string.a11y_move_out_of_folder) { move(tile.id, currentRealPage()) }
        }
        if (state.allows(HomeAction.REMOVE)) {
            actions += action(if (tile.kind == ItemKind.FOLDER) R.string.menu_remove_folder else R.string.menu_remove) { remove(tile.id) }
        }
        tile.app?.let { key ->
            actions += action(R.string.menu_app_info) { openAppInfo(key, icon()) }
            if (state.allows(HomeAction.HIDE)) actions += action(R.string.menu_hide) { hide(key, tile.id) }
        }
        return actions
    }

    /**
     * The custom accessibility actions of a drawer app: Add to home (instead of dragging), App info and Hide; while home
     * is locked, App info alone.
     */
    fun drawerActions(entry: AppEntry, icon: () -> LayoutCoordinates?): List<CustomAccessibilityAction> = buildList {
        if (state.allows(HomeAction.ADD_TO_HOME)) add(action(R.string.menu_add_to_home) { addToHome(entry.key) })
        add(action(R.string.menu_app_info) { openAppInfo(entry.key, icon()) })
        if (state.allows(HomeAction.HIDE)) add(action(R.string.menu_hide) { hide(entry.key, null) })
    }

    private fun move(id: String, pageIndex: Int) {
        if (!allowed(HomeAction.MOVE)) return
        scope.launch {
            val result = vm.editor.edit { layout, geometry -> moveToPage(layout, id, pageIndex, geometry.grid, ::newId) }
            report(result) {
                val page = it.layout.pages.indexOfFirst { p -> it.layout.itemsOnPage(p.id).any { i -> i.id == id } }
                vm.say(R.string.a11y_moved_to_page, page + 1)
                state.goToPage(page, animate = true)
            }
        }
    }

    private fun moveToDock(id: String) {
        if (!allowed(HomeAction.MOVE)) return
        scope.launch {
            val result = vm.editor.edit { layout, geometry -> moveToDock(layout, id, geometry.dock) }
            if (result is EditResult.NotPossible) vm.say(R.string.a11y_dock_full) else report(result) { vm.say(R.string.a11y_moved_to_dock) }
        }
    }

    private fun action(label: Int, run: () -> Unit) = CustomAccessibilityAction(resources.getString(label)) {
        run()
        true
    }

    // I4: the home screen lock.

    /**
     * The lock's gate for a layout change from here ([HomeState.allows]): true when [action] may go ahead; false, with
     * the "locked" message, while home is locked. The menus and gestures that would lead here already leave such
     * actions out; this is the last word for everything that writes the layout from home.
     */
    private fun allowed(action: HomeAction): Boolean {
        if (state.allows(action)) return true
        showLocked()
        return false
    }

    private var lockedShown = false

    /**
     * "Home screen is locked", with Unlock, which opens Settings › Home where the lock is (the long press on empty space
     * while locked, and any gated action). One at a time: presses while it shows don't queue more.
     */
    fun showLocked() {
        if (lockedShown) return
        lockedShown = true
        scope.launch {
            try {
                val choice = snackbar.showSnackbar(
                    resources.getString(R.string.home_locked),
                    actionLabel = resources.getString(R.string.home_unlock),
                    duration = SnackbarDuration.Short,
                )
                if (choice == SnackbarResult.ActionPerformed && !runner.run(Action.OpenSettings(SettingsSection.HOME))) {
                    vm.say(R.string.settings_no_app)
                }
            } finally {
                lockedShown = false
            }
        }
    }

    // L6: gesture actions.

    /** The first pointer of the gesture under way, and the icon with swipe actions of its own it went down on. */
    private var firstPointer: PointerId? = null
    private var pressedIcon: IconPress? = null

    /** A new gesture began at home's root with [pointer]: no icon is pressed yet. */
    fun onGestureStart(pointer: PointerId) {
        firstPointer = pointer
        pressedIcon = null
    }

    /**
     * [pointer] went down on an icon with [swipes] of its own, drawn at [icon]. Only the gesture's first pointer counts:
     * a second finger landing on an icon doesn't give the first one's swipe to it.
     */
    fun onIconPressed(swipes: IconSwipes, icon: LayoutCoordinates?, pointer: PointerId) {
        if (pointer == firstPointer) pressedIcon = IconPress(swipes, icon)
    }

    /** The swipe actions of the icon the gesture under way began on; none when it began anywhere else. */
    val pressedSwipes: IconSwipes get() = pressedIcon?.swipes ?: IconSwipes.NONE

    /** Runs the pressed icon's action for its swipe in [direction]; an app or a shortcut opens out of the icon. */
    fun runIconSwipe(direction: SwipeDirection) {
        val press = pressedIcon ?: return
        runGesture(press.swipes.action(direction), boundsOf(press.icon))
    }

    /**
     * Runs a gesture's [action] (Nothing does nothing), an app or a shortcut scaling up from [bounds] when given. One
     * that couldn't open says so; the system actions say why themselves (the service's hint or message).
     */
    fun runGesture(action: GestureAction, bounds: IntRect? = null) {
        val run = action.toAction(bounds) ?: return
        if (runner.run(run)) return
        when (run) {
            is Action.LaunchApp, is Action.LaunchShortcut -> vm.say(R.string.launch_failed)
            is Action.OpenSettings -> vm.say(R.string.settings_no_app)
            else -> Unit
        }
    }

    /** Sets the action of a swipe in [direction] on item [id]'s icon (its menu's Swipe actions); Nothing removes it. */
    fun setIconSwipe(id: String, direction: SwipeDirection, action: GestureAction) {
        if (!allowed(HomeAction.SWIPE_ACTIONS)) return
        scope.launch { report(vm.editor.edit { layout, _ -> withIconSwipe(layout, id, direction, action) }) {} }
    }

    /** The apps a gesture can be set to open, as the drawer lists them (hidden apps left out). */
    fun pickableApps(): List<AppEntry> = vm.drawer.value?.let { it.all + it.work.orEmpty() }.orEmpty()

    /** Every app, hidden ones too, with the label the drawer gives it: what names the app or shortcut a gesture opens. */
    fun namedApps(): List<AppEntry> = vm.catalog.state.value.apps.map { app -> vm.appLabel(app.key)?.let { app.copy(label = it) } ?: app }

    private class IconPress(val swipes: IconSwipes, val icon: LayoutCoordinates?)

    // Helpers.

    private suspend fun report(result: EditResult, onSaved: (EditResult.Saved) -> Unit) {
        when (result) {
            is EditResult.Saved -> onSaved(result)
            is EditResult.Refused -> vm.say(R.string.home_save_failed)
            is EditResult.NotPossible -> vm.say(R.string.home_no_room)
            is EditResult.Unchanged -> Unit
        }
    }

    /**
     * Offers Undo for the removal from [before] to [after]. Widgets it removed keep their ids until the offer is
     * decided; then the ids of those that didn't come back are freed.
     */
    private fun offerUndo(message: Int, before: Layout, after: Layout) =
        offerUndo(message, undo = { undo(before, after) }, decided = { vm.editor.releaseWidgets(before, after) })

    /**
     * Shows [message] with Undo in home's snackbar: [undo] runs when it is tapped, and [decided] runs once the offer is
     * over either way (tapped, lapsed or dismissed, even if the window goes meanwhile), which is where a removal frees
     * the widget ids it held. Home's removals and the panel's cards share it.
     */
    fun offerUndo(message: Int, undo: suspend () -> Unit, decided: suspend () -> Unit) {
        scope.launch {
            try {
                val choice = snackbar.showSnackbar(resources.getString(message), actionLabel = resources.getString(R.string.home_undo), duration = SnackbarDuration.Short)
                if (choice == SnackbarResult.ActionPerformed) undo()
            } finally {
                withContext(NonCancellable) { decided() }
            }
        }
    }

    private suspend fun undo(before: Layout, after: Layout) {
        val result = vm.editor.edit { current, geometry -> undoRemoval(before, after, current, geometry.grid, geometry.dock, ::newId) }
        if (result is EditResult.Refused) vm.say(R.string.home_save_failed)
    }

    /** The real page in view (not the trailing new page). */
    private fun currentRealPage(): Int {
        val pages = vm.home.value?.pages?.size ?: 1
        return currentPage().coerceIn(0, (pages - 1).coerceAtLeast(0))
    }

    private fun placeOf(item: LayoutItem): ItemPlace = when (item.container) {
        is Container.Page -> ItemPlace.HOME
        Container.Dock -> ItemPlace.DOCK
        is Container.Folder -> ItemPlace.FOLDER
        is Container.Stack -> ItemPlace.HOME
    }

    private fun newAppItem(key: AppKey) = LayoutItem(
        id = UUID.randomUUID().toString(),
        kind = ItemKind.APP,
        container = Container.Page(""),
        target = ItemTarget.app(key),
    )

    private fun newId(): String = UUID.randomUUID().toString()

    /** [coordinates]' bounds in root pixels, or null once they have left the screen (asking then would throw). */
    private fun rootBoundsOrNull(coordinates: LayoutCoordinates): Rect? =
        coordinates.takeIf { it.isAttached }?.let { it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false) }

    /** Bounds of [coordinates] in root pixels, rounded, for an action's launch animation; null when detached. */
    fun boundsOf(coordinates: LayoutCoordinates?): IntRect? = coordinates?.let(::rootBoundsOrNull)?.roundToIntRect()

    private companion object {
        const val SHOW_TIMEOUT_MS = 700L

        /** Half a resize handle's touch target: the menu keeps this far from a resizable widget's edges. */
        const val HANDLE_CLEARANCE_DP = 24f
    }
}

/** The home window's [HomeController]; null outside home (tests that build parts alone, the settings preview). */
val LocalHomeController = staticCompositionLocalOf<HomeController?> { null }
