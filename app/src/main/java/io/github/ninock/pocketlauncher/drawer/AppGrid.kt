package io.github.ninock.pocketlauncher.drawer

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.graphics.Rect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.drawer.Section
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.icons.rememberAppIcon

const val DRAWER_GRID_TAG = "drawer_grid"
const val APP_TILE_TAG_PREFIX = "app:"
internal const val RECENT_TILE_TAG_PREFIX = "recent:"

private val IconSize = 56.dp

/** Optional rows above the A-Z tiles. The scroller needs [count] to offset section indexes. */
class GridHeaders(
    val recents: List<AppEntry> = emptyList(),
    val showUsageHint: Boolean = false,
    val card: (@Composable () -> Unit)? = null,
) {
    val count: Int = (if (recents.isNotEmpty()) 1 else 0) + (if (showUsageHint) 1 else 0) + (if (card != null) 1 else 0)
}

/**
 * The tile grid shared by the All and Work tabs: [headers], then [apps] keyed by app key, then an optional [footer].
 * [greyAll] draws every tile greyed (paused work profile).
 */
@Composable
fun AppGrid(
    apps: List<AppEntry>,
    columns: Int,
    sections: List<Section>,
    gridState: LazyGridState,
    vm: HomeViewModel,
    onLaunchFailed: () -> Unit,
    nestedScroll: NestedScrollConnection,
    modifier: Modifier = Modifier,
    headers: GridHeaders = GridHeaders(),
    greyAll: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
) {
    val launch = rememberTileLauncher(vm, onLaunchFailed)
    val context = LocalContext.current
    Box(modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier.fillMaxSize().nestedScroll(nestedScroll).testTag(DRAWER_GRID_TAG),
        contentPadding = PaddingValues(start = 8.dp, end = 32.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (headers.recents.isNotEmpty()) {
            item(key = "recents", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth()) {
                    headers.recents.take(columns).forEach { entry ->
                        AppTile(
                            entry = entry,
                            greyed = greyAll,
                            tagPrefix = RECENT_TILE_TAG_PREFIX,
                            onLaunch = launch,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // Keep tiles the same width as the grid's when fewer than `columns` recents exist.
                    repeat((columns - headers.recents.size).coerceAtLeast(0)) { Box(Modifier.weight(1f)) }
                }
            }
        }
        if (headers.showUsageHint) {
            item(key = "usage_hint", span = { GridItemSpan(maxLineSpan) }) {
                UsageHint(
                    onOpen = {
                        vm.dismissUsageHint()
                        try {
                            context.startActivity(vm.usageAccessIntent())
                        } catch (_: ActivityNotFoundException) {
                            // No usage-access screen on this device; the hint is dismissed either way.
                        }
                    },
                    onDismiss = vm::dismissUsageHint,
                )
            }
        }
        headers.card?.let { card ->
            item(key = "card", span = { GridItemSpan(maxLineSpan) }) { card() }
        }
        items(apps, key = { it.key.flatten() }) { entry ->
            AppTile(entry = entry, greyed = greyAll, tagPrefix = APP_TILE_TAG_PREFIX, onLaunch = launch)
        }
        footer?.let { f ->
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { f() }
        }
    }
    FastScroller(sections, gridState, headers.count, Modifier.fillMaxSize())
    }
}

@Composable
private fun UsageHint(onOpen: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(Modifier.clickable(onClick = onOpen).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.usage_hint),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.usage_hint_hide)) }
        }
    }
}

/** Returns a click handler that launches with a scale-up from the tile and reports a refusal. */
@Composable
private fun rememberTileLauncher(vm: HomeViewModel, onLaunchFailed: () -> Unit): (AppKey, LayoutCoordinates) -> Unit {
    val view = LocalView.current
    return { key, coordinates ->
        val inWindow = coordinates.boundsInWindow()
        val origin = IntArray(2).also { view.getLocationOnScreen(it) }
        val left = inWindow.left.toInt()
        val top = inWindow.top.toInt()
        val width = inWindow.width.toInt()
        val height = inWindow.height.toInt()
        val screenBounds = Rect(origin[0] + left, origin[1] + top, origin[0] + left + width, origin[1] + top + height)
        val options = ActivityOptions.makeScaleUpAnimation(view, left, top, width, height).toBundle()
        if (!vm.launch(key, screenBounds, options)) onLaunchFailed()
    }
}

@Composable
private fun AppTile(
    entry: AppEntry,
    greyed: Boolean,
    tagPrefix: String,
    onLaunch: (AppKey, LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon = rememberAppIcon(entry.key)
    val grey = greyed || entry.suspended
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Column(
        modifier
            .testTag(tagPrefix + entry.key.flatten())
            .clip(MaterialTheme.shapes.large)
            .onGloballyPositioned { coordinates[0] = it }
            .clickable { coordinates[0]?.let { onLaunch(entry.key, it) } }
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val iconModifier = Modifier.size(IconSize).alpha(if (grey) 0.5f else 1f)
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                modifier = iconModifier,
                colorFilter = if (grey) GreyFilter else null,
            )
        } else {
            Box(iconModifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
        }
        Text(
            entry.label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.let { if (grey) it.copy(alpha = 0.6f) else it },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private val GreyFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
