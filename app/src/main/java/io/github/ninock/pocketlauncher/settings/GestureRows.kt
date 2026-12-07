package io.github.ninock.pocketlauncher.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.gestureActionLabel
import io.github.ninock.pocketlauncher.apps.AppShortcut
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.apps.drawerApps
import io.github.ninock.pocketlauncher.core.drawer.drawerModel
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.HomeGesture
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.icons.rememberShortcutIcon
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** Test tag of the gesture action picker's list. */
const val GESTURE_PICKER_TAG = "gesture_picker"

/**
 * L6: the row of a home gesture in Settings › Gestures, [id] with [title] and [summary] (for the search): what
 * [gesture] does now, and a tap to choose another in [GestureActionDialog]. An action that needs the accessibility
 * service while it is off ([needsService]) says so; choosing one runs [onChosen]'s target (the service's explanation).
 */
internal fun gestureRow(
    gesture: HomeGesture,
    id: String,
    title: Int,
    summary: Int,
    needsService: (GestureAction) -> Boolean,
    onChosen: (GestureAction) -> SettingsTarget?,
): CustomRow = CustomRow(
    id = id,
    title = title,
    summary = summary,
    cells = { listOf(CustomCell(id) { shapes, highlighted -> GestureCell(gesture, id, title, shapes, highlighted, needsService, onChosen) }) },
    edits = listOf(Prefs.gesture(gesture)),
)

@Composable
private fun GestureCell(
    gesture: HomeGesture,
    id: String,
    title: Int,
    shapes: ListItemShapes,
    highlighted: Boolean,
    needsService: (GestureAction) -> Boolean,
    onChosen: (GestureAction) -> SettingsTarget?,
) {
    val vm = LocalSettingsViewModel.current
    val host = LocalSettingsHost.current
    val setting = Prefs.gesture(gesture)
    val stored = rememberStored(setting)
    // L18: a gesture that follows another shows (and is marked in the picker as) what that one does, until chosen.
    val followed = gesture.follows?.let { it.read(rememberStored(Prefs.gesture(it))) }
    val action = gesture.read(stored, followed)
    val apps = rememberGestureApps()
    var picking by remember { mutableStateOf(false) }
    SegmentedListItem(
        onClick = { picking = true },
        shapes = shapes,
        enabled = stored != null,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + id),
        supportingContent = {
            Column {
                Text(gestureActionLabel(action, apps.named), color = MaterialTheme.colorScheme.primary)
                if (needsService(action)) Text(stringResource(R.string.settings_gesture_needs_service))
            }
        },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
        colors = rowColors(highlighted),
    ) { Text(stringResource(title)) }
    if (picking) {
        GestureActionDialog(
            title = stringResource(title),
            current = action,
            apps = apps,
            needsService = needsService,
            onDismiss = { picking = false },
            onChoose = { chosen ->
                picking = false
                vm.set(setting, GestureAction.encode(chosen))
                onChosen(chosen)?.let(host.open)
            },
        )
    }
}

/** The apps the picker offers ([pickable]: the drawer's, hidden ones left out) and names ([named]: every app). */
private class GestureApps(val pickable: List<AppEntry>, val named: List<AppEntry>)

@Composable
private fun rememberGestureApps(): GestureApps {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val catalog by graph.catalog.state.collectAsStateWithLifecycle()
    val hidden = rememberStored(Prefs.HiddenApps).orEmpty()
    val labels = rememberStored(Prefs.AppLabels).orEmpty()
    return remember(catalog, hidden, labels) {
        val drawer = drawerModel(
            apps = drawerApps(catalog.apps, hidden, labels),
            hasWorkProfile = catalog.work != null,
            workPaused = catalog.work?.paused ?: false,
            labelOrder = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY },
        )
        GestureApps(drawer.all + drawer.work.orEmpty(), drawerApps(catalog.apps, emptySet(), labels))
    }
}

/** Where the picker is: the actions, the apps (for an app, or for one of its shortcuts), or one app's shortcuts. */
private sealed interface PickerPage {
    data object Actions : PickerPage

    data class Apps(val forShortcut: Boolean) : PickerPage

    data class Shortcuts(val app: AppEntry) : PickerPage
}

