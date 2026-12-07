package io.github.ninock.pocketlauncher.drawer

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.os.Bundle
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.HiddenPlace
import io.github.ninock.pocketlauncher.core.apps.LockAction
import io.github.ninock.pocketlauncher.core.apps.PrivatePlace
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.home.FadingLabel
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.LabelGap
import io.github.ninock.pocketlauncher.home.LocalHomeController
import io.github.ninock.pocketlauncher.home.appLabelStyle
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MENU_SHORTCUTS_TAG
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import io.github.ninock.pocketlauncher.home.menu.MenuScope
import io.github.ninock.pocketlauncher.home.menu.ShortcutRow
import io.github.ninock.pocketlauncher.home.workBadge
import io.github.ninock.pocketlauncher.icons.rememberAppIcon
import io.github.ninock.pocketlauncher.icons.rememberWorkBadge
import io.github.ninock.pocketlauncher.system.guard
import io.github.ninock.pocketlauncher.system.rememberDeviceAuth
import io.github.ninock.pocketlauncher.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Test tag of the drawer's Hidden apps container (L15). */
const val HIDDEN_PLACE_TAG = "drawer_hidden_apps"

/** Test tag of the drawer's Private space container (L15). */
const val PRIVATE_PLACE_TAG = "drawer_private_space"

/** Test tag of a container's Unlock or Lock button: this prefix plus the container's own tag. */
const val PLACE_TOGGLE_TAG_PREFIX = "toggle:"

/** Test tag of an app in either container: this prefix plus the flattened app key. */
const val LOCKED_TILE_TAG_PREFIX = "locked:"

/**
 * L15: what ends the drawer's All tab, after its last app: the Hidden apps container while Settings › Hidden apps ›
 * "Require fingerprint or screen lock" is on, then the Private space container when there is a private space this
 * launcher may see (Android 15 on, as the default home app). Null when neither shows, so the tab ends as before.
 */
@Composable
internal fun lockedPlacesFooter(vm: HomeViewModel, columns: Int, onLaunchFailed: () -> Unit): (@Composable () -> Unit)? {
    val hidden by vm.lockedApps.hidden.collectAsState()
    val privateSpace by vm.lockedApps.privateSpace.collectAsState()
    if (hidden == HiddenPlace.Absent && privateSpace == PrivatePlace.Absent) return null
    return { LockedPlaces(hidden, privateSpace, columns, vm, onLaunchFailed) }
}

/**
 * The two containers, each closed with an Unlock button until opened. Hidden apps open after the system's prompt
 * (fingerprint, face or screen lock) and lock again by [io.github.ninock.pocketlauncher.apps.HiddenAppsSession]'s rule
 * or with Lock. The private space is locked and unlocked by the system itself, which asks for its own credential; its
 * gear opens the system's private space settings where the platform lets a launcher (Android 16 on).
 */
