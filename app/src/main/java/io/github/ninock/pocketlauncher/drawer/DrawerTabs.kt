package io.github.ninock.pocketlauncher.drawer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.drawer.DrawerTab
import io.github.ninock.pocketlauncher.core.drawer.TabPage
import io.github.ninock.pocketlauncher.home.HomeViewModel

/** Test tag of a custom tab in the drawer's tab row: this prefix plus the tab's id. */
const val DRAWER_TAB_TAG_PREFIX = "drawer_tab:"

/**
 * The drawer's tabs (L11): All, Work when there is a work profile ([work]), then the user's own [tabs] (Settings ›
 * Drawer › Tabs), in their order. With custom tabs the row scrolls, so any number of them fit; with All | Work alone it
 * is the fixed row it always was. [custom] is the custom tab showing (its id), or null while All or Work ([selected])
 * shows.
 */
@Composable
internal fun DrawerTabRow(
    work: Boolean,
    tabs: List<TabPage>,
    selected: DrawerTab,
    custom: String?,
    onSelect: (DrawerTab) -> Unit,
    onSelectCustom: (String) -> Unit,
) {
    val fixed = listOfNotNull(DrawerTab.ALL, DrawerTab.WORK.takeIf { work })
    val customIndex = tabs.indexOfFirst { it.id == custom }
    val index = if (customIndex >= 0) fixed.size + customIndex else fixed.indexOf(selected).coerceAtLeast(0)
    val content: @Composable () -> Unit = {
        fixed.forEach { tab ->
            Tab(
                selected = customIndex < 0 && tab == selected,
                onClick = { onSelect(tab) },
                text = { Text(stringResource(if (tab == DrawerTab.WORK) R.string.drawer_tab_work else R.string.drawer_tab_all)) },
            )
        }
        tabs.forEach { tab ->
            Tab(
                selected = tab.id == custom,
                onClick = { onSelectCustom(tab.id) },
                text = { Text(tab.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag(DRAWER_TAB_TAG_PREFIX + tab.id),
            )
        }
    }
    if (tabs.isEmpty()) {
        PrimaryTabRow(selectedTabIndex = index, containerColor = Color.Transparent, modifier = Modifier.padding(horizontal = 16.dp)) { content() }
    } else {
        PrimaryScrollableTabRow(selectedTabIndex = index, containerColor = Color.Transparent, edgePadding = 16.dp) { content() }
    }
}

/**
 * A custom tab's apps (L11): personal and work together, work apps with the system's work badge (greyed while the work
 * profile is paused, [workPaused]), in the drawer's sort, with the letter bar in A to Z. A tab with no app to show says
 * so, with Choose apps, which opens Settings › Drawer, where its apps are chosen.
 */
@Composable
internal fun CustomTabGrid(
    tab: TabPage,
    workPaused: Boolean,
    columns: Int,
    gridState: LazyGridState,
    vm: HomeViewModel,
    onLaunchFailed: () -> Unit,
    nestedScroll: NestedScrollConnection,
    letterBar: Boolean,
) {
    val runner = LocalActionRunner.current
    val headers = if (tab.page.items.isNotEmpty()) {
        GridHeaders()
    } else {
        GridHeaders(card = { EmptyTab(onChoose = { runner.run(Action.OpenSettings(SettingsSection.DRAWER)) }) })
    }
    AppGrid(
        items = tab.page.items,
        columns = columns,
        sections = tab.page.sections,
        gridState = gridState,
        vm = vm,
        onLaunchFailed = onLaunchFailed,
        nestedScroll = nestedScroll,
        modifier = Modifier.fillMaxSize(),
        headers = headers,
        greyWork = workPaused,
        letterBar = letterBar,
    )
}

@Composable
private fun EmptyTab(onChoose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.drawer_tab_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        FilledTonalButton(onClick = onChoose) { Text(stringResource(R.string.drawer_tab_choose_apps)) }
    }
}
