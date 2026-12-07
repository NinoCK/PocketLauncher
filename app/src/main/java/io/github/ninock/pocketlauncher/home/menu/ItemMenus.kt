package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.apps.AppShortcut
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.ItemPlace
import io.github.ninock.pocketlauncher.icons.rememberShortcutIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tag of a menu row: this prefix plus the row's name ("info", "hide", "edit", "remove", "uninstall", …). */
const val MENU_ITEM_TAG_PREFIX = "menu:"

/** Test tag of the menu's shortcuts group. */
const val MENU_SHORTCUTS_TAG = "menu_shortcuts"

/** Test tag of the rename field's text field. */
const val RENAME_FIELD_TAG = "rename_field"

/**
 * An app's long-press menu (spec §5.1, §5.2), the same on home, in the dock, in folders and in the drawer:
 * - L1: while notification dots are on, its newest notifications ([NotificationsGroup]): tap one to open it;
 * - its shortcuts (`LauncherApps.getShortcuts`, dynamic and manifest), loaded off the main thread: tap one to open it,
 *   or its pin button to place it on home;
 * - App info; Edit (rename, in place); Hide; Remove (placed items); Uninstall (apps that can be).
 * In the drawer it also offers Add to home. [tile] is the placed item, null in the drawer.
 *
 * While home is locked (I4) the entries that change the layout (Add to home, the shortcuts' pin buttons, Edit, Hide,
 * Remove) are left out: the shortcuts, App info and Uninstall stay.
 */
@Composable
fun MenuScope.AppMenu(
    controller: HomeController,
    key: AppKey,
    tile: HomeTile?,
    place: ItemPlace,
    icon: LayoutCoordinates?,
    drawerLabel: String? = null,
) {
    // Known shortcuts show on the first frame, so the menu doesn't grow (and slide up) once they arrive; they are
    // still read again in the background.
    val shortcuts by produceState(controller.cachedShortcutsFor(key), key) { value = withContext(Dispatchers.IO) { controller.shortcutsFor(key) } }
    val canUninstall = remember(key) { controller.canUninstall(key) }
    val state = controller.state
    NotificationsGroup(controller, key, icon)
    shortcuts?.takeIf { it.isNotEmpty() }?.let { list ->
        MenuGroup(Modifier.testTag(MENU_SHORTCUTS_TAG)) {
            list.forEach { shortcut ->
                ShortcutRow(controller, shortcut, icon, pinnable = state.allows(HomeAction.PIN_SHORTCUT), panelable = state.allows(HomeAction.PANEL_ADD))
            }
        }
    }
    MenuGroup {
        if (place == ItemPlace.DRAWER && state.allows(HomeAction.ADD_TO_HOME)) {
            MenuItem(
                stringResource(R.string.menu_add_to_home),
                rememberVectorPainter(Icons.Rounded.Add),
                onClick = {
                    dismiss()
                    controller.addToHome(key)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "add"),
            )
        }
        MenuItem(
            stringResource(R.string.menu_app_info),
            rememberVectorPainter(Icons.Rounded.Info),
            onClick = {
                dismiss()
                controller.openAppInfo(key, icon)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "info"),
        )
        if (state.allows(HomeAction.RENAME)) MenuItem(
            stringResource(R.string.menu_edit),
            rememberVectorPainter(Icons.Rounded.Edit),
            onClick = {
                if (tile != null) {
                    // A placed item's own label; without one it shows the drawer's.
                    val original = controller.drawerLabel(key)
                    replace { RenameField(R.string.menu_rename_app, tile.label, original) { controller.rename(tile.id, it, original) } }
                } else {
                    val shown = drawerLabel ?: controller.drawerLabel(key)
                    replace { RenameField(R.string.menu_rename_app, shown, controller.originalLabel(key)) { controller.renameApp(key, it) } }
                }
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "edit"),
        )
        if (state.allows(HomeAction.HIDE)) MenuItem(
            stringResource(R.string.menu_hide),
            painterResource(R.drawable.ic_visibility_off),
            onClick = {
                dismiss()
                controller.hide(key, tile?.id)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "hide"),
        )
        if (tile != null && state.allows(HomeAction.REMOVE)) {
            MenuItem(
                stringResource(R.string.menu_remove),
                rememberVectorPainter(Icons.Rounded.Close),
                onClick = {
                    dismiss()
                    controller.remove(tile.id)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "remove"),
            )
        }
        if (canUninstall) {
            MenuItem(
                stringResource(R.string.menu_uninstall),
                rememberVectorPainter(Icons.Rounded.Delete),
                onClick = {
                    dismiss()
                    controller.uninstallApp(key)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "uninstall"),
            )
        }
    }
}