@Composable
private fun LockedPlaces(hidden: HiddenPlace, privateSpace: PrivatePlace, columns: Int, vm: HomeViewModel, onLaunchFailed: () -> Unit) {
    val locked = vm.lockedApps
    val auth = rememberDeviceAuth()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val unlockTitle = stringResource(R.string.hidden_apps_prompt_unlock)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (hidden != HiddenPlace.Absent) {
            val open = hidden as? HiddenPlace.Open
            LockedContainer(
                title = stringResource(R.string.settings_hidden_apps),
                open = open != null,
                onToggle = {
                    if (open != null) {
                        locked.lockHidden()
                    } else {
                        auth.guard(
                            LockAction.UNLOCK,
                            unlockTitle,
                            onNoScreenLock = { vm.say(R.string.hidden_apps_needs_screen_lock) },
                            onFailed = { vm.say(R.string.hidden_apps_auth_failed) },
                            onPassed = locked::unlockHidden,
                        )
                    }
                },
                tag = HIDDEN_PLACE_TAG,
            ) {
                if (open != null) {
                    if (open.apps.isEmpty()) {
                        Note(stringResource(R.string.settings_hidden_none_hint))
                    } else {
                        val workPaused = locked.workPaused
                        TileRows(open.apps.size, columns) { index, modifier ->
                            val entry = open.apps[index]
                            LockedTile(
                                entry = entry,
                                greyed = workPaused && entry.profile == ProfileKind.WORK,
                                onLaunchFailed = onLaunchFailed,
                                unhide = { locked.unhide(entry.key) },
                                modifier = modifier,
                            )
                        }
                    }
                }
            }
        }
        if (privateSpace != PrivatePlace.Absent) {
            val open = privateSpace as? PrivatePlace.Open
            LockedContainer(
                title = stringResource(R.string.private_space),
                open = open != null,
                onToggle = { locked.setPrivateLocked(open != null) },
                tag = PRIVATE_PLACE_TAG,
                settings = if (open != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    { scope.launch { if (!context.startSender(locked.privateSettings())) vm.say(R.string.settings_no_app) } }
                } else {
                    null
                },
            ) {
                if (open != null) {
                    val count = open.apps.size + if (open.canInstall) 1 else 0
                    if (count == 0) Note(stringResource(R.string.private_space_empty)) else TileRows(count, columns) { index, modifier ->
                        if (index < open.apps.size) {
                            LockedTile(open.apps[index], greyed = false, onLaunchFailed = onLaunchFailed, unhide = null, modifier = modifier)
                        } else {
                            InstallTile(
                                onClick = { scope.launch { if (!context.startSender(locked.privateInstall())) vm.say(R.string.settings_no_app) } },
                                modifier = modifier,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A container: its lock, [title], an optional [settings] gear and the Unlock or Lock button; [content] while [open]. */
@Composable
private fun LockedContainer(
    title: String,
    open: Boolean,
    onToggle: () -> Unit,
    tag: String,
    settings: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).testTag(tag),
    ) {
        Column(Modifier.animateContentSize(Motion.spatial())) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painterResource(if (open) R.drawable.ic_lock_open else R.drawable.ic_lock),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                settings?.let { onSettings ->
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.private_space_settings))
                    }
                }
                FilledTonalButton(onClick = onToggle, modifier = Modifier.testTag(PLACE_TOGGLE_TAG_PREFIX + tag)) {
                    Text(stringResource(if (open) R.string.locked_place_lock else R.string.locked_place_unlock))
                }
            }
            content()
        }
    }
}

/** [count] tiles in rows of [columns], each as wide as a drawer tile's column. */
@Composable
private fun TileRows(count: Int, columns: Int, tile: @Composable (index: Int, modifier: Modifier) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
        for (start in 0 until count step columns) {
            Row(Modifier.fillMaxWidth()) {
                for (index in start until start + columns) {
                    if (index < count) tile(index, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * An app in a container, drawn like a drawer tile. A tap opens it; a long press shows its menu: its shortcuts (to open
 * only: nothing from here is placed on home), App info, Unhide for a hidden app ([unhide]), Uninstall when it can be.
 * No drag to home, and no Hide, Edit or Add to home: a locked app stays where only the lock lets it be seen.
 */
@Composable
private fun LockedTile(entry: AppEntry, greyed: Boolean, onLaunchFailed: () -> Unit, unhide: (() -> Unit)?, modifier: Modifier) {
    val icon = rememberAppIcon(entry.key)
    val work = entry.profile == ProfileKind.WORK
    val workBadge = if (work) rememberWorkBadge(entry.key.userSerial) else null
    val grey = greyed || entry.suspended || entry.archived
    val runner = LocalActionRunner.current
    val controller = LocalHomeController.current
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val iconCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val description = if (grey) stringResource(R.string.a11y_unavailable, entry.label) else entry.label
    Column(
        modifier
            .testTag(LOCKED_TILE_TAG_PREFIX + entry.key.flatten())
            .clip(MaterialTheme.shapes.large)
            .onPlaced { coordinates[0] = it }
            .semantics(mergeDescendants = true) { contentDescription = description }
            .combinedClickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.a11y_open),
                onLongClickLabel = if (controller != null) stringResource(R.string.a11y_show_menu) else null,
                onLongClick = controller?.let { home -> { iconCoordinates[0]?.let { openLockedMenu(home, entry.key, it, unhide) } } },
                onClick = {
                    val bounds = coordinates[0]?.takeIf { it.isAttached }?.boundsInRoot()?.roundToIntRect()
                    if (!runner.run(Action.LaunchApp(entry.key, bounds))) onLaunchFailed()
                },
            )
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val iconModifier = Modifier.size(DrawerIconSize).onPlaced { iconCoordinates[0] = it }.alpha(if (grey) 0.5f else 1f)
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = if (workBadge != null) iconModifier.workBadge(workBadge, if (grey) GreyFilter else null) else iconModifier,
                colorFilter = if (grey) GreyFilter else null,
            )
        } else {
            Box(iconModifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
        }
        FadingLabel(
            text = entry.label,
            style = appLabelStyle().copy(color = MaterialTheme.colorScheme.onSurface),
            greyed = grey,
            modifier = Modifier.padding(top = LabelGap),
        )
    }
}

/** The private space's "Install apps": the system's app store, opened inside the private space. */
@Composable
private fun InstallTile(onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.large)
            .combinedClickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(DrawerIconSize).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        FadingLabel(
            text = stringResource(R.string.private_space_install),
            style = appLabelStyle().copy(color = MaterialTheme.colorScheme.onSurface),
            greyed = false,
            modifier = Modifier.padding(top = LabelGap),
        )
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
    )
}

