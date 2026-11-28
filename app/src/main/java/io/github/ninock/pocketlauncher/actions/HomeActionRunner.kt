package io.github.ninock.pocketlauncher.actions

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.compose.ui.unit.IntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.settings.SettingsActivity

/**
 * The [ActionRunner] of the home window. [view] is the root Compose view, so bounds from `boundsInRoot` are relative
 * to it, which is what the scale-up animation expects; adding its screen position gives the launch source bounds.
 */
class HomeActionRunner(
    private val context: Context,
    private val view: View,
    private val state: HomeState,
    private val vm: HomeViewModel,
) : ActionRunner {
    override fun run(action: Action): Boolean = when (action) {
        Action.OpenDrawer -> {
            state.openDrawer()
            true
        }
        is Action.OpenSearch -> {
            // Milestone E: open PocketSearch's overlay, or the built-in search layer, prefilled with the text.
            state.openDrawer()
            true
        }
        Action.OpenPanel -> false // Milestone F
        Action.OpenNotifications -> false // Milestone E
        Action.LockScreen -> false // Milestone E
        is Action.LaunchApp -> {
            val (sourceBounds, options) = launchAnimation(action.bounds)
            vm.launch(action.key, sourceBounds, options)
        }
        is Action.LaunchShortcut -> {
            val (sourceBounds, options) = launchAnimation(action.bounds)
            vm.launchShortcut(action.packageName, action.shortcutId, action.userSerial, sourceBounds, options)
        }
        is Action.OpenSettings -> openSettings(action.section)
        Action.OpenWallpaperPicker -> openWallpaperPicker()
        is Action.GoToPage -> {
            state.goToPage(action.index, animate = true)
            true
        }
        is Action.OpenAppInfo -> {
            val (sourceBounds, options) = launchAnimation(action.bounds)
            vm.openAppInfo(action.key, sourceBounds, options)
        }
        is Action.Uninstall -> uninstall(action)
        Action.OpenWidgetPicker -> {
            state.openWidgetPicker()
            true
        }
    }

    override fun supports(action: Action): Boolean = when (action) {
        Action.OpenPanel, Action.OpenNotifications, Action.LockScreen -> false
        else -> true
    }

    /** The system's uninstall confirmation (needs REQUEST_DELETE_PACKAGES); the item goes once it is confirmed gone. */
    private fun uninstall(action: Action.Uninstall): Boolean {
        val intent = vm.uninstallIntent(action.key) ?: return false
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun launchAnimation(bounds: IntRect?): Pair<Rect?, Bundle?> {
        bounds ?: return null to null
        val origin = IntArray(2).also { view.getLocationOnScreen(it) }
        val screen = Rect(origin[0] + bounds.left, origin[1] + bounds.top, origin[0] + bounds.right, origin[1] + bounds.bottom)
        val options = ActivityOptions.makeScaleUpAnimation(view, bounds.left, bounds.top, bounds.width, bounds.height).toBundle()
        return screen to options
    }

    /** Settings is its own activity in its own task (spec §5.7), started fresh at [section]. */
    private fun openSettings(section: SettingsSection?): Boolean = try {
        context.startActivity(SettingsActivity.intent(context, section))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private fun openWallpaperPicker(): Boolean = try {
        val chooser = Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), context.getString(R.string.wallpaper_chooser_title))
        context.startActivity(chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
