package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.apps.AppShortcut
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.panel.MAX_PANEL_SHORTCUTS
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelShortcut
import io.github.ninock.pocketlauncher.core.panel.shortcutsOf
import io.github.ninock.pocketlauncher.core.panel.stillInstalled
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuScope
import io.github.ninock.pocketlauncher.icons.rememberShortcutIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** Test tag of an entry on a shortcuts card: this prefix plus the entry's id. */
const val PANEL_SHORTCUT_TAG_PREFIX = "panel_shortcut:"

/** Test tag of a shortcuts card's "Add" button. */
const val PANEL_SHORTCUTS_ADD_TAG = "panel_shortcuts_add"

/** What the shortcuts card needs to know of the apps: who is installed, their names, and which are work apps. */
private class AppFacts(apps: List<AppEntry>, private val loaded: Boolean, private val name: (AppKey) -> String?) {
    private val installed = apps.mapTo(HashSet()) { it.key.packageName to it.key.userSerial }
    private val work = apps.filter { it.profile == ProfileKind.WORK }.mapTo(HashSet()) { it.key }

    /** Until the catalog has loaded every app counts as installed, so the card doesn't flash empty. */
    fun installed(packageName: String, userSerial: Long) = !loaded || (packageName to userSerial) in installed

    fun isWork(key: AppKey) = key in work

    fun label(entry: PanelShortcut): String = when (entry) {
        is PanelShortcut.App -> name(entry.key) ?: entry.key.packageName
        is PanelShortcut.Shortcut -> entry.label
    }
}

@Composable
private fun rememberAppFacts(controller: PanelController): AppFacts {
    val catalog by controller.catalog.collectAsStateWithLifecycle()
    val hidden by controller.hiddenApps.collectAsStateWithLifecycle()
    // Labels are read when the catalog or the hidden apps change, which is when the drawer's own are rebuilt too.
    return remember(catalog, hidden) { AppFacts(catalog.apps, catalog.loaded, controller::appLabel) }
}

/**
 * The shortcuts card (L14): a grid of the apps and app shortcuts the owner picked, four to a row, with the icons and
 * names home shows; a tap opens one. Apps that were uninstalled drop out of the grid. An empty card says so and has an
 * "Add" button; once it has entries, adding, removing and reordering them is in the card's edit mode, in the strip under
 * it, like a widget's height bar.
 */
@Composable
internal fun ShortcutsCard(
    controller: PanelController,
    card: PanelCard,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
) {
    val facts = rememberAppFacts(controller)
    val stored = remember(card.extras) { shortcutsOf(card) }
    val entries = remember(stored, facts) { stillInstalled(stored, facts::installed) }
    val editing = LocalCardEdit.current?.editing == true
    PanelCardFrame(
        card,
        onLongPress,
        moves,
        footer = if (editing) {
            { ShortcutsEditor(controller, card, entries, facts) }
        } else {
            null
        },
    ) {
        Column(Modifier.padding(CardPadding)) {
            CardHeading(painterResource(R.drawable.ic_apps), stringResource(R.string.panel_card_shortcuts))
            if (entries.isEmpty()) {
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.panel_shortcuts_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (controller.state.allows(HomeAction.PANEL_ADD)) {
                    Spacer(Modifier.size(12.dp))
                    AddShortcutButton(controller, card.id)
                }
            } else {
                Spacer(Modifier.size(4.dp))
                for (row in entries.chunked(ENTRIES_PER_ROW)) {
                    Row(Modifier.fillMaxWidth()) {
                        for (entry in row) EntryCell(controller, entry, facts, Modifier.weight(1f))
                        repeat(ENTRIES_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** "Add": the picker for card [cardId], opened over the button. */
@Composable
private fun AddShortcutButton(controller: PanelController, cardId: String) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    FilledTonalButton(
        onClick = { coordinates[0]?.let(::rootBounds)?.let { controller.state.openMenu(controller.shortcutPicker(cardId, it)) } },
        modifier = Modifier.testTag(PANEL_SHORTCUTS_ADD_TAG).onPlaced { coordinates[0] = it },
    ) {
        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.panel_shortcuts_add))
    }
}

/** One entry: its icon over its name; a tap opens it, scaling up from the icon like a tap on home. */
@Composable
private fun EntryCell(controller: PanelController, entry: PanelShortcut, facts: AppFacts, modifier: Modifier) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .testTag(PANEL_SHORTCUT_TAG_PREFIX + entry.id)
            .clickable(role = Role.Button) { controller.open(entry, coordinates[0]?.let(::rootBounds)?.roundToIntRect()) }
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.onPlaced { coordinates[0] = it }) { EntryIcon(entry, facts, IconSize) }
        Spacer(Modifier.size(6.dp))
        Text(
            facts.label(entry),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** An entry's icon: the app's, or the shortcut's, as home draws them (the icon cache's, in the owner's icon style). */
@Composable
private fun EntryIcon(entry: PanelShortcut, facts: AppFacts, size: Dp) {
    when (entry) {
        is PanelShortcut.App -> AppIcon(entry.key, greyed = false, modifier = Modifier.size(size), work = facts.isWork(entry.key))
        is PanelShortcut.Shortcut -> {
            val icon = rememberShortcutIcon(entry.packageName, entry.shortcutId, entry.userSerial)
            if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(size)) else Box(Modifier.size(size))
        }
    }
}

/**
 * The shortcuts card's edit strip, under it while the panel is in edit mode: each entry with a handle to drag it by
 * and a Remove, then "Add" (until the card holds [MAX_PANEL_SHORTCUTS]).
 */
@Composable
private fun ShortcutsEditor(controller: PanelController, card: PanelCard, entries: List<PanelShortcut>, facts: AppFacts) {
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
        ReorderColumn(
            ids = remember(entries) { entries.map { it.id } },
            moveUp = stringResource(R.string.a11y_card_move_up),
            moveDown = stringResource(R.string.a11y_card_move_down),
            onReorder = { controller.reorderShortcuts(card.id, it) },
        ) { id, reorder ->
            val entry = entries.firstOrNull { it.id == id } ?: return@ReorderColumn
            val label = facts.label(entry)
            Row(
                (if (reorder.lifted) reorder.row.background(MaterialTheme.colorScheme.surfaceContainerHighest) else reorder.row)
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(reorder.handle.requiredSize(48.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_drag_indicator), contentDescription = null)
                }
                EntryIcon(entry, facts, EditIconSize)
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
                IconButton(onClick = { controller.removeShortcut(card.id, entry.id) }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.panel_shortcuts_remove, label))
                }
            }
        }
        if (entries.size < MAX_PANEL_SHORTCUTS && controller.state.allows(HomeAction.PANEL_ADD)) {
            Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) { AddShortcutButton(controller, card.id) }
        }
    }
}