/** A placed shortcut's menu: rename it, or remove it from home (which unpins it once no other copy shows it). */
@Composable
fun MenuScope.ShortcutMenu(controller: HomeController, tile: HomeTile) {
    MenuGroup {
        MenuItem(
            stringResource(R.string.menu_edit),
            rememberVectorPainter(Icons.Rounded.Edit),
            onClick = { replace { RenameField(R.string.menu_rename_shortcut, tile.label, null) { controller.rename(tile.id, it, null) } } },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "edit"),
        )
        MenuItem(
            stringResource(R.string.menu_remove),
            rememberVectorPainter(Icons.Rounded.Close),
            onClick = {
                dismiss()
                controller.remove(tile.id)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "remove"),
        )
    }
}

/** The menu of a shortcut found by search (L10): Add to home, which [onAdd] does. */
@Composable
fun MenuScope.SearchShortcutMenu(onAdd: () -> Unit) {
    MenuGroup {
        MenuItem(
            stringResource(R.string.menu_add_to_home),
            rememberVectorPainter(Icons.Rounded.Add),
            onClick = {
                dismiss()
                onAdd()
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "add"),
        )
    }
}

/**
 * A folder's menu: Rename, and Remove folder (with its apps; Undo brings them back); on a page, also its size (Small,
 * Large · 4, Large · 9), in edit mode and out of it.
 */
@Composable
fun MenuScope.FolderMenu(controller: HomeController, tile: HomeTile) {
    MenuGroup {
        MenuItem(
            stringResource(R.string.menu_rename_folder),
            rememberVectorPainter(Icons.Rounded.Edit),
            onClick = { replace { RenameField(R.string.menu_rename_folder, tile.label, null) { controller.rename(tile.id, it, null) } } },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "rename"),
        )
        MenuItem(
            stringResource(R.string.menu_remove_folder),
            rememberVectorPainter(Icons.Rounded.Delete),
            onClick = {
                dismiss()
                controller.remove(tile.id)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "remove"),
        )
    }
    if (tile.container is Container.Page) FolderSizeGroup(tile.folderStyle) { controller.setFolderStyle(tile.id, it) }
}

/**
 * A shortcut of an app's menu: tap to open it; its pin button (when [pinnable]: not while home is locked) places it on
 * home, and its panel button (when [panelable]) adds it to the left panel's shortcuts card (L14).
 */
@Composable
private fun MenuScope.ShortcutRow(controller: HomeController, shortcut: AppShortcut, icon: LayoutCoordinates?, pinnable: Boolean, panelable: Boolean) {
    MenuItem(
        label = shortcut.label,
        icon = null,
        enabled = shortcut.enabled,
        leading = {
            val bitmap = rememberShortcutIcon(shortcut.info, shortcut.userSerial)
            if (bitmap != null) Image(bitmap, contentDescription = null, modifier = Modifier.size(24.dp))
        },
        onClick = {
            dismiss()
            controller.launchShortcut(shortcut, icon)
        },
        trailing = if (!pinnable && !panelable) {
            null
        } else {
            {
                Row {
                    if (panelable) {
                        IconButton(
                            onClick = {
                                dismiss()
                                controller.addToPanel(shortcut)
                            },
                            enabled = shortcut.enabled,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_dashboard),
                                contentDescription = stringResource(R.string.menu_add_shortcut_to_panel, shortcut.label),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (pinnable) {
                        IconButton(
                            onClick = {
                                dismiss()
                                controller.pinToHome(shortcut)
                            },
                            enabled = shortcut.enabled,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_push_pin),
                                contentDescription = stringResource(R.string.menu_pin_shortcut, shortcut.label),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        },
    )
}

/**
 * The menu turned into a rename field (the Edit row): [current] selected, ready to type over. Done or Save stores it
 * through [onSave]; an empty name (or [original], the name without an override) goes back to the item's own label.
 */
@Composable
fun MenuScope.RenameField(title: Int, current: String, original: String?, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(current, selection = TextRange(0, current.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val save = {
        onSave(value.text)
        dismiss()
    }
    MenuGroup {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                placeholder = original?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(RENAME_FIELD_TAG),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { dismiss() }) { Text(stringResource(R.string.menu_cancel)) }
                Button(onClick = save, modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "save")) { Text(stringResource(R.string.menu_save)) }
            }
        }
    }
}
