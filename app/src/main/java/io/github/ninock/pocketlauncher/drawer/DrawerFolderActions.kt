package io.github.ninock.pocketlauncher.drawer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.drawer.DrawerGroups
import io.github.ninock.pocketlauncher.core.drawer.DrawerItem
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.OpenFolder
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.home.menu.MenuScope
import io.github.ninock.pocketlauncher.home.menu.RenameField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale
import java.util.UUID

/**
 * What home does with the drawer's folders (L11), for [HomeController.drawerFolders]: opening one in place, its long-press
 * menu (Rename, Remove folder), and from an app's menu putting the app in a folder (one there is, or a new one) or taking
 * it out. Removing a folder only ungroups its apps, and Undo puts it back. While home is locked these changes are refused
 * with the "locked" message ([HomeAction.DRAWER_FOLDER], and [HomeAction.FOLDER_RENAME] for a rename); opening a folder
 * always works.
 */
@Stable
class DrawerFolderActions(
    private val controller: HomeController,
    private val vm: HomeViewModel,
    private val scope: CoroutineScope,
) {
    /** Opens [folder] in place over the drawer's grid, growing out of its tile's [icon]. */
    fun open(folder: DrawerItem.Folder, icon: LayoutCoordinates) {
        rootBounds(icon)?.let { controller.state.openDrawerFolder(OpenFolder(folder.id, it)) }
    }

    /** A long press on [folder]'s tile: its menu, or, while home is locked, the "locked" message (its menu only edits). */
    fun showMenu(folder: DrawerItem.Folder, icon: LayoutCoordinates) {
        if (!allowed(HomeAction.DRAWER_FOLDER)) return
        val anchor = rootBounds(icon) ?: return
        controller.state.openMenu(MenuRequest(anchor) { DrawerFolderMenu(this@DrawerFolderActions, folder) })
    }

    /** Whether home's lock lets [action] happen now. */
    fun allows(action: HomeAction): Boolean = controller.state.allows(action)

    /** Whether [key]'s app can go in a drawer folder: a personal app the drawer lists (never a work or a hidden one). */
    fun canGroup(key: AppKey): Boolean = vm.drawer.value?.all?.any { it.key == key } == true

    /** Whether [key]'s app is in a drawer folder now. */
    fun isGrouped(key: AppKey): Boolean = vm.drawerGroups.groups.value.folderOf(key) != null

    /** Folder [id]'s own name, as typed (blank when it has none), for its rename field. */
    fun storedName(id: String): String = vm.drawerGroups.groups.value.folder(id)?.name.orEmpty()

    /** The folders the drawer shows, by name: what Add to folder offers. */
    fun shownFolders(): List<DrawerItem.Folder> {
        val order = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        return vm.drawerGroups.pages.value?.all?.items.orEmpty()
            .filterIsInstance<DrawerItem.Folder>()
            .sortedWith { a, b -> order.compare(a.name, b.name) }
    }

    /** Puts [key]'s app in folder [folderId] (out of the one it was in). */
    fun addTo(key: AppKey, folderId: String) = change(HomeAction.DRAWER_FOLDER) { it.addedToFolder(key, folderId) }

    /** Makes a new folder named [name] (blank: "Folder") with [key]'s app in it. */
    fun addToNew(key: AppKey, name: String) =
        change(HomeAction.DRAWER_FOLDER) { it.withNewFolder(UUID.randomUUID().toString(), name, key) }

    /** Takes [key]'s app out of its folder; the folder goes with its last app. */
    fun removeFromFolder(key: AppKey) = change(HomeAction.DRAWER_FOLDER) { it.removedFromFolder(key) }

    /** Renames folder [folderId] to [name] (blank: "Folder" again). */
    fun rename(folderId: String, name: String) = change(HomeAction.FOLDER_RENAME) { it.renamedFolder(folderId, name) }

    /** Removes folder [folderId], its apps back among the others, offering Undo. */
    fun remove(folderId: String) {
        if (!allowed(HomeAction.DRAWER_FOLDER)) return
        val groups = vm.drawerGroups.groups.value
        val folder = groups.folder(folderId) ?: return
        val at = groups.folders.indexOf(folder)
        scope.launch {
            if (!vm.drawerGroups.edit { it.withoutFolder(folderId) }) {
                vm.say(R.string.home_save_failed)
                return@launch
            }
            controller.offerUndo(
                R.string.drawer_folder_removed,
                undo = { if (!vm.drawerGroups.edit { it.restoredFolder(folder, at) }) vm.say(R.string.home_save_failed) },
                decided = {},
            )
        }
    }

    private fun change(action: HomeAction, edit: (DrawerGroups) -> DrawerGroups) {
        if (!allowed(action)) return
        scope.launch { if (!vm.drawerGroups.edit(edit)) vm.say(R.string.home_save_failed) }
    }

    /** The lock's gate: true when [action] may go ahead; false, with the "locked" message, while home is locked. */
    private fun allowed(action: HomeAction): Boolean {
        if (allows(action)) return true
        controller.showLocked()
        return false
    }

    /** [coordinates]' bounds in root pixels, or null once they have left the screen. */
    private fun rootBounds(coordinates: LayoutCoordinates): Rect? =
        coordinates.takeIf { it.isAttached }?.let { it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false) }
}