/**
 * The "Add" picker for the shortcuts card [cardId], in the menu layer: every app the launcher lists, in the drawer's
 * order of names, with hidden apps marked (the owner may pick one on purpose: it is still theirs to put on a card); a
 * tap on an app turns the menu into that app's own list (the app itself, then its shortcuts). A pick adds the entry
 * and closes the menu.
 */
@Composable
fun MenuScope.ShortcutPicker(controller: PanelController, cardId: String) {
    var chosen by remember { mutableStateOf<AppEntry?>(null) }
    val app = chosen
    if (app == null) {
        AppList(controller, onApp = { chosen = it })
    } else {
        AppEntries(controller, cardId, app, onBack = { chosen = null }, onPicked = { dismiss() })
    }
}

@Composable
private fun AppList(controller: PanelController, onApp: (AppEntry) -> Unit) {
    val catalog by controller.catalog.collectAsStateWithLifecycle()
    val hidden by controller.hiddenApps.collectAsStateWithLifecycle()
    val apps = remember(catalog, hidden) {
        val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        catalog.apps.map { it to (controller.appLabel(it.key) ?: it.label) }.sortedWith { a, b -> collator.compare(a.second, b.second) }
    }
    MenuGroup {
        Text(
            stringResource(R.string.panel_shortcuts_pick_app),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        LazyColumn(Modifier.heightIn(max = PickerListHeight)) {
            items(apps, key = { it.first.key.flatten() }) { (app, label) ->
                MenuItem(
                    label,
                    icon = null,
                    onClick = { onApp(app) },
                    leading = { AppIcon(app.key, greyed = false, modifier = Modifier.size(24.dp), work = app.profile == ProfileKind.WORK) },
                    trailing = if (app.key.flatten() in hidden) {
                        {
                            Icon(
                                painterResource(R.drawable.ic_visibility_off),
                                contentDescription = stringResource(R.string.panel_shortcuts_hidden_app),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 12.dp).size(20.dp),
                            )
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "pick_" + app.key.flatten()),
                )
            }
        }
    }
}

/** [app]'s own list in the picker: back, the app itself, then the shortcuts it publishes (read off the main thread). */
@Composable
private fun AppEntries(controller: PanelController, cardId: String, app: AppEntry, onBack: () -> Unit, onPicked: () -> Unit) {
    val shortcuts by produceState<List<AppShortcut>?>(null, app.key) { value = withContext(Dispatchers.IO) { controller.shortcutsOf(app.key) } }
    val name = controller.appLabel(app.key) ?: app.label
    MenuGroup {
        MenuItem(
            name,
            rememberVectorPainter(Icons.AutoMirrored.Rounded.ArrowBack),
            onClick = onBack,
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "pick_back"),
        )
        MenuItem(
            stringResource(R.string.panel_shortcuts_the_app, name),
            icon = null,
            onClick = {
                onPicked()
                controller.addShortcut(cardId, PanelShortcut.App(app.key))
            },
            leading = { AppIcon(app.key, greyed = false, modifier = Modifier.size(24.dp), work = app.profile == ProfileKind.WORK) },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "pick_app"),
        )
        shortcuts?.forEach { shortcut ->
            MenuItem(
                shortcut.label,
                icon = null,
                enabled = shortcut.enabled,
                onClick = {
                    onPicked()
                    controller.addShortcut(cardId, PanelShortcut.Shortcut(shortcut.packageName, shortcut.id, shortcut.userSerial, shortcut.label))
                },
                leading = {
                    val icon = rememberShortcutIcon(shortcut.info, shortcut.userSerial)
                    if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "pick_" + shortcut.id),
            )
        }
    }
}

/** How wide the picker is: a card-like menu, as the topics menu is. */
internal val ShortcutPickerWidth = 320.dp

private val PickerListHeight = 440.dp
private const val ENTRIES_PER_ROW = 4
private val IconSize = 48.dp
private val EditIconSize = 32.dp
