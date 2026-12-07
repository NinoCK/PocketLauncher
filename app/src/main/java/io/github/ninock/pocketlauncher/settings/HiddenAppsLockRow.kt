package io.github.ninock.pocketlauncher.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.LockAction
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.system.guard
import io.github.ninock.pocketlauncher.system.rememberDeviceAuth

/** Test tag of the Unlock button that stands in for the hidden apps in Settings › Hidden apps while they're locked. */
const val HIDDEN_APPS_UNLOCK_TAG = "hidden_apps_unlock"

/** Settings › Hidden apps: why the lock can't be used yet, and the way to the system's screen lock settings. */
private val setScreenLock = SettingsTarget.Explain(
    Confirmation(R.string.hidden_apps_no_screen_lock_title, R.string.hidden_apps_no_screen_lock_text, R.string.hidden_apps_no_screen_lock_open),
    SettingsTarget.External { _, _ -> Intent(Settings.ACTION_SECURITY_SETTINGS) },
)

/**
 * Settings › Hidden apps › "Require fingerprint or screen lock" (L15), a switch. Turning it on or off asks for the
 * person's fingerprint, face or screen lock first, so nobody else can switch it off to see what is hidden; without a
 * screen lock it explains that one is needed (and can still be turned off, the way out once the screen lock is gone).
 * Turned on, hidden apps are open for the rest of this visit: the person has just proved it's them.
 */
@Composable
internal fun hiddenAppsLockCells(): List<CustomCell> = listOf(CustomCell("switch") { shapes, highlighted -> LockSwitch(shapes, highlighted) })

@Composable
private fun LockSwitch(shapes: ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    val host = LocalSettingsHost.current
    val session = (LocalContext.current.applicationContext as PocketLauncherApp).graph.hiddenAppsSession
    val stored = rememberStored(Prefs.HiddenAppsLocked)
    val checked = stored ?: Prefs.HiddenAppsLocked.default
    val auth = rememberDeviceAuth()
    val promptOn = stringResource(R.string.hidden_apps_prompt_on)
    val promptOff = stringResource(R.string.hidden_apps_prompt_off)
    SegmentedListItem(
        checked = checked,
        onCheckedChange = { on ->
            auth.guard(
                if (on) LockAction.TURN_ON else LockAction.TURN_OFF,
                if (on) promptOn else promptOff,
                onNoScreenLock = { host.open(setScreenLock) },
                onFailed = { vm.say(R.string.hidden_apps_auth_failed) },
            ) {
                vm.set(Prefs.HiddenAppsLocked, on)
                if (on) session.unlock() else session.lock()
            }
        },
        shapes = shapes,
        enabled = stored != null,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + "hidden_apps_lock"),
        supportingContent = { Text(stringResource(R.string.settings_hidden_apps_lock_summary)) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = stored != null) },
        colors = rowColors(highlighted),
    ) { Text(stringResource(R.string.settings_hidden_apps_lock)) }
}

/**
 * What Settings › Hidden apps shows in place of its list while the lock is on and hidden apps are locked: one item with
 * an Unlock button; nothing until the setting has been read, so the list never shows before the lock is known. Null
 * when the list may show: the lock is off, or hidden apps are unlocked; then, with the lock on, the screen is also kept
 * out of the recent-apps screen's snapshot, so the list isn't seen there either.
 */
@Composable
internal fun hiddenAppsGate(): List<CustomCell>? {
    val session = (LocalContext.current.applicationContext as PocketLauncherApp).graph.hiddenAppsSession
    val open by session.open.collectAsStateWithLifecycle()
    val lockOn = rememberStored(Prefs.HiddenAppsLocked) ?: return emptyList()
    if (!lockOn) return null
    if (open) {
        KeepOutOfRecents()
        return null
    }
    return listOf(CustomCell("locked") { shapes, highlighted -> LockedCell(shapes, highlighted) { session.unlock() } })
}

@Composable
private fun LockedCell(shapes: ListItemShapes, highlighted: Boolean, onUnlocked: () -> Unit) {
    val vm = LocalSettingsViewModel.current
    val host = LocalSettingsHost.current
    val auth = rememberDeviceAuth()
    val prompt = stringResource(R.string.hidden_apps_prompt_unlock)
    SegmentedListItem(
        shapes = shapes,
        colors = rowColors(highlighted),
        leadingContent = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(24.dp)) },
        supportingContent = { Text(stringResource(R.string.hidden_apps_locked_hint)) },
        trailingContent = {
            FilledTonalButton(
                onClick = {
                    auth.guard(
                        LockAction.UNLOCK,
                        prompt,
                        onNoScreenLock = { host.open(setScreenLock) },
                        onFailed = { vm.say(R.string.hidden_apps_auth_failed) },
                        onPassed = onUnlocked,
                    )
                },
                modifier = Modifier.testTag(HIDDEN_APPS_UNLOCK_TAG),
            ) { Text(stringResource(R.string.locked_place_unlock)) }
        },
    ) { Text(stringResource(R.string.hidden_apps_locked)) }
}

/** While shown, the window isn't captured for the recent-apps screen (Android 13 on), or not at all before. */
@Composable
private fun KeepOutOfRecents() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(false)
        } else {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setRecentsScreenshotEnabled(true)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}
