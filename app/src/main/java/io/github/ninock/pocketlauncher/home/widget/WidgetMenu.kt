package io.github.ninock.pocketlauncher.home.widget

import android.appwidget.AppWidgetProviderInfo
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A placed widget's long-press menu (spec §5.1), in the same in-tree menu as an app's. After a long press the resize
 * handles already show with it (when the widget can be resized):
 * - Remove (Undo brings the very widget back; its id is freed once the offer lapses);
 * - Resize, when the provider lets it be resized: the menu gives way and leaves the handles (it shows them when they
 *   aren't up yet, as from the accessibility action);
 * - Reconfigure, when the provider supports it (`WIDGET_FEATURE_RECONFIGURABLE` with a configure activity);
 * - Bring to front and Send to back, only while it overlaps another item.
 */
@Composable
fun MenuScope.WidgetMenu(controller: HomeController, tile: HomeTile) {
    val host = controller.widgets.host
    val widgetId = tile.widget?.widgetId
    val info by produceState(widgetId?.let { host.cachedInfo(it) }, widgetId) {
        if (widgetId != null) value = withContext(Dispatchers.IO) { host.info(widgetId) }
    }
    val overlapping = remember(tile.id) { controller.overlaps(tile.id) }
    MenuGroup {
        MenuItem(
            stringResource(R.string.menu_remove),
            rememberVectorPainter(Icons.Rounded.Close),
            onClick = {
                dismiss()
                controller.state.stopResize()
                controller.remove(tile.id)
            },
            modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "remove"),
        )
        val provider = info
        if (provider != null && provider.resizeMode != AppWidgetProviderInfo.RESIZE_NONE) {
            MenuItem(
                stringResource(R.string.menu_widget_resize),
                painterResource(R.drawable.ic_resize),
                onClick = {
                    dismiss()
                    controller.startResize(tile)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "resize"),
            )
        }
        if (provider != null && widgetId != null && host.canReconfigure(provider)) {
            MenuItem(
                stringResource(R.string.menu_widget_reconfigure),
                rememberVectorPainter(Icons.Rounded.Settings),
                onClick = {
                    dismiss()
                    controller.state.stopResize()
                    controller.widgets.reconfigure(widgetId)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "reconfigure"),
            )
        }
        if (overlapping) {
            MenuItem(
                stringResource(R.string.menu_widget_to_front),
                painterResource(R.drawable.ic_flip_to_front),
                onClick = {
                    dismiss()
                    controller.bringToFront(tile.id)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "front"),
            )
            MenuItem(
                stringResource(R.string.menu_widget_to_back),
                painterResource(R.drawable.ic_flip_to_back),
                onClick = {
                    dismiss()
                    controller.sendToBack(tile.id)
                },
                modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "back"),
            )
        }
    }
}
