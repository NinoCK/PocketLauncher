package io.github.ninock.pocketlauncher.drawer

import android.content.ActivityNotFoundException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.ripple
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.drawer.DrawerItem
import io.github.ninock.pocketlauncher.core.drawer.Section
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.home.FadingLabel
import io.github.ninock.pocketlauncher.home.LabelGap
import io.github.ninock.pocketlauncher.home.appLabelStyle
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.LocalHomeController
import io.github.ninock.pocketlauncher.home.drag.itemGestures
import io.github.ninock.pocketlauncher.icons.rememberAppIcon
import io.github.ninock.pocketlauncher.icons.rememberWorkBadge
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.home.workBadge
import io.github.ninock.pocketlauncher.notifications.notificationDot
import io.github.ninock.pocketlauncher.notifications.rememberNotificationDot

const val DRAWER_GRID_TAG = "drawer_grid"
const val APP_TILE_TAG_PREFIX = "app:"
internal const val RECENT_TILE_TAG_PREFIX = "recent:"

/** The drawer's icon size; the full-screen folder's grid uses it too. */
internal val DrawerIconSize = 56.dp

/** Optional rows above the A-Z tiles. The scroller needs [count] to offset section indexes. */
class GridHeaders(
    val recents: List<AppEntry> = emptyList(),
    val showUsageHint: Boolean = false,
    val card: (@Composable () -> Unit)? = null,
) {
    val count: Int = (if (recents.isNotEmpty()) 1 else 0) + (if (showUsageHint) 1 else 0) + (if (card != null) 1 else 0)
}

/**
 * The tile grid shared by the All and Work tabs: [headers], then [items] (apps keyed by app key, and in All the drawer's
 * folders, L11), then an optional [footer]. [greyAll] draws every tile greyed (paused work profile), [greyWork] only the
 * work apps' (a custom tab, L11). With [letterBar] (Settings › Drawer, on by default) the
 * [FastScroller] runs down the right edge and the grid leaves room for it; without, there is no scroller at all and
 * the grid takes the whole width. [fromBottom] lines the grid up from its bottom instead, its first row lowest (the
 * drawer's results with its search field at the bottom), and scrolls up for more.
 */
@Composable
fun AppGrid(
    items: List<DrawerItem>,
    columns: Int,
    sections: List<Section>,
    gridState: LazyGridState,
    vm: HomeViewModel,
    onLaunchFailed: () -> Unit,
    nestedScroll: NestedScrollConnection,
    modifier: Modifier = Modifier,
    headers: GridHeaders = GridHeaders(),
    greyAll: Boolean = false,
    greyWork: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
    workBadges: Boolean = true,
    letterBar: Boolean = true,
    fromBottom: Boolean = false,
) {
    val launch = rememberTileLauncher(onLaunchFailed)
    val context = LocalContext.current
    val newApps by vm.newApps.collectAsState()
    Box(modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier.fillMaxSize().nestedScroll(nestedScroll).testTag(DRAWER_GRID_TAG),
        contentPadding = PaddingValues(
            start = 8.dp,
            end = if (letterBar) LetterBarRoom else 8.dp,
            // From the bottom, the first row sits close over the search field under it.
            top = if (fromBottom) 24.dp else 8.dp,
            bottom = if (fromBottom) 8.dp else 24.dp,
        ),
        // From the bottom, a few rows sit low, next to the field, not at the top of an empty grid.
        verticalArrangement = Arrangement.spacedBy(8.dp, if (fromBottom) Alignment.Bottom else Alignment.Top),
        reverseLayout = fromBottom,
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
                            badge = workBadges,
                            isNew = PackageUser(entry.key.packageName, entry.key.userSerial) in newApps,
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
        items(items, key = { it.key }) { item ->
            when (item) {
                is DrawerItem.App -> AppTile(
                    entry = item.entry,
                    greyed = greyAll || (greyWork && item.entry.profile == ProfileKind.WORK),
                    tagPrefix = APP_TILE_TAG_PREFIX,
                    onLaunch = launch,
                    badge = workBadges,
                    isNew = PackageUser(item.entry.key.packageName, item.entry.key.userSerial) in newApps,
                )
                is DrawerItem.Folder -> DrawerFolderTile(item)
            }
        }
        footer?.let { f ->
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { f() }
        }
    }
    if (letterBar) FastScroller(sections, gridState, headers.count, Modifier.fillMaxSize())
    }
}