/**
 * Chooses a gesture's action, [current] marked: the launcher's own actions (Nothing first), an app from the drawer's
 * list, or a shortcut of one. [onChoose] gets the choice; [onDismiss] closes it unchanged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GestureActionDialog(
    title: String,
    current: GestureAction,
    apps: GestureApps,
    needsService: (GestureAction) -> Boolean,
    onDismiss: () -> Unit,
    onChoose: (GestureAction) -> Unit,
) {
    var page by remember { mutableStateOf<PickerPage>(PickerPage.Actions) }
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            Column(Modifier.padding(top = 16.dp, bottom = 8.dp)) {
                when (val shown = page) {
                    PickerPage.Actions -> {
                        Text(
                            title,
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        )
                        PickerList(Modifier.weight(1f, fill = false)) {
                            actionItems(current, apps.named, needsService, onChoose) { page = PickerPage.Apps(it) }
                        }
                    }
                    is PickerPage.Apps -> {
                        PickerHeader(stringResource(R.string.gesture_pick_app)) { page = PickerPage.Actions }
                        PickerList(Modifier.weight(1f, fill = false)) {
                            if (apps.pickable.isEmpty()) item(key = "empty") { PickerNote(stringResource(R.string.gesture_action_no_apps)) }
                            items(apps.pickable, key = { it.key.flatten() }) { app ->
                                PickerRow(
                                    app.label,
                                    leading = { AppIcon(app.key, greyed = false, Modifier.size(32.dp), work = app.profile == ProfileKind.WORK) },
                                ) {
                                    if (shown.forShortcut) page = PickerPage.Shortcuts(app) else onChoose(GestureAction.OpenApp(app.key))
                                }
                            }
                        }
                    }
                    is PickerPage.Shortcuts -> {
                        PickerHeader(stringResource(R.string.gesture_pick_shortcut)) { page = PickerPage.Apps(forShortcut = true) }
                        ShortcutList(shown.app, Modifier.weight(1f, fill = false), onChoose)
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End).padding(end = 16.dp)) {
                    Text(stringResource(R.string.settings_cancel))
                }
            }
        }
    }
}

/**
 * The first page: what the gesture opens now when it is an app or a shortcut, Nothing, the ways to an app or a shortcut
 * ([toApps], with whether it is for a shortcut), then the launcher's own actions, one marked as [current].
 */
private fun LazyListScope.actionItems(
    current: GestureAction,
    named: List<AppEntry>,
    needsService: (GestureAction) -> Boolean,
    onChoose: (GestureAction) -> Unit,
    toApps: (forShortcut: Boolean) -> Unit,
) {
    if (current is GestureAction.OpenApp || current is GestureAction.OpenShortcut) {
        item(key = "current") { ChoiceItem(current, named, selected = true, needsService = false) { onChoose(current) } }
    }
    item(key = "none") { ChoiceItem(GestureAction.None, named, current == GestureAction.None, needsService = false) { onChoose(GestureAction.None) } }
    item(key = "app") { PickerRow(stringResource(R.string.gesture_action_open_app), trailingArrow = true) { toApps(false) } }
    item(key = "shortcut") { PickerRow(stringResource(R.string.gesture_action_open_shortcut), trailingArrow = true) { toApps(true) } }
    item(key = "divider") { HorizontalDivider(Modifier.padding(vertical = 4.dp)) }
    items(GestureAction.builtIn.drop(1), key = { GestureAction.encode(it) }) { action ->
        ChoiceItem(action, named, current == action, needsService(action)) { onChoose(action) }
    }
}

/** One action as a radio choice, saying when it needs the accessibility service ([needsService]). */
@Composable
private fun ChoiceItem(action: GestureAction, named: List<AppEntry>, selected: Boolean, needsService: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(gestureActionLabel(action, named), style = MaterialTheme.typography.bodyLarge)
            if (needsService) {
                Text(
                    stringResource(R.string.settings_gesture_needs_service),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** [app]'s shortcuts, read off the main thread; a note when it has none. */
@Composable
private fun ShortcutList(app: AppEntry, modifier: Modifier, onChoose: (GestureAction) -> Unit) {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val shortcuts by produceState<List<AppShortcut>?>(null, app.key) {
        value = withContext(Dispatchers.IO) { graph.shortcuts.forApp(app.key) }
    }
    PickerList(modifier) {
        val list = shortcuts
        if (list != null && list.isEmpty()) item(key = "empty") { PickerNote(stringResource(R.string.gesture_action_no_shortcuts, app.label)) }
        items(list.orEmpty(), key = { it.id }) { shortcut ->
            PickerRow(
                shortcut.label,
                enabled = shortcut.enabled,
                leading = {
                    val bitmap = rememberShortcutIcon(shortcut.info, shortcut.userSerial)
                    if (bitmap != null) Image(bitmap, contentDescription = null, modifier = Modifier.size(32.dp))
                },
            ) { onChoose(GestureAction.OpenShortcut(shortcut.packageName, shortcut.id, shortcut.userSerial, shortcut.label)) }
        }
    }
}

@Composable
private fun PickerList(modifier: Modifier, content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.fillMaxWidth().testTag(GESTURE_PICKER_TAG), content = content)
}

/** A sub-page's title, with a way back to the page before. */
@Composable
private fun PickerHeader(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.gesture_pick_back))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row that leads on (an app, a shortcut, the way to them), with [leading] when given. */
@Composable
private fun PickerRow(
    label: String,
    enabled: Boolean = true,
    trailingArrow: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        leading?.invoke()
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingArrow) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
private fun PickerNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
    )
}