/** Opens [key]'s menu over [icon], in home's own menu layer. */
private fun openLockedMenu(controller: HomeController, key: AppKey, icon: LayoutCoordinates, unhide: (() -> Unit)?) {
    if (!icon.isAttached) return
    val anchor = icon.findRootCoordinates().localBoundingBoxOf(icon, clipBounds = false)
    controller.state.openMenu(MenuRequest(anchor) { LockedAppMenu(controller, key, icon, unhide) })
}

@Composable
private fun MenuScope.LockedAppMenu(controller: HomeController, key: AppKey, icon: LayoutCoordinates?, unhide: (() -> Unit)?) {
    // Known shortcuts show on the first frame, as in every app's menu; they are still read again in the background.
    val shortcuts by produceState(controller.cachedShortcutsFor(key), key) { value = withContext(Dispatchers.IO) { controller.shortcutsFor(key) } }
    val canUninstall = remember(key) { controller.canUninstall(key) }
    shortcuts?.takeIf { it.isNotEmpty() }?.let { list ->
        MenuGroup(Modifier.testTag(MENU_SHORTCUTS_TAG)) {
            list.forEach { shortcut -> ShortcutRow(controller, shortcut, icon, pinnable = false, panelable = false) }
        }
    }
    MenuGroup {
        MenuItem(
            stringResource(R.string.menu_app_info),
            rememberVectorPainter(Icons.Rounded.Info),
            onClick = {
                dismiss()
                controller.openAppInfo(key, icon)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "info"),
        )
        unhide?.let { show ->
            MenuItem(
                stringResource(R.string.settings_hidden_unhide),
                painterResource(R.drawable.ic_visibility),
                onClick = {
                    dismiss()
                    show()
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "unhide"),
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

/**
 * Starts [sender], one the system made for this launcher to open a screen in another profile; false when there is none
 * or it can't be started. It may start that screen as this launcher would (the platform asks senders to say so from
 * Android 14).
 */
private fun Context.startSender(sender: IntentSender?): Boolean {
    if (sender == null) return false
    return try {
        startIntentSender(sender, null, Intent.FLAG_ACTIVITY_NEW_TASK, Intent.FLAG_ACTIVITY_NEW_TASK, 0, senderOptions())
        true
    } catch (_: IntentSender.SendIntentException) {
        false
    } catch (_: ActivityNotFoundException) {
        false
    }
}

private fun senderOptions(): Bundle? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
    } else {
        @Suppress("DEPRECATION")
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
    }
    return ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
}

private val GreyFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
