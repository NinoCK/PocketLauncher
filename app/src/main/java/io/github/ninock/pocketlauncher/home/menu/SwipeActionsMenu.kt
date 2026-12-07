package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.gestureActionLabel
import io.github.ninock.pocketlauncher.apps.AppShortcut
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.icons.rememberShortcutIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tag of the list of choices for one of an icon's swipes. */
const val SWIPE_CHOICES_TAG = "swipe_choices"

/**
 * L6: an icon's Swipe actions, from its long-press menu on home and in the dock: what a swipe up and a swipe down that
 * start on it run, each leading to its choices ([SwipeChoices]). What the icon has is read live from home, so a choice
 * shows here at once.
 */
@Composable
fun MenuScope.SwipeActionsMenu(controller: HomeController, tile: HomeTile) {
    val model by controller.model.collectAsState()
    val swipes = model?.tile(tile.id)?.swipes ?: tile.swipes
    val apps = remember { controller.namedApps() }
    MenuGroup {
        SwipeRow(R.string.menu_swipe_up, Icons.Rounded.KeyboardArrowUp, gestureActionLabel(swipes.up, apps), "swipe_up", swipes.up == GestureAction.None) {
            replace { SwipeChoices(controller, tile, SwipeDirection.UP) }
        }
        SwipeRow(R.string.menu_swipe_down, Icons.Rounded.KeyboardArrowDown, gestureActionLabel(swipes.down, apps), "swipe_down", swipes.down == GestureAction.None) {
            replace { SwipeChoices(controller, tile, SwipeDirection.DOWN) }
        }
    }
}

/** One swipe of [SwipeActionsMenu]: its name over what it runs ("Same as home" when nothing of its own). */
@Composable
private fun SwipeRow(title: Int, icon: ImageVector, action: String, tag: String, asHome: Boolean, onClick: () -> Unit) {
    MenuItem(
        label = stringResource(title),
        icon = rememberVectorPainter(icon),
        onClick = onClick,
        modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + tag),
        trailing = {
            Text(
                if (asHome) stringResource(R.string.menu_swipe_as_home) else action,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp).widthIn(max = SwipeValueMaxWidth),
            )
        },
    )
}

/**
 * The choices for the icon's swipe in [direction]: an app's own shortcuts first, then what the swipe has now when it
 * is another app or shortcut, Same as home, an app or a shortcut of any app (their own lists), and the launcher's own
 * actions. Choosing one stores it and goes back to [SwipeActionsMenu].
 */
@Composable
private fun MenuScope.SwipeChoices(controller: HomeController, tile: HomeTile, direction: SwipeDirection) {
    val model by controller.model.collectAsState()
    val current = (model?.tile(tile.id)?.swipes ?: tile.swipes).action(direction)
    val own = tile.app
    val shortcuts by produceState(own?.let { controller.cachedShortcutsFor(it) }, own) {
        if (own != null) value = withContext(Dispatchers.IO) { controller.shortcutsFor(own) }
    }
    val apps = remember { controller.namedApps() }
    val choose: (GestureAction) -> Unit = { action ->
        controller.setIconSwipe(tile.id, direction, action)
        replace { SwipeActionsMenu(controller, tile) }
    }
    val title = if (direction == SwipeDirection.UP) R.string.menu_swipe_up else R.string.menu_swipe_down
    ChoiceList(stringResource(title), onBack = { replace { SwipeActionsMenu(controller, tile) } }) {
        val list = shortcuts.orEmpty()
        if (list.isNotEmpty()) {
            items(list, key = { "own:${it.id}" }) { shortcut ->
                Choice(shortcut.label, current.opens(shortcut), enabled = shortcut.enabled, leading = { ShortcutIcon(shortcut) }) {
                    choose(shortcut.toAction())
                }
            }
            item(key = "own:divider") { HorizontalDivider() }
        }
        if ((current is GestureAction.OpenApp || current is GestureAction.OpenShortcut) && list.none { current.opens(it) }) {
            item(key = "current") {
                Choice(gestureActionLabel(current, apps), selected = true, leading = { ActionIcon(current) }) { choose(current) }
            }
        }
        item(key = "none") { Choice(stringResource(R.string.menu_swipe_as_home), current == GestureAction.None) { choose(GestureAction.None) } }
        item(key = "app") {
            Choice(stringResource(R.string.gesture_action_open_app), selected = false) {
                replace { AppChoices(controller, tile, direction, forShortcut = false) }
            }
        }
        item(key = "shortcut") {
            Choice(stringResource(R.string.gesture_action_open_shortcut), selected = false) {
                replace { AppChoices(controller, tile, direction, forShortcut = true) }
            }
        }
        item(key = "divider") { HorizontalDivider() }
        items(GestureAction.builtIn.drop(1), key = { GestureAction.encode(it) }) { action ->
            Choice(gestureActionLabel(action, apps), current == action) { choose(action) }
        }
    }
}