/**
 * L11: the drawer folder entries of a drawer app's menu (`AppMenu`): Add to folder for a personal app in no folder, which
 * offers the drawer's folders by name and then New folder (asking for its name; straight to the name when there is no
 * folder yet), or Remove from folder for an app in one. None while home is locked.
 */
@Composable
fun MenuScope.DrawerFolderItems(actions: DrawerFolderActions, key: AppKey) {
    if (!actions.allows(HomeAction.DRAWER_FOLDER) || !actions.canGroup(key)) return
    if (actions.isGrouped(key)) {
        MenuItem(
            stringResource(R.string.drawer_folder_take_out),
            rememberVectorPainter(Icons.Rounded.Close),
            onClick = {
                dismiss()
                actions.removeFromFolder(key)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "folder_out"),
        )
    } else {
        MenuItem(
            stringResource(R.string.drawer_folder_add),
            painterResource(R.drawable.ic_create_new_folder),
            onClick = {
                val folders = actions.shownFolders()
                if (folders.isEmpty()) replace { NewFolderField(actions, key) } else replace { FolderChoice(actions, key, folders) }
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "folder_add"),
        )
    }
}

/** Add to folder's choice: the drawer's [folders] by name (a long list scrolls), then New folder. */
@Composable
private fun MenuScope.FolderChoice(actions: DrawerFolderActions, key: AppKey, folders: List<DrawerItem.Folder>) {
    MenuGroup {
        Text(
            stringResource(R.string.drawer_folder_add),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        Column(Modifier.heightIn(max = FolderListMaxHeight).verticalScroll(rememberScrollState())) {
            folders.forEach { folder ->
                MenuItem(
                    folder.name,
                    painterResource(R.drawable.ic_folder),
                    onClick = {
                        dismiss()
                        actions.addTo(key, folder.id)
                    },
                    modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "folder:" + folder.id),
                )
            }
        }
        MenuItem(
            stringResource(R.string.drawer_folder_new),
            painterResource(R.drawable.ic_create_new_folder),
            onClick = { replace { NewFolderField(actions, key) } },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "folder_new"),
        )
    }
}

/** New folder's name, in the menu's rename field; left empty, the folder is "Folder". */
@Composable
private fun MenuScope.NewFolderField(actions: DrawerFolderActions, key: AppKey) {
    RenameField(R.string.drawer_folder_new, "", stringResource(R.string.folder_unnamed)) { actions.addToNew(key, it) }
}

/** A drawer folder's menu: Rename, and Remove folder (its apps go back among the others; Undo brings it back). */
@Composable
fun MenuScope.DrawerFolderMenu(actions: DrawerFolderActions, folder: DrawerItem.Folder) {
    val unnamed = stringResource(R.string.folder_unnamed)
    MenuGroup {
        if (actions.allows(HomeAction.FOLDER_RENAME)) {
            MenuItem(
                stringResource(R.string.menu_rename_folder),
                rememberVectorPainter(Icons.Rounded.Edit),
                onClick = { replace { RenameField(R.string.menu_rename_folder, actions.storedName(folder.id), unnamed) { actions.rename(folder.id, it) } } },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "rename"),
            )
        }
        MenuItem(
            stringResource(R.string.menu_remove_folder),
            rememberVectorPainter(Icons.Rounded.Close),
            onClick = {
                dismiss()
                actions.remove(folder.id)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "remove"),
        )
    }
}

/** How tall Add to folder's list of folders grows before it scrolls. */
private val FolderListMaxHeight = 280.dp
