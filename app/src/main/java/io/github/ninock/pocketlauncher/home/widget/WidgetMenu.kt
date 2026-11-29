package io.github.ninock.pocketlauncher.home.widget

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuEntry
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuFacts
import io.github.ninock.pocketlauncher.core.widgets.WidgetMenuRow
import io.github.ninock.pocketlauncher.core.widgets.widgetMenuRows
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.menu.MENU_ITEM_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.menu.MenuGroup
import io.github.ninock.pocketlauncher.home.menu.MenuItem
import io.github.ninock.pocketlauncher.home.menu.MenuScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A placed widget's long-press menu (spec §5.1), in the same in-tree menu as an app's. Its rows are `:core`'s
 * [widgetMenuRows] (I4), the same for a panel widget card:
 * - Resize, always shown for a bound widget so it can be found (greyed when its provider allows no other size): the
 *   menu gives way to the resize frame, whose handles push neighbours aside;
 * - Padding, a switch: inset in its cells (on) or edge to edge (off); the menu stays so the change can be seen;
 * - Reconfigure, when the provider has a configure screen it can show again;
 * - Bring to front and Send to back, only while it overlaps another item;
 * - Remove (Undo brings the very widget back; its id is freed once the offer lapses).
 * While home is locked only Reconfigure is left.
 */
@Composable
fun MenuScope.WidgetMenu(controller: HomeController, tile: HomeTile) {
    val host = controller.widgets.host
    val widgetId = tile.widget?.widgetId
    val info by produceState(widgetId?.let { host.cachedInfo(it) }, widgetId) {
        if (widgetId != null) value = withContext(Dispatchers.IO) { host.info(widgetId) }
    }
    val overlapping = remember(tile.id) { controller.overlaps(tile.id) }
    val provider = info
    val rows = widgetMenuRows(
        WidgetMenuFacts(
            bound = provider != null,
            resizable = provider != null && controller.canResize(tile, provider),
            reconfigurable = provider != null && host.canReconfigure(provider),
            overlapping = overlapping,
            locked = controller.state.locked,
        ),
    )
    // The widget's Padding as stored now, so the switch shows what was saved (I fix wave), not what was tapped.
    val model by controller.model.collectAsState()
    WidgetMenuRows(
        rows,
        padding = model?.layout?.item(tile.id)?.widgetPadding ?: tile.widget?.padding ?: true,
        onResize = {
            dismiss()
            controller.startResize(tile)
        },
        onPadding = { on -> controller.setWidgetPadding(tile.id, on) },
        onReconfigure = {
            dismiss()
            controller.state.stopResize()
            widgetId?.let(controller.widgets::reconfigure)
        },
        onToFront = {
            dismiss()
            controller.bringToFront(tile.id)
        },
        onToBack = {
            dismiss()
            controller.sendToBack(tile.id)
        },
        onRemove = {
            dismiss()
            controller.state.stopResize()
            controller.remove(tile.id)
        },
    )
}

/**
 * [rows] as one menu group, the same on home and on the panel's widget cards. Padding is a switch that keeps the menu
 * open (so the widget can be seen changing under it). It shows [padding], the widget's Padding as stored now, and a tap
 * asks [onPadding] for the other one: the switch moves once that is saved, and a change that is refused (it couldn't
 * be saved, or home was locked meanwhile) never shows as made (I fix wave).
 */
@Composable
fun WidgetMenuRows(
    rows: List<WidgetMenuRow>,
    padding: Boolean,
    onResize: () -> Unit,
    onPadding: (Boolean) -> Unit,
    onReconfigure: () -> Unit,
    onRemove: () -> Unit,
    onToFront: () -> Unit = {},
    onToBack: () -> Unit = {},
) {
    if (rows.isEmpty()) return
    val onLabel = stringResource(R.string.settings_state_on)
    val offLabel = stringResource(R.string.settings_state_off)
    MenuGroup {
        for (row in rows) {
            when (row.entry) {
                WidgetMenuEntry.RESIZE -> WidgetRow(
                    R.string.menu_widget_resize,
                    painterResource(R.drawable.ic_resize),
                    "resize",
                    enabled = row.enabled,
                    onClick = onResize,
                )
                WidgetMenuEntry.PADDING -> MenuItem(
                    stringResource(R.string.menu_widget_padding),
                    painterResource(R.drawable.ic_padding),
                    onClick = { onPadding(!padding) },
                    modifier = Modifier
                        .testTag(MENU_ITEM_TAG_PREFIX + "padding")
                        // Read as a switch: its state, on or off.
                        .semantics {
                            toggleableState = ToggleableState(padding)
                            stateDescription = if (padding) onLabel else offLabel
                        },
                    trailing = { Switch(checked = padding, onCheckedChange = null, modifier = Modifier.testTag(PADDING_SWITCH_TAG)) },
                )
                WidgetMenuEntry.RECONFIGURE -> WidgetRow(R.string.menu_widget_reconfigure, rememberVectorPainter(Icons.Rounded.Settings), "reconfigure", onClick = onReconfigure)
                WidgetMenuEntry.TO_FRONT -> WidgetRow(R.string.menu_widget_to_front, painterResource(R.drawable.ic_flip_to_front), "front", onClick = onToFront)
                WidgetMenuEntry.TO_BACK -> WidgetRow(R.string.menu_widget_to_back, painterResource(R.drawable.ic_flip_to_back), "back", onClick = onToBack)
                WidgetMenuEntry.REMOVE -> WidgetRow(R.string.menu_remove, rememberVectorPainter(Icons.Rounded.Close), "remove", onClick = onRemove)
            }
        }
    }
}

@Composable
private fun WidgetRow(label: Int, icon: Painter, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    MenuItem(
        stringResource(label),
        icon,
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + tag),
    )
}

/** Test tag of the Padding row's switch. */
const val PADDING_SWITCH_TAG = "widget_padding_switch"
