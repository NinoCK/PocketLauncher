package io.github.ninock.pocketlauncher.home.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.search.SearchResults
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.drawer.TopRowMode
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import io.github.ninock.pocketlauncher.core.search.EnterAction
import io.github.ninock.pocketlauncher.drawer.NewAppDot
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel

const val SEARCH_LAYER_TAG = "search_layer"
const val SEARCH_FIELD_TAG = "search_field"

/** Test tag of an app row in the search layer: this prefix plus the flattened app key. */
const val SEARCH_APP_TAG_PREFIX = "search_app:"

/**
 * Built-in search (spec §5.3), the SEARCH layer: a full-height surface over home and the drawer, with the field at the
 * top, the keyboard up, and below it the calculator's answer, the matching apps (the top hit, which Enter launches,
 * tinted), the app shortcuts that match (a few, under the apps) and "Search the web". With an empty field it lists the recent apps. It is composed only while it is in
 * the layer stack, and fades and rises in with [HomeState.searchProgress].
 */
@Composable
fun SearchLayer(state: HomeState, vm: HomeViewModel) {
    val shown by remember(state) { derivedStateOf { state.searchProgress > 0f } }
    if (shown) SearchSurface(state, vm)
}

@Composable
private fun SearchSurface(state: HomeState, vm: HomeViewModel) {
    val runner = LocalActionRunner.current
    val field = state.searchField
    val results by vm.layerResults.collectAsStateWithLifecycle()
    val web by vm.webSearchAvailable.collectAsStateWithLifecycle()
    val drawer by vm.drawer.collectAsState()
    val newApps by vm.newApps.collectAsState()
    val recentKeys by vm.searchRow.collectAsState()
    val topRowMode by vm.topRowMode.collectAsState()
    val focus = remember { FocusRequester() }
    // Where each row sits, so a launch scales up from it, Enter's too.
    val rows = remember { HashMap<AppKey, LayoutCoordinates>() }

    // The shortcuts are indexed the first time search opens.
    LaunchedEffect(vm) { vm.searchShortcutsWanted() }
    LaunchedEffect(field, vm) { snapshotFlow { field.text.toString() }.collect { vm.layerQuery.value = it } }
    KeyboardWhileOpen(focus, state.searchOpen)

    val launch: (AppKey) -> Unit = { key ->
        val bounds = rows[key]?.takeIf { it.isAttached }?.boundsInRoot()?.roundToIntRect()
        if (!runner.run(Action.LaunchApp(key, bounds))) vm.say(R.string.launch_failed)
    }
    val searchWeb: (String) -> Unit = { query ->
        if (!runner.run(Action.SearchWeb(query))) vm.say(R.string.search_web_failed)
    }
    val enter: () -> Unit = {
        when (val action = vm.enterFor(field.text.toString(), tab = null)) {
            is EnterAction.Launch -> launch(action.item.key)
            is EnterAction.Web -> searchWeb(action.query)
            null -> Unit
        }
    }
    val text = field.text.toString()
    // Results are worked out off the main thread, a moment behind the field. While typing, the rows for the keystroke
    // before stay until this one's land (they then change in place, by key); a blank field forgets them, so a
    // reopened search never flashes the last query's rows. A plain holder, not state: reading it never recomposes.
    val lastShown = remember { arrayOfNulls<SearchResults<AppEntry>>(1) }
    val current = results.forTyping(text, scope = null, lastShown = lastShown[0])
    lastShown[0] = current
    val byKey = remember(drawer) { drawer?.let { (it.all + it.work.orEmpty()).associateBy { app -> app.key } }.orEmpty() }
    val recents = remember(recentKeys, byKey) { recentKeys.mapNotNull { byKey[it] } }
    val launchFailed = { vm.say(R.string.launch_failed) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
        modifier = Modifier
            .fillMaxSize()
            .testTag(SEARCH_LAYER_TAG)
            .graphicsLayer {
                val progress = state.searchProgress
                alpha = progress
                translationY = (1f - progress) * RISE.toPx()
            },
    ) {
        Column(Modifier.statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { state.closeSearch() }) {
                    Icon(rememberVectorPainter(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = stringResource(R.string.search_close))
                }
                SearchField(
                    state = field,
                    placeholder = stringResource(R.string.search_field_hint),
                    onSearch = enter,
                    focusRequester = focus,
                    modifier = Modifier.weight(1f).testTag(SEARCH_FIELD_TAG),
                )
            }
            LazyColumn(
                // Clear of the keyboard and the navigation bar; applied while laying out, so the keyboard's animation
                // never recomposes the results.
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (text.isBlank()) {
                    if (recents.isNotEmpty()) {
                        item(key = "recent_title") { SectionTitle(stringResource(if (topRowMode == TopRowMode.SUGGESTED) R.string.search_suggested else R.string.search_recent)) }
                        items(recents, key = { "recent:" + it.key.flatten() }) { app ->
                            AppRow(
                                app,
                                emptyList(),
                                top = false,
                                isNew = PackageUser(app.key.packageName, app.key.userSerial) in newApps,
                                onClick = { launch(app.key) },
                                onPlaced = { rows[app.key] = it },
                            )
                        }
                    }
                } else if (current != null) {
                    current.calculation?.let { calculation ->
                        item(key = "calc") {
                            CalculationRow(current.query, calculation, onCopied = { vm.say(R.string.search_calc_copied) }, modifier = Modifier.clip(MaterialTheme.shapes.large))
                        }
                    }
                    items(current.apps, key = { it.item.key.flatten() }) { match ->
                        AppRow(
                            match.item,
                            match.ranges,
                            top = match === current.apps.first(),
                            isNew = PackageUser(match.item.key.packageName, match.item.key.userSerial) in newApps,
                            onClick = { launch(match.item.key) },
                            onPlaced = { rows[match.item.key] = it },
                        )
                    }
                    items(current.shortcuts, key = { "shortcut:" + it.item.entry.run { "$packageName/$id#$userSerial" } }) { hit ->
                        ShortcutRow(hit, byKey[hit.item.entry.app]?.label.orEmpty(), onLaunchFailed = launchFailed)
                    }
                    if (current.apps.isEmpty() && current.shortcuts.isEmpty() && current.calculation == null) {
                        item(key = "none") {
                            Text(
                                stringResource(R.string.search_no_apps, current.webQuery),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                        }
                    }
                    if (web) {
                        item(key = "web") { WebSearchRow(current.webQuery, onClick = { searchWeb(current.webQuery) }, modifier = Modifier.clip(MaterialTheme.shapes.large)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
    )
}

/**
 * One app: its icon, its label with the matched [ranges] highlighted, and "Work" for a work app. The [top] hit, which
 * Enter launches, sits on a tinted plate.
 * A [isNew] app has the drawer's "new" dot before its label.
 */
@Composable
private fun AppRow(app: AppEntry, ranges: List<IntRange>, top: Boolean, isNew: Boolean, onClick: () -> Unit, onPlaced: (LayoutCoordinates) -> Unit) {
    val grey = app.suspended || app.archived || app.focusPaused
    ListItem(
        onClick = onClick,
        modifier = Modifier
            .testTag(SEARCH_APP_TAG_PREFIX + app.key.flatten())
            .clip(MaterialTheme.shapes.large)
            .onPlaced(onPlaced),
        leadingContent = { AppIcon(app.key, grey, Modifier.size(40.dp), work = app.profile == ProfileKind.WORK) },
        supportingContent = if (app.profile == ProfileKind.WORK) {
            { Text(stringResource(R.string.drawer_tab_work)) }
        } else {
            null
        },
        colors = ListItemDefaults.colors(
            containerColor = if (top) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        if (isNew) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NewAppDot(Modifier.padding(end = 8.dp))
                Text(highlighted(app.label, ranges), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
        } else {
            Text(highlighted(app.label, ranges), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** How far the layer rises as it comes in. */
private val RISE = 24.dp
