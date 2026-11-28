package io.github.ninock.pocketlauncher.home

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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.roundToIntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.apps.AppShortcut
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Container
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
import io.github.ninock.pocketlauncher.core.layout.removeItem
import io.github.ninock.pocketlauncher.core.layout.renameItem
import io.github.ninock.pocketlauncher.core.layout.undoRemoval
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.home.drag.DragController
import io.github.ninock.pocketlauncher.home.drag.DragHost
import io.github.ninock.pocketlauncher.home.drag.PickUp
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.home.menu.AppMenu
import io.github.ninock.pocketlauncher.home.menu.FolderMenu
import io.github.ninock.pocketlauncher.home.menu.ShortcutMenu
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

    override suspend fun edit(transform: (Layout, HomeGeometry) -> Layout?): EditResult = vm.editor.edit(transform = transform)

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

    /** The pager settled on page [pageId] (null for the page after the last). */
    fun onPageShown(pageId: String?) {
        if (pageId != null) vm.onPageShown(pageId)
    }

    // Taps.

    /** A tap on a home, dock or folder tile: open it, unless edit mode is up (a tap on a page leaves edit mode). */
    fun onTileTap(tile: HomeTile, icon: LayoutCoordinates?) {
        if (state.editMode) {
            state.exitEditMode()
            return
        }
        val bounds = icon?.let(::rootBoundsOrNull)
        when (tile.kind) {
            ItemKind.APP -> tile.app?.let { launch(Action.LaunchApp(it, bounds?.roundToIntRect())) }
            ItemKind.SHORTCUT -> tile.shortcut?.let { launch(Action.LaunchShortcut(it.packageName, it.shortcutId, it.userSerial, bounds?.roundToIntRect())) }
            ItemKind.FOLDER -> if (bounds != null) state.openFolder(OpenFolder(tile.id, bounds))
            ItemKind.WIDGET -> Unit
        }
    }

    private fun launch(action: Action) {
        if (!runner.run(action)) vm.say(R.string.launch_failed)
    }

    // Long presses.

    /** A long press on a placed tile at [at] (root pixels): its menu opens, and moving on drags it. */
    fun onTileLongPress(tile: HomeTile, icon: LayoutCoordinates, at: Offset, picture: @Composable () -> Unit) {
        val item = vm.home.value?.layout?.item(tile.id) ?: return
        val place = placeOf(item)
        val uninstallable = tile.app?.takeIf { tile.kind == ItemKind.APP && vm.catalog.canUninstall(it) }
        drag.longPress(PickUp(item, isNew = false, uninstall = uninstallable, icon = icon, picture = picture, menu = menuFor(tile, place, icon)), at)
    }

    /** Opens a tile's menu without arming a drag (an accessibility long click). */
    fun showMenu(tile: HomeTile, icon: LayoutCoordinates) {
        val item = vm.home.value?.layout?.item(tile.id) ?: return
        menuFor(tile, placeOf(item), icon)?.let(state::openMenu)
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
            ItemKind.SHORTCUT -> MenuRequest(anchor) { ShortcutMenu(this@HomeController, tile) }
            ItemKind.FOLDER -> MenuRequest(anchor) { FolderMenu(this@HomeController, tile) }
            ItemKind.WIDGET -> null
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

    fun canUninstall(key: AppKey): Boolean = vm.catalog.canUninstall(key)

    /** [icon] may have left the screen while the menu was open (its tile went away): then no launch animation. */
    fun launchShortcut(shortcut: AppShortcut, icon: LayoutCoordinates?) =
        launch(Action.LaunchShortcut(shortcut.packageName, shortcut.id, shortcut.userSerial, boundsOf(icon)))

    fun openAppInfo(key: AppKey, icon: LayoutCoordinates?) {
        if (!runner.run(Action.OpenAppInfo(key, boundsOf(icon)))) vm.say(R.string.home_app_info_failed)
    }

    fun uninstallApp(key: AppKey) = uninstall(key)

    /** Places [shortcut] on the page in view (its first free cell, else a later or new page); pinned by merging. */
    fun pinToHome(shortcut: AppShortcut) {
        val item = LayoutItem(
            id = UUID.randomUUID().toString(),
            kind = ItemKind.SHORTCUT,
            container = Container.Page(""),
            target = ItemTarget.shortcut(shortcut.packageName, shortcut.id, shortcut.userSerial),
            label = shortcut.label,
        )
        placeNew(item, R.string.home_added_to_page)
    }

    /** Adds [key]'s app to the page in view (the drawer menu's Add to home, and its accessibility action). */
    fun addToHome(key: AppKey) = placeNew(newAppItem(key), R.string.home_added_to_page)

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

    /** Removes the item [id] from home, offering Undo. */
    fun remove(id: String) {
        scope.launch {
            val result = vm.editor.edit { layout, _ -> removeItem(layout, id).let { removeEmptyPages(it, addedPages) } }
            report(result) { offerUndo(R.string.home_removed, it.before, it.layout) }
        }
    }

    /**
     * Hides [key]'s app from the drawer; when it came from a placed item [itemId], that item leaves home too. All or
     * nothing: the item is taken off first, and if that can't be saved nothing is hidden; if hiding can't be saved,
     * the item goes back. Then it offers Undo, which shows the app again and puts the item back.
     */
    fun hide(key: AppKey, itemId: String?) {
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
        scope.launch { report(vm.editor.edit { layout, _ -> renameItem(layout, id, label, original) }) {} }
    }

    /** Sets the drawer label of [key]'s app; blank restores its own label. */
    fun renameApp(key: AppKey, label: String) {
        scope.launch { if (!vm.editor.setAppLabel(key, label, vm.originalLabel(key))) vm.say(R.string.home_save_failed) }
    }

    /** The label [key]'s app shows in the drawer (its override, else its own). */
    fun drawerLabel(key: AppKey): String = vm.appLabel(key) ?: vm.originalLabel(key) ?: key.packageName

    fun originalLabel(key: AppKey): String? = vm.originalLabel(key)

    // Edit mode.

    /** The add-page slot: a new empty page after the last, kept until edit mode closes. */
    fun addPage() {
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

    // Accessibility: a simple alternative to dragging.

    /** The custom accessibility actions of a placed tile: moves, Remove, App info and Hide. */
    fun tileActions(tile: HomeTile, icon: () -> LayoutCoordinates?): List<CustomAccessibilityAction> {
        val model = vm.home.value ?: return emptyList()
        val item = model.layout.item(tile.id) ?: return emptyList()
        val actions = ArrayList<CustomAccessibilityAction>()
        val pageIndex = (item.container as? Container.Page)?.let { model.layout.pageIndex(it.pageId) }
        if (item.container !is Container.Folder) {
            if (pageIndex != null && pageIndex > 0) actions += action(R.string.a11y_move_previous_page) { move(tile.id, pageIndex - 1) }
            if (pageIndex != null) actions += action(R.string.a11y_move_next_page) { move(tile.id, pageIndex + 1) }
            if (item.container == Container.Dock) {
                actions += action(R.string.a11y_move_to_page) { move(tile.id, currentRealPage()) }
            } else if (item.kind != ItemKind.WIDGET) {
                actions += action(R.string.a11y_move_to_dock) { moveToDock(tile.id) }
            }
        } else {
            actions += action(R.string.a11y_move_out_of_folder) { move(tile.id, currentRealPage()) }
        }
        actions += action(if (tile.kind == ItemKind.FOLDER) R.string.menu_remove_folder else R.string.menu_remove) { remove(tile.id) }
        tile.app?.let { key ->
            actions += action(R.string.menu_app_info) { openAppInfo(key, icon()) }
            actions += action(R.string.menu_hide) { hide(key, tile.id) }
        }
        return actions
    }

    /** The custom accessibility actions of a drawer app: Add to home (instead of dragging), App info and Hide. */
    fun drawerActions(entry: AppEntry, icon: () -> LayoutCoordinates?): List<CustomAccessibilityAction> = listOf(
        action(R.string.menu_add_to_home) { addToHome(entry.key) },
        action(R.string.menu_app_info) { openAppInfo(entry.key, icon()) },
        action(R.string.menu_hide) { hide(entry.key, null) },
    )

    private fun move(id: String, pageIndex: Int) {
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
        scope.launch {
            val result = vm.editor.edit { layout, geometry -> moveToDock(layout, id, geometry.dock) }
            if (result is EditResult.NotPossible) vm.say(R.string.a11y_dock_full) else report(result) { vm.say(R.string.a11y_moved_to_dock) }
        }
    }

    private fun action(label: Int, run: () -> Unit) = CustomAccessibilityAction(resources.getString(label)) {
        run()
        true
    }

    // Helpers.

    private suspend fun report(result: EditResult, onSaved: (EditResult.Saved) -> Unit) {
        when (result) {
            is EditResult.Saved -> onSaved(result)
            is EditResult.Refused -> vm.say(R.string.home_save_failed)
            is EditResult.NotPossible -> vm.say(R.string.home_no_room)
            is EditResult.Unchanged -> Unit
        }
    }

    private fun offerUndo(message: Int, before: Layout, after: Layout) {
        scope.launch {
            val choice = snackbar.showSnackbar(resources.getString(message), actionLabel = resources.getString(R.string.home_undo), duration = SnackbarDuration.Short)
            if (choice == SnackbarResult.ActionPerformed) undo(before, after)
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
    }
}

/** The home window's [HomeController]; null outside home (tests that build parts alone, the settings preview). */
val LocalHomeController = staticCompositionLocalOf<HomeController?> { null }
