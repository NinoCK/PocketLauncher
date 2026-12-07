package io.github.ninock.pocketlauncher.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.apps.drawerApps
import io.github.ninock.pocketlauncher.core.drawer.CustomTab
import io.github.ninock.pocketlauncher.core.drawer.DrawerGroups
import io.github.ninock.pocketlauncher.core.drawer.MAX_GROUP_NAME
import io.github.ninock.pocketlauncher.core.drawer.appOrder
import io.github.ninock.pocketlauncher.core.search.AppIndex
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.prefs.Prefs
import java.text.Collator
import java.util.Locale
import java.util.UUID

/** Test tag of a custom tab's row in Settings › Drawer: this prefix plus the tab's id. */
const val DRAWER_TAB_ROW_TAG_PREFIX = "setting:drawer_tabs:"

/** Test tags of Add a tab, and of the tab editor's name field, search field, Save and Delete. */
const val DRAWER_TAB_ADD_TAG = "setting:drawer_tabs:add"
const val TAB_EDITOR_NAME_TAG = "tab_editor:name"
const val TAB_EDITOR_SEARCH_TAG = "tab_editor:search"
const val TAB_EDITOR_SAVE_TAG = "tab_editor:save"
const val TAB_EDITOR_DELETE_TAG = "tab_editor:delete"

/** Test tag of an app's row in the tab editor: this prefix plus the flattened app key. */
const val TAB_EDITOR_APP_TAG_PREFIX = "tab_editor:app:"

/**
 * Settings › Drawer › Tabs (L11): the drawer's own tabs, after All (and Work), one list item each: its name, how many
 * of its apps the drawer shows, and Move up / Move down; a tap opens it in the tab editor. Then Add a tab. The editor is
 * a sheet ([TabEditor]), shown from here so it stays while the list scrolls.
 */