/** The room the grid leaves at its end for the letter bar. */
private val LetterBarRoom = 32.dp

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

/**
 * Returns a click handler that launches through the window's [LocalActionRunner], scaling up from the tile, and
 * reports a refusal. Bounds are root-relative, as the runner expects.
 */
@Composable
internal fun rememberTileLauncher(onLaunchFailed: () -> Unit): (AppKey, LayoutCoordinates) -> Unit {
    val runner = LocalActionRunner.current
    return { key, coordinates ->
        val bounds = coordinates.takeIf { it.isAttached }?.boundsInRoot()?.roundToIntRect()
        if (!runner.run(Action.LaunchApp(key, bounds))) onLaunchFailed()
    }
}

/**
 * One drawer app. A tap launches it. Inside the home window (a [LocalHomeController] is provided) a long press opens
 * its menu, and moving on closes the drawer and drags the app onto home; its accessibility actions offer Add to home
 * (instead of the drag), App info and Hide.
 */
@Composable
internal fun AppTile(
    entry: AppEntry,
    greyed: Boolean,
    tagPrefix: String,
    onLaunch: (AppKey, LayoutCoordinates) -> Unit,
    badge: Boolean,
    isNew: Boolean,
    modifier: Modifier = Modifier,
) {
    val icon = rememberAppIcon(entry.key)
    // A work app outside the Work tab (in the All tab's recents) carries the work badge.
    val workBadge = if (badge && entry.profile == ProfileKind.WORK) rememberWorkBadge(entry.key.userSerial) else null
    val grey = greyed || entry.suspended || entry.archived || entry.focusPaused
    val dot = rememberNotificationDot(listOf(entry.key))
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val iconCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val controller = LocalHomeController.current
    val description = if (grey) stringResource(R.string.a11y_unavailable, entry.label) else entry.label
    val openLabel = stringResource(R.string.a11y_open)
    val menuLabel = stringResource(R.string.a11y_show_menu)
    val interactions = if (controller != null) {
        val picture: @Composable () -> Unit = { AppIcon(entry.key, grey, Modifier.fillMaxSize(), work = entry.profile == ProfileKind.WORK) }
        val interaction = remember { MutableInteractionSource() }
        Modifier
            .indication(interaction, ripple())
            .itemGestures(
                interactionSource = interaction,
                onTap = { coordinates[0]?.let { onLaunch(entry.key, it) } },
                onLongPress = { at -> iconCoordinates[0]?.let { controller.onDrawerLongPress(entry, it, at, picture) } },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                onClick(label = openLabel) {
                    coordinates[0]?.let { onLaunch(entry.key, it) }
                    true
                }
                onLongClick(label = menuLabel) {
                    iconCoordinates[0]?.let { controller.showDrawerMenu(entry, it) }
                    true
                }
                customActions = controller.drawerActions(entry) { iconCoordinates[0] }
            }
    } else {
        Modifier.clickable { coordinates[0]?.let { onLaunch(entry.key, it) } }
    }
    Column(
        modifier
            .testTag(tagPrefix + entry.key.flatten())
            .clip(MaterialTheme.shapes.large)
            .onPlaced { coordinates[0] = it }
            .then(interactions)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val iconModifier = Modifier.size(DrawerIconSize).onPlaced { iconCoordinates[0] = it }.notificationDot(dot).alpha(if (grey) 0.5f else 1f)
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
        // One line that fades where it overflows, at home's label size (spec §5.6).
        val labelStyle = appLabelStyle().copy(color = MaterialTheme.colorScheme.onSurface)
        if (isNew) {
            // A new app's dot comes before its label, not on its icon (L9).
            Row(Modifier.padding(top = LabelGap), verticalAlignment = Alignment.CenterVertically) {
                NewAppDot(Modifier.padding(end = 4.dp))
                FadingLabel(text = entry.label, style = labelStyle, greyed = grey, modifier = Modifier.weight(1f, fill = false))
            }
        } else {
            FadingLabel(text = entry.label, style = labelStyle, greyed = grey, modifier = Modifier.padding(top = LabelGap))
        }
    }
}

private val GreyFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
