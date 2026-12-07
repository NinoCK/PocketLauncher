package io.github.ninock.pocketlauncher.home.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.home.HOME_TILE_TAG_PREFIX
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.HomeTile
import io.github.ninock.pocketlauncher.home.PendingWidgetRef
import io.github.ninock.pocketlauncher.home.drag.dragIcon
import io.github.ninock.pocketlauncher.home.drag.itemGestures
import io.github.ninock.pocketlauncher.widgets.WidgetHost
import io.github.ninock.pocketlauncher.widgets.WidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A restored widget's placeholder on home (L2), at the widget's spot and span: "Tap to add <name>". A tap runs the add
 * flow (bind, configure) for its provider, and the widget it binds takes the placeholder's place; in edit mode a tap
 * leaves edit mode instead. A long press opens the widget's menu (Remove) and arms a drag, as for any widget.
 */
@Composable
internal fun PendingWidgetTile(controller: HomeController, tile: HomeTile, pending: PendingWidgetRef, modifier: Modifier) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val latest by rememberUpdatedState(tile)
    val name = pendingWidgetName(controller.widgets.host, pending, tile.label)
    val optionsLabel = stringResource(R.string.a11y_widget_options, tile.label)
    val tap = {
        if (controller.state.editMode) {
            controller.state.exitEditMode()
        } else {
            controller.widgets.addToPlaceholder(latest.id, pending.provider, pending.userSerial, latest.span)
        }
    }
    PendingWidgetPlate(
        name,
        modifier
            .fillMaxSize()
            .testTag(HOME_TILE_TAG_PREFIX + tile.id)
            .onPlaced { coordinates[0] = it }
            .dragIcon(controller.drag, tile.id)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick {
                    tap()
                    true
                }
                onLongClick(label = optionsLabel) {
                    coordinates[0]?.takeIf { it.isAttached }?.let { controller.showWidgetMenu(latest, it) }
                    true
                }
                customActions = controller.tileActions(latest) { coordinates[0] }
            }
            .itemGestures(
                interactionSource = null,
                onTap = tap,
                onLongPress = { at ->
                    coordinates[0]?.takeIf { it.isAttached }?.let { view ->
                        controller.onWidgetLongPress(latest, view, at) { PendingWidgetPlate(name, Modifier.fillMaxSize()) }
                    }
                },
            ),
    )
}

/**
 * The name a restored widget's placeholder shows: its provider's own label (a widget's, such as "Digital clock") once
 * the installed widgets are listed, else [fallback] (its app's).
 */
@Composable
internal fun pendingWidgetName(host: WidgetHost, pending: PendingWidgetRef, fallback: String): String {
    val label by produceState(host.cachedProviders()?.labelOf(pending), host, pending) {
        value = try {
            withContext(Dispatchers.IO) { host.providers() }.labelOf(pending)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    return label ?: fallback
}

private fun List<WidgetProvider>.labelOf(pending: PendingWidgetRef): String? =
    firstOrNull { it.choice.provider == pending.provider && it.choice.userSerial == pending.userSerial }?.choice?.label

/** The plate of a restored widget's placeholder (L2): an add icon over "Tap to add [name]", where the widget will be. */
@Composable
internal fun PendingWidgetPlate(name: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.padding(4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.9f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            Modifier.fillMaxSize().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(
                stringResource(R.string.backup_widget_tap_to_add, name),
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