@Composable
internal fun drawerTabCells(): List<CustomCell> {
    val vm = LocalSettingsViewModel.current
    val stored = rememberStored(Prefs.DrawerGroups) ?: return emptyList()
    val groups = remember(stored) { DrawerGroups.decode(stored) }
    val apps = rememberChoosableApps()
    val shown = remember(apps) { apps.mapTo(HashSet()) { it.key } }
    // The tab in the editor: its id (a new tab's is made up as Add a tab is tapped); null while the editor is shut.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    editing?.let { id -> TabEditor(id, groups.tab(id), apps, onDone = { editing = null }) }
    val move: (String, Int) -> Unit = { id, by -> vm.update(Prefs.DrawerGroups) { DrawerGroups.decode(it).movedTab(id, by).encode() } }
    val tabs = groups.tabs.mapIndexed { index, tab ->
        CustomCell(tab.id) { shapes, highlighted ->
            val count = tab.apps.count { it in shown }
            SegmentedListItem(
                onClick = { editing = tab.id },
                shapes = shapes,
                modifier = Modifier.testTag(DRAWER_TAB_ROW_TAG_PREFIX + tab.id),
                colors = rowColors(highlighted),
                supportingContent = { Text(pluralStringResource(R.plurals.settings_drawer_tab_apps, count, count)) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { move(tab.id, -1) }, enabled = index > 0) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.settings_item_move_up, tab.name))
                        }
                        IconButton(onClick = { move(tab.id, 1) }, enabled = index < groups.tabs.lastIndex) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.settings_item_move_down, tab.name))
                        }
                    }
                },
            ) { Text(tab.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    val add = CustomCell("add") { shapes, highlighted ->
        SegmentedListItem(
            onClick = { editing = UUID.randomUUID().toString() },
            shapes = shapes,
            modifier = Modifier.testTag(DRAWER_TAB_ADD_TAG),
            colors = rowColors(highlighted),
            leadingContent = { Icon(Icons.Rounded.Add, contentDescription = null) },
            supportingContent = if (groups.tabs.isEmpty()) ({ Text(stringResource(R.string.settings_drawer_tab_add_summary)) }) else null,
        ) { Text(stringResource(R.string.settings_drawer_tab_add)) }
    }
    return tabs + add
}

/** The apps a tab can have: every app the drawer lists (personal and work, hidden ones left out, renamed ones as renamed), A to Z. */
@Composable
private fun rememberChoosableApps(): List<AppEntry> {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val hidden = rememberStored(Prefs.HiddenApps).orEmpty()
    val labels = rememberStored(Prefs.AppLabels).orEmpty()
    val catalog by graph.catalog.state.collectAsStateWithLifecycle()
    return remember(catalog, hidden, labels) {
        val order = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        drawerApps(catalog.apps, hidden, labels).sortedWith(appOrder(order))
    }
}

/**
 * The tab editor (L11): a sheet with the tab's name, a search field, and every app the drawer lists with a checkbox
 * (work apps with the work badge; the apps already in the tab first, as it opened). Save stores the tab (a new one at
 * the end), and is there once it has a name; Delete, for a tab that exists, asks first. [tab] is null for a new tab,
 * whose id is [id].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabEditor(id: String, tab: CustomTab?, apps: List<AppEntry>, onDone: () -> Unit) {
    val vm = LocalSettingsViewModel.current
    var name by rememberSaveable(id) { mutableStateOf(tab?.name.orEmpty()) }
    var query by rememberSaveable(id) { mutableStateOf("") }
    var chosen by rememberSaveable(id) { mutableStateOf(tab?.apps?.map { it.flatten() }.orEmpty()) }
    var confirmDelete by rememberSaveable(id) { mutableStateOf(false) }
    // The apps in the tab come first, as they were when it opened, so ticking one doesn't move it.
    val firstChosen = rememberSaveable(id) { chosen }
    val ordered = remember(apps, firstChosen) {
        val first = firstChosen.toHashSet()
        apps.filter { it.key.flatten() in first } + apps.filterNot { it.key.flatten() in first }
    }
    val index = remember(ordered) { AppIndex(ordered) { it.label } }
    val listed = remember(index, ordered, query) { if (query.isBlank()) ordered else index.search(query).map { it.item } }
    // Chosen apps the drawer doesn't list now (hidden ones) stay in the tab, but aren't counted.
    val chosenShown = remember(ordered, chosen) {
        val listedKeys = ordered.mapTo(HashSet()) { it.key.flatten() }
        chosen.count { it in listedKeys }
    }
    val save = {
        val keys = chosen.mapNotNull { AppKey.parse(it) }
        vm.update(Prefs.DrawerGroups) { DrawerGroups.decode(it).withTab(CustomTab(id, name, keys)).encode() }
        onDone()
    }
    ModalBottomSheet(onDismissRequest = onDone, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Text(
            stringResource(if (tab == null) R.string.settings_drawer_tab_new else R.string.settings_drawer_tab_edit),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        OutlinedTextField(
            value = name,
            // A name keeps at most MAX_GROUP_NAME characters: typing stops there.
            onValueChange = { if (it.codePointCount(0, it.length) <= MAX_GROUP_NAME) name = it },
            label = { Text(stringResource(R.string.settings_drawer_tab_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).testTag(TAB_EDITOR_NAME_TAG),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.settings_drawer_tab_search)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).testTag(TAB_EDITOR_SEARCH_TAG),
        )
        Text(
            pluralStringResource(R.plurals.settings_drawer_tab_chosen, chosenShown, chosenShown),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(listed, key = { it.key.flatten() }) { app ->
                val flat = app.key.flatten()
                val checked = flat in chosen
                val toggle = { chosen = if (checked) chosen - flat else chosen + flat }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Checkbox, onClick = toggle)
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                        .testTag(TAB_EDITOR_APP_TAG_PREFIX + flat),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AppIcon(app.key, greyed = false, modifier = Modifier.size(40.dp), work = app.profile == ProfileKind.WORK)
                    Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Checkbox(checked = checked, onCheckedChange = null)
                }
            }
            if (listed.isEmpty() && query.isNotBlank()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.search_no_apps, query),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tab != null) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag(TAB_EDITOR_DELETE_TAG)) {
                    Text(stringResource(R.string.settings_drawer_tab_delete))
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDone) { Text(stringResource(R.string.settings_cancel)) }
            }
            Button(onClick = save, enabled = name.isNotBlank(), modifier = Modifier.testTag(TAB_EDITOR_SAVE_TAG)) {
                Text(stringResource(R.string.menu_save))
            }
        }
    }
    if (confirmDelete && tab != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.settings_drawer_tab_delete_title, tab.name)) },
            text = { Text(stringResource(R.string.settings_drawer_tab_delete_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        vm.update(Prefs.DrawerGroups) { DrawerGroups.decode(it).withoutTab(id).encode() }
                        onDone()
                    },
                ) { Text(stringResource(R.string.settings_drawer_tab_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.settings_cancel)) } },
        )
    }
}
