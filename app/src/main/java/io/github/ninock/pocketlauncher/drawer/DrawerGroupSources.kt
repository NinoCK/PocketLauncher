package io.github.ninock.pocketlauncher.drawer

import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.drawer.DrawerGroups
import io.github.ninock.pocketlauncher.core.drawer.DrawerItem
import io.github.ninock.pocketlauncher.core.drawer.DrawerModel
import io.github.ninock.pocketlauncher.core.drawer.DrawerPages
import io.github.ninock.pocketlauncher.core.drawer.TabPage
import io.github.ninock.pocketlauncher.core.drawer.drawerPages
import io.github.ninock.pocketlauncher.core.search.AppIndex
import io.github.ninock.pocketlauncher.core.search.EnterAction
import io.github.ninock.pocketlauncher.core.search.SearchResults
import io.github.ninock.pocketlauncher.core.search.enterAction
import io.github.ninock.pocketlauncher.core.search.searchApps
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.text.Collator
import java.util.Locale

/**
 * The drawer's sort, custom tabs and folders as home shows them (L11), for [HomeViewModel.drawerGroups]: the Sort
 * setting and the stored groups followed live, the ranks the sort needs ([DrawerRanks]), and the drawer's grids
 * worked out from them and [drawer] off the main thread ([pages]). While a custom tab shows ([customTab]), the drawer's
 * field ([query]) searches that tab's apps ([tabResults]), as it searches the Work tab's in Work.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DrawerGroupSources(
    private val graph: AppGraph,
    scope: CoroutineScope,
    drawer: StateFlow<DrawerModel?>,
    query: Flow<String>,
) {
    /** The groups as stored, for the menus (which folder an app is in); empty until read. */
    val groups: StateFlow<DrawerGroups> = graph.drawerGroups.groups.stateIn(scope, SharingStarted.Eagerly, DrawerGroups.EMPTY)

    /**
     * The drawer's grids: All with its folders, Work, and the custom tabs, in the chosen sort; null until the drawer's
     * apps, the groups and the sort's ranks are all known, so nothing is laid out twice on the way.
     */
    val pages: StateFlow<DrawerPages?> = combine(
        drawer,
        graph.drawerGroups.groups,
        graph.settings.flow(Prefs.DrawerSort).flatMapLatest { sort -> graph.drawerRanks.ranks(sort).map { sort to it } },
    ) { model, groups, (sort, ranks) ->
        model?.let {
            drawerPages(
                model = it,
                groups = groups,
                sort = sort,
                ranks = ranks,
                labelOrder = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY },
                unnamedFolder = graph.app.getString(R.string.folder_unnamed),
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The custom tab the drawer shows (its id), or null for All and Work. */
    val customTab = MutableStateFlow<String?>(null)

    /** The drawer field's matches among the custom tab's apps, best first, scoped to its id; empty for All and Work. */
    val tabResults: StateFlow<SearchResults<AppEntry>> = combine(pages, customTab, query) { pages, id, text ->
        val tab = pages?.tabs?.firstOrNull { it.id == id }
        if (tab == null) SearchResults.empty() else searchApps(text, index(tab), scope = tab.id)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchResults.empty())

    /** What Enter does for [query] in custom tab [tabId]: its top match, else a web search ([webAvailable]). */
    fun enterFor(query: String, tabId: String, webAvailable: Boolean): EnterAction<AppEntry>? {
        val tab = pages.value?.tabs?.firstOrNull { it.id == tabId } ?: return null
        return enterAction(searchApps(query, index(tab), limit = 1), webAvailable)
    }

    /** Reads usage again for Most used (when it is the sort): home came back, maybe from an app opened elsewhere. */
    fun refreshOnResume() = graph.drawerRanks.refresh()

    /** Changes the stored groups with [change] (home's folder actions); false when it couldn't be saved. */
    suspend fun edit(change: (DrawerGroups) -> DrawerGroups): Boolean = graph.drawerGroups.edit(change)

    private fun index(tab: TabPage): AppIndex<AppEntry> =
        AppIndex(tab.page.items.filterIsInstance<DrawerItem.App>().map { it.entry }) { it.label }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
