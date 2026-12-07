package io.github.ninock.pocketlauncher.actions

import androidx.compose.ui.unit.IntRect
import io.github.ninock.pocketlauncher.core.gestures.GestureAction

/**
 * The [Action] that carries out this gesture action (L6), an app or shortcut scaling up from [bounds] when given; null
 * for Nothing.
 */
fun GestureAction.toAction(bounds: IntRect? = null): Action? = when (this) {
    GestureAction.None -> null
    GestureAction.LockScreen -> Action.LockScreen
    GestureAction.Notifications -> Action.OpenNotifications
    GestureAction.QuickSettings -> Action.OpenQuickSettings
    GestureAction.Search -> Action.OpenSearch()
    GestureAction.AppDrawer -> Action.OpenDrawer
    GestureAction.Panel -> Action.OpenPanel
    GestureAction.RecentApps -> Action.OpenRecents
    GestureAction.Flashlight -> Action.ToggleFlashlight
    GestureAction.EditHome -> Action.EditHome
    GestureAction.LauncherSettings -> Action.OpenSettings()
    is GestureAction.OpenApp -> Action.LaunchApp(app, bounds)
    is GestureAction.OpenShortcut -> Action.LaunchShortcut(packageName, shortcutId, userSerial, bounds)
}
