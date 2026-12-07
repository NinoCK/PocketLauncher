package io.github.ninock.pocketlauncher.actions

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.gestures.GestureAction

/**
 * What [action] is called where a gesture's action is chosen or shown (L6): the launcher's own actions by name, an app
 * by its label in [apps] (the drawer's, overrides included; its package when it isn't there), and a shortcut by its
 * label, with its app's when that is known.
 */
@Composable
fun gestureActionLabel(action: GestureAction, apps: List<AppEntry>): String = when (action) {
    GestureAction.None -> stringResource(R.string.gesture_action_none)
    GestureAction.LockScreen -> stringResource(R.string.gesture_action_lock)
    GestureAction.Notifications -> stringResource(R.string.gesture_action_notifications)
    GestureAction.QuickSettings -> stringResource(R.string.gesture_action_quick_settings)
    GestureAction.Search -> stringResource(R.string.gesture_action_search)
    GestureAction.AppDrawer -> stringResource(R.string.gesture_action_drawer)
    GestureAction.Panel -> stringResource(R.string.gesture_action_panel)
    GestureAction.RecentApps -> stringResource(R.string.gesture_action_recents)
    GestureAction.Flashlight -> stringResource(R.string.gesture_action_flashlight)
    GestureAction.EditHome -> stringResource(R.string.gesture_action_edit_home)
    GestureAction.LauncherSettings -> stringResource(R.string.gesture_action_settings)
    is GestureAction.OpenApp -> apps.firstOrNull { it.key == action.app }?.label ?: action.app.packageName
    is GestureAction.OpenShortcut -> {
        val owner = apps.firstOrNull { it.key.packageName == action.packageName && it.key.userSerial == action.userSerial }?.label
        if (owner == null) action.label else stringResource(R.string.gesture_action_shortcut, action.label, owner)
    }
}