/**
 * The drawer's apps, to choose one for the icon's swipe in [direction]: the app itself, or ([forShortcut]) one of its
 * shortcuts next.
 */
@Composable
private fun MenuScope.AppChoices(controller: HomeController, tile: HomeTile, direction: SwipeDirection, forShortcut: Boolean) {
    val apps = remember { controller.pickableApps() }
    ChoiceList(stringResource(R.string.gesture_pick_app), onBack = { replace { SwipeChoices(controller, tile, direction) } }) {
        if (apps.isEmpty()) item(key = "empty") { Choice(stringResource(R.string.gesture_action_no_apps), selected = false, enabled = false) {} }
        items(apps, key = { it.key.flatten() }) { app ->
            Choice(app.label, selected = false, leading = { AppIcon(app.key, greyed = false, Modifier.size(24.dp), work = app.profile == ProfileKind.WORK) }) {
                if (forShortcut) {
                    replace { ShortcutChoices(controller, tile, direction, app) }
                } else {
                    controller.setIconSwipe(tile.id, direction, GestureAction.OpenApp(app.key))
                    replace { SwipeActionsMenu(controller, tile) }
                }
            }
        }
    }
}

/** [app]'s shortcuts, to choose one for the icon's swipe in [direction]. */
@Composable
private fun MenuScope.ShortcutChoices(controller: HomeController, tile: HomeTile, direction: SwipeDirection, app: AppEntry) {
    val shortcuts by produceState(controller.cachedShortcutsFor(app.key), app.key) {
        value = withContext(Dispatchers.IO) { controller.shortcutsFor(app.key) }
    }
    ChoiceList(stringResource(R.string.gesture_pick_shortcut), onBack = { replace { AppChoices(controller, tile, direction, forShortcut = true) } }) {
        val list = shortcuts
        if (list != null && list.isEmpty()) {
            item(key = "empty") { Choice(stringResource(R.string.gesture_action_no_shortcuts, app.label), selected = false, enabled = false) {} }
        }
        items(list.orEmpty(), key = { it.id }) { shortcut ->
            Choice(shortcut.label, selected = false, enabled = shortcut.enabled, leading = { ShortcutIcon(shortcut) }) {
                controller.setIconSwipe(tile.id, direction, shortcut.toAction())
                replace { SwipeActionsMenu(controller, tile) }
            }
        }
    }
}

/**
 * A list of choices in one group, under a header with [title] and a way [onBack]: as wide as a menu gets and no
 * taller than [ChoicesMaxHeight], scrolling (lazily: the apps can be many) inside.
 */
@Composable
private fun ChoiceList(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    MenuGroup(Modifier.width(ChoicesWidth).testTag(SWIPE_CHOICES_TAG)) {
        Row(Modifier.fillMaxWidth().padding(end = MenuRowInset), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(rememberVectorPainter(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = stringResource(R.string.gesture_pick_back))
            }
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(Modifier.heightIn(max = ChoicesMaxHeight), content = content)
    }
}

/** One choice: [label], with [leading] when given, marked when [selected]. */
@Composable
private fun Choice(label: String, selected: Boolean, enabled: Boolean = true, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    MenuItem(
        label = label,
        icon = null,
        onClick = onClick,
        enabled = enabled,
        leading = leading,
        modifier = Modifier.semantics { this.selected = selected },
        trailing = if (selected) {
            {
                Icon(
                    rememberVectorPainter(Icons.Rounded.Check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 12.dp),
                )
            }
        } else {
            null
        },
    )
}

/** The icon of the app or shortcut [action] opens. */
@Composable
private fun ActionIcon(action: GestureAction) {
    when (action) {
        is GestureAction.OpenApp -> AppIcon(action.app, greyed = false, Modifier.size(24.dp))
        is GestureAction.OpenShortcut -> {
            val bitmap = rememberShortcutIcon(action.packageName, action.shortcutId, action.userSerial)
            if (bitmap != null) Image(bitmap, contentDescription = null, modifier = Modifier.size(24.dp))
        }
        else -> Unit
    }
}

@Composable
private fun ShortcutIcon(shortcut: AppShortcut) {
    val bitmap = rememberShortcutIcon(shortcut.info, shortcut.userSerial)
    if (bitmap != null) Image(bitmap, contentDescription = null, modifier = Modifier.size(24.dp))
}

private fun AppShortcut.toAction() = GestureAction.OpenShortcut(packageName, id, userSerial, label)

/** Whether this action opens [shortcut], whatever label it was stored with. */
private fun GestureAction.opens(shortcut: AppShortcut): Boolean =
    this is GestureAction.OpenShortcut && packageName == shortcut.packageName && shortcutId == shortcut.id && userSerial == shortcut.userSerial

/** As wide as a menu gets: the lists are lazy, so they can't size the menu to their longest row. */
private val ChoicesWidth = 280.dp

/** How tall a list of choices grows before it scrolls. */
private val ChoicesMaxHeight = 420.dp

/** How much of a swipe row the current action's name may take. */
private val SwipeValueMaxWidth = 140.dp
