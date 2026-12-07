package io.github.ninock.pocketlauncher.home

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Bundle
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.apps.ShortcutSearchIndex
import io.github.ninock.pocketlauncher.apps.WorkToggleResult
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.drawerApps
import io.github.ninock.pocketlauncher.core.apps.recordsLaunch
import io.github.ninock.pocketlauncher.core.drawer.DrawerModel
import io.github.ninock.pocketlauncher.core.drawer.DrawerSearchPosition
import io.github.ninock.pocketlauncher.core.drawer.TopRowMode
import io.github.ninock.pocketlauncher.core.home.FolderBackgroundChoice
import io.github.ninock.pocketlauncher.core.drawer.DrawerTab
import io.github.ninock.pocketlauncher.core.drawer.drawerModel
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.HomeGesture
import io.github.ninock.pocketlauncher.core.look.DrawerBackground
import io.github.ninock.pocketlauncher.core.look.PageTransition
import io.github.ninock.pocketlauncher.core.gestures.SystemRoute
import io.github.ninock.pocketlauncher.core.gestures.lockRoute
import io.github.ninock.pocketlauncher.core.gestures.notificationsRoute
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import io.github.ninock.pocketlauncher.core.layout.resolveGeometry
import io.github.ninock.pocketlauncher.core.notifications.NotificationDots
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.core.search.AppIndex
import io.github.ninock.pocketlauncher.core.search.EnterAction
import io.github.ninock.pocketlauncher.core.search.SearchResults
import io.github.ninock.pocketlauncher.core.search.enterAction
import io.github.ninock.pocketlauncher.core.search.searchApps
import io.github.ninock.pocketlauncher.drawer.DrawerGroupSources
import io.github.ninock.pocketlauncher.drawer.LockedApps
import io.github.ninock.pocketlauncher.focus.FocusState
import io.github.ninock.pocketlauncher.icons.IconCache
import io.github.ninock.pocketlauncher.panel.PanelSources
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SearchProvider
import io.github.ninock.pocketlauncher.search.PocketSearch
import io.github.ninock.pocketlauncher.searchbar.SearchBarSources
import io.github.ninock.pocketlauncher.widgets.WidgetController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

/** The home settings that change how tiles look, read together so one change recomposes once. */
@Immutable
data class HomeLook(
    val iconSizePercent: Int = Prefs.IconSizePercent.default,
    val showLabels: Boolean = Prefs.ShowLabels.default,
    val searchPillVisible: Boolean = Prefs.SearchPillVisible.default,
    val defaultPage: Int = Prefs.DefaultPage.default,
    val labelSizePercent: Int = Prefs.LabelSizePercent.default,
) {
    val iconSizeDp: Float get() = IconCache.BASE_DP * iconSizePercent / 100f

    /** How much larger (or smaller) than the theme's label size app names are drawn, on home and in the drawer. */
    val labelScale: Float get() = labelSizePercent / 100f
}

/** These entries with those whose flattened key is in [paused] marked as paused by Focus (L16); the list itself when none is. */
private fun List<AppEntry>.focusMarked(paused: Set<String>): List<AppEntry> =
    if (paused.isEmpty()) this else map { if (it.key.flatten() in paused) it.copy(focusPaused = true) else it }

/** A short in-tree message: a string resource and its format arguments. */
data class HomeMessage(val text: Int, val args: List<Any> = emptyList())

/**
 * A gesture that may need the launcher's accessibility service: [message] names the setting, for when the service is
 * off; [failed] says the action didn't happen, for when the service is on but the system refused it.
 */
enum class ServiceNeed(val message: Int, val failed: Int) {
    NOTIFICATIONS(R.string.gesture_needs_service_notifications, R.string.gesture_notifications_failed),
    LOCK(R.string.gesture_needs_service_lock, R.string.gesture_lock_failed),
    QUICK_SETTINGS(R.string.gesture_needs_service_quick_settings, R.string.gesture_quick_settings_failed),
    RECENTS(R.string.gesture_needs_service_recents, R.string.gesture_recents_failed),
}

/**
 * The apps search finds, indexed once per drawer change (off the main thread): [all] for the search layer (personal
 * and work apps), [personal] and [work] for the drawer's tabs. Hidden apps are already out of the drawer's lists, and
 * label overrides applied.
 */
class SearchIndex(model: DrawerModel) {
    val all: AppIndex<AppEntry> = AppIndex(model.all + model.work.orEmpty()) { it.label }
    val personal: AppIndex<AppEntry> = AppIndex(model.all) { it.label }
    val work: AppIndex<AppEntry>? = model.work?.let { apps -> AppIndex(apps) { it.label } }

    fun forTab(tab: DrawerTab): AppIndex<AppEntry> = if (tab == DrawerTab.WORK) work ?: personal else personal
}

/**
 * The window space the home grid gets, in dp: the full width, and the height above the dock. [insetsKnown] is false
 * while the system bars still measure zero (before the first insets dispatch).
 */
data class GridArea(val widthDp: Float, val heightDp: Float, val insetsKnown: Boolean = true)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val graph: AppGraph, savedState: SavedStateHandle) : ViewModel() {
    /** The drawer's label overrides (flattened AppKey → label), also used by home items without their own. */
    private val appLabels: StateFlow<Map<String, String>> = graph.settings.flow(Prefs.AppLabels)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** L16: Focus, the apps it pauses now and the dialog that asks about one (evaluated by the home screen). */
    val focus: FocusState = FocusState(graph.settings, viewModelScope)

    /** Hidden apps (flattened AppKeys): out of the drawer, its sections and recents; kept on home. */
    val hiddenApps: StateFlow<Set<String>> = graph.settings.flow(Prefs.HiddenApps)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /**
     * null until the catalog has loaded. Hidden apps are left out and label overrides applied (spec §5.2). Sorted with
     * a collator for the language at each change, so after a language change (which rescans the labels) the drawer is
     * in the new language's order.
     */
    val drawer: StateFlow<DrawerModel?> = combine(graph.catalog.state, hiddenApps, appLabels, focus.paused) { state, hidden, labels, paused ->
        if (!state.loaded) {
            null
        } else {
            drawerModel(
                apps = drawerApps(state.apps.focusMarked(paused), hidden, labels),
                hasWorkProfile = state.work != null,
                workPaused = state.work?.paused ?: false,
                labelOrder = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY },
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val recents: StateFlow<List<AppKey>> get() = graph.recents.recents

    /** The drawer's top row: the recent apps, the suggested ones or none, by Settings › Drawer › Top row. */
    val topRow: StateFlow<List<AppKey>> get() = graph.recents.topRow

    /** The apps the built-in search lists before anything is typed: the suggested ones when they are chosen, else the recent ones. */
    val searchRow: StateFlow<List<AppKey>> get() = graph.recents.searchRow

    /** Settings › Drawer › Top row. */
    val topRowMode: StateFlow<TopRowMode> = graph.settings.flow(Prefs.DrawerTopRow)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.DrawerTopRow.default)

    /** Asked for again each time the drawer opens, so a "new" mark that has run out goes (they end with time, not an event). */
    private val markCheck = MutableStateFlow(0)

    /** L9: the packages the drawer marks "new" (installed in the last few days, not opened since). */
    val newApps: StateFlow<Set<PackageUser>> = graph.newApps.marked(markCheck)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptySet())

    val drawerColumns: StateFlow<Int> = graph.settings.flow(Prefs.DrawerColumns)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), Prefs.DrawerColumns.default)

    /** The home settings; null until they have loaded, so nothing is laid out from placeholder values. */
    val look: StateFlow<HomeLook?> = combine(
        graph.settings.flow(Prefs.IconSizePercent),
        graph.settings.flow(Prefs.ShowLabels),
        graph.settings.flow(Prefs.SearchPillVisible),
        graph.settings.flow(Prefs.DefaultPage),
        graph.settings.flow(Prefs.LabelSizePercent),
    ) { size, labels, pill, page, labelSize -> HomeLook(size, labels, pill, page, labelSize) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What home draws: null until the layout, the grid and the catalog are all known. */
    val home: StateFlow<HomeModel?> = combine(graph.layout.fitted, graph.catalog.state, appLabels, focus.paused) { fitted, catalog, labels, paused ->
        if (fitted == null || !catalog.loaded) null else buildHomeModel(fitted, catalog, labels, paused)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Every change home makes: layout edits, hiding, renaming. */
    val editor: HomeEditor get() = graph.editor

    /** The catalog, for menus (shortcuts, whether an app can be uninstalled). */
    val catalog get() = graph.catalog

    /** App shortcuts for the long-press menus. */
    val shortcuts get() = graph.shortcuts

    /**
     * The home window's widgets: the add flow (its add in progress kept in [savedState], so it survives process
     * death), Reconfigure, and the shared host and views.
     */
    val widgets: WidgetController = WidgetController(
        graph.widgets,
        graph.editor,
        graph.layout,
        savedState,
        viewModelScope,
    ) { message, args -> say(message, *args) }

    /**
     * The left panel (spec §5.4): its mode and last tab, its cards, and the media, calendar and news sources, each
     * dormant until the panel shows what it feeds.
     */
    val panel: PanelSources = PanelSources(graph, viewModelScope)

    /** I1: the search bar's position and items, the weather, the flashlight and voice search. */
    val searchBar: SearchBarSources = SearchBarSources(graph, viewModelScope)

    /** L15: the drawer's Hidden apps and Private containers, at the end of its All tab. */
    val lockedApps: LockedApps = LockedApps(graph, viewModelScope) { message -> say(message) }

    /** The drawer label override of [key], or null. */
    fun appLabel(key: AppKey): String? = appLabels.value[key.flatten()]

    /** The app's own label (no override), or null when the catalog doesn't list it. */
    fun originalLabel(key: AppKey): String? = graph.catalog.state.value.apps.firstOrNull { it.key == key }?.label

    /** Home reports the page it shows, so a pin request lands there. */
    fun onPageShown(pageId: String?) {
        graph.currentPageId.value = pageId
    }

    private val gridArea = MutableStateFlow<GridArea?>(null)

    private val _ready = MutableStateFlow(false)

    /** True once home has a page to show and the default page's and dock's icons are warm (spec §6.5). */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _usageAccess = MutableStateFlow<Boolean?>(null)

    /** Whether usage access is given (the recents row's apps opened from anywhere); null until checked. */
    val usageAccess: StateFlow<Boolean?> = _usageAccess.asStateFlow()

    /** True while usage access is missing and the user has not dismissed or followed the hint (never before a check). */
    val showUsageHint: StateFlow<Boolean> = combine(
        _usageAccess,
        graph.settings.flow(Prefs.UsageHintShown),
        graph.settings.flow(Prefs.DrawerTopRow),
    ) { access, shown, topRow ->
        access == false && !shown && topRow != TopRowMode.OFF
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    /**
     * Whether the first-run flow was finished or skipped (spec §5.1); null until the setting has loaded, and the
     * splash waits for it, so the flow is either there from the first frame or not at all.
     */
    val onboardingDone: StateFlow<Boolean?> = graph.settings.flow(Prefs.OnboardingDone)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The step the first-run flow has reached, shared with the setup screen; null until it has been read. */
    val onboardingStep: StateFlow<OnboardingStep?> get() = graph.onboarding.step

    /** The first-run flow moved to [step] on home: stored, and shown by the setup screen too. */
    fun onboardingStepChanged(step: OnboardingStep) = graph.onboarding.moveTo(step)

    /** The first-run flow was finished or skipped: it never shows again. */
    fun finishOnboarding() {
        viewModelScope.launch { if (!graph.settings.set(Prefs.OnboardingDone, true)) say(R.string.home_save_failed) }
    }

    /**
     * The home role was asked for (the first-run flow's request, or the in-home prompt's), or declined in the flow:
     * the in-home prompt (the "Just once" safety) won't ask again.
     */
    fun markHomeRoleAsked() {
        viewModelScope.launch { if (!graph.settings.set(Prefs.HomeRoleAsked, true)) say(R.string.home_save_failed) }
    }

    init {
        // Decided before the first drawer open, so the grid does not jump when the hint appears.
        refreshUsageAccess()
        // The grid: settings, with Auto resolved from the space the home screen measured.
        viewModelScope.launch {
            combine(
                // A measurement with zero insets is used only if no real one follows shortly.
                gridArea.filterNotNull().transformLatest { area ->
                    if (!area.insetsKnown) delay(ZERO_INSETS_GRACE_MS)
                    emit(area)
                },
                graph.settings.flow(Prefs.HomeColumns),
                graph.settings.flow(Prefs.HomeRows),
                graph.settings.flow(Prefs.DockSlots),
            ) { area, columns, rows, dock -> resolveGeometry(columns, rows, dock, area.widthDp, area.heightDp) }
                .distinctUntilChanged()
                .collect { graph.layout.setGeometry(it) }
        }
        // Read from the settings themselves, not from `look`, whose first value is only a placeholder.
        val iconSizeDp = graph.settings.flow(Prefs.IconSizePercent).map { HomeLook(iconSizePercent = it).iconSizeDp }
        viewModelScope.launch {
            iconSizeDp.distinctUntilChanged().collect { graph.icons.ensureSizeDp(it) }
        }
        graph.seedLayoutIfEmpty()
        // Once per process, after the add in progress (if any) is restored, so its widget id is spared.
        viewModelScope.launch { graph.widgets.sweepOrphans(graph.layout, widgets.pendingWidgetId) { graph.editor.widgetsHeldForUndo } }
        // I fix wave: once home has measured its cells, widgets placed before the Padding's inset get a minimum that
        // counts it, so fewer columns never shrink them below what they need drawn padded.
        viewModelScope.launch {
            graph.homeArea.filterNotNull().first()
            widgets.raiseLegacyMinimums()
        }
        viewModelScope.launch {
            graph.icons.ensureSizeDp(iconSizeDp.first())
            val defaultPage = graph.settings.flow(Prefs.DefaultPage).first()
            val model = home.filterNotNull().first { it.pages.isNotEmpty() }
            val page = model.pages[defaultPage.coerceIn(0, model.pages.lastIndex)]
            graph.icons.warm((page.tiles + model.dock).flatMap { it.iconKeys }.distinct())
            graph.icons.warmCustom((page.tiles + model.dock).mapNotNull { it.customIcon }.distinct())
            _ready.value = true
        }
    }

    /** The home screen reports the space its grid gets; Auto columns and rows are worked out from it. */
    fun onGridArea(area: GridArea) {
        gridArea.value = area
        // The settings preview resolves Auto from the same measurement (a zero-inset reading is only provisional).
        if (area.insetsKnown) graph.homeArea.value = area
    }

    /**
     * Starts the app; the launch is logged only when the system accepted it, and never for an app in the private space
     * (L15: nothing about it is stored).
     */
    fun launch(key: AppKey, sourceBounds: Rect?, options: Bundle?): Boolean {
        val started = graph.catalog.launch(key, sourceBounds, options)
        val recorded = started && recordsLaunch(key, graph.catalog.state.value.privateSpace?.userSerial)
        if (recorded) {
            viewModelScope.launch { graph.launchLog.record(key, System.currentTimeMillis()) }
            viewModelScope.launch { graph.newApps.opened(PackageUser(key.packageName, key.userSerial)) }
        }
        return started
    }

    fun launchShortcut(packageName: String, shortcutId: String, userSerial: Long, sourceBounds: Rect?, options: Bundle?): Boolean {
        val started = graph.catalog.launchShortcut(packageName, shortcutId, userSerial, sourceBounds, options)
        if (started) viewModelScope.launch { graph.newApps.opened(PackageUser(packageName, userSerial)) }
        return started
    }

    fun setWorkPaused(paused: Boolean): WorkToggleResult = graph.catalog.setWorkPaused(paused)

    fun openAppInfo(key: AppKey, sourceBounds: Rect?, options: Bundle?): Boolean = graph.catalog.openAppDetails(key, sourceBounds, options)

    fun uninstallIntent(key: AppKey): Intent? = graph.catalog.uninstallIntent(key)

    fun onDrawerOpened() {
        markCheck.value++
        graph.recents.refreshSystem()
        refreshUsageAccess()
    }

    private fun refreshUsageAccess() {
        viewModelScope.launch(Dispatchers.IO) {
            // A SecurityException (access revoked mid-check) counts as not allowed.
            _usageAccess.value = runCatching { graph.systemUsage.hasAccess() }.getOrDefault(false)
        }
    }

    fun dismissUsageHint() {
        viewModelScope.launch { if (!graph.settings.set(Prefs.UsageHintShown, true)) say(R.string.home_save_failed) }
    }

    private val _messages = MutableSharedFlow<HomeMessage>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Short messages for home's in-tree snackbar, such as a change that couldn't be saved. */
    val messages: SharedFlow<HomeMessage> = _messages.asSharedFlow()

    /** Shows [message] (a string resource, formatted with [args]) in home's snackbar. */
    fun say(message: Int, vararg args: Any) {
        _messages.tryEmit(HomeMessage(message, args.toList()))
    }

    fun usageAccessIntent(): Intent = graph.systemUsage.accessSettingsIntent()

    // Search (spec §5.3, §6.8).

    /** "Search with", followed live: read each time search opens. */
    val searchProvider: StateFlow<SearchProvider> = graph.settings.flow(Prefs.SearchProvider)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.SearchProvider.default)

    private val _pocketSearch = MutableStateFlow<ComponentName?>(null)

    /** PocketSearch's overlay activity, or null when it isn't installed; checked again on every resume. */
    val pocketSearch: StateFlow<ComponentName?> = _pocketSearch.asStateFlow()

    private val _webSearch = MutableStateFlow(false)

    /** Whether an app handles `ACTION_WEB_SEARCH`, so built-in search can offer "Search the web". */
    val webSearchAvailable: StateFlow<Boolean> = _webSearch.asStateFlow()

    /**
     * Checks again what can change while home is away: PocketSearch installed or removed, a web-search app, usage
     * access, and PocketNews installed, updated or removed (presence only).
     */
    fun refreshOnResume() {
        panel.refreshOnResume()
        searchBar.refreshOnResume()
        graph.glance.refreshAsync()
        drawerGroups.refreshOnResume()
        // Usage access may have been given in the system screen the first-run flow or the drawer's hint opened.
        refreshUsageAccess()
        viewModelScope.launch(Dispatchers.IO) {
            _pocketSearch.value = PocketSearch.resolve(graph.app)
            _webSearch.value = try {
                graph.app.packageManager.resolveActivity(Intent(Intent.ACTION_WEB_SEARCH), PackageManager.MATCH_DEFAULT_ONLY) != null
            } catch (_: RuntimeException) {
                false
            }
        }
    }

    /** The overlay to open for search now, or null for the built-in search (chosen, or PocketSearch missing). */
    fun pocketSearchTarget(): ComponentName? =
        if (searchProvider.value == SearchProvider.POCKET_SEARCH) _pocketSearch.value else null

    /** Starting the overlay failed (it was removed since the last check): built-in search until the next resume. */
    fun pocketSearchGone() {
        _pocketSearch.value = null
    }

    /** As a resume check finding PocketSearch's overlay at [target]: for tests, whose view model never resumes. */
    @VisibleForTesting
    internal fun pocketSearchFound(target: ComponentName) {
        _pocketSearch.value = target
    }

    /** The drawer's apps, indexed for search; null until the catalog has loaded. */
    val searchIndex: StateFlow<SearchIndex?> = drawer.map { model -> model?.let(::SearchIndex) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Whether search finds app shortcuts too (Settings › Search). */
    val shortcutsInSearch: StateFlow<Boolean> = graph.settings.flow(Prefs.ShortcutsInSearch)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.ShortcutsInSearch.default)

    private val shortcutsWanted = MutableStateFlow(false)

    /**
     * The built-in search or the drawer is about to be searched: the shortcuts get indexed, which they are not before
     * (L10), so a launcher whose search is never used never reads them.
     */
    fun searchShortcutsWanted() {
        shortcutsWanted.value = true
    }

    /**
     * The shortcuts of the apps the drawer shows (not hidden apps, not a paused work profile), indexed for search; null
     * until search is first wanted and while the setting is off. Read off the main thread, and again after the system
     * says an app's shortcuts or the app changed, or the drawer's apps did; the index is kept in between.
     */
    val shortcutIndex: StateFlow<ShortcutSearchIndex?> = combine(shortcutsWanted, shortcutsInSearch) { wanted, on -> wanted && on }
        .distinctUntilChanged()
        .flatMapLatest { active ->
            if (!active) {
                flowOf(null)
            } else {
                combine(drawer.filterNotNull(), graph.searchShortcuts.changes) { model, _ -> model }.mapLatest { model ->
                    withContext(Dispatchers.IO) {
                        val apps = model.all + if (model.workPaused) emptyList() else model.work.orEmpty()
                        ShortcutSearchIndex(graph.searchShortcuts.entries(apps))
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The search layer's query, fed from its field. */
    val layerQuery = MutableStateFlow("")

    /** What the search layer shows: personal and work apps, best first, their shortcuts, and a calculation. */
    val layerResults: StateFlow<SearchResults<AppEntry>> = combine(searchIndex, shortcutIndex, layerQuery) { index, shortcuts, query ->
        if (index == null) SearchResults.empty() else searchApps(query, index.all, LAYER_RESULTS, shortcuts = shortcuts?.all)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchResults.empty())

    /** The drawer field's query (built-in search filters the drawer in place). */
    val drawerQuery = MutableStateFlow("")

    /** The drawer tab the field filters. */
    val drawerTab = MutableStateFlow(DrawerTab.ALL)

    /** The drawer's apps that match [drawerQuery], in its tab, best first, and their shortcuts; empty for a blank query. */
    val drawerResults: StateFlow<SearchResults<AppEntry>> = combine(searchIndex, shortcutIndex, drawerQuery, drawerTab) { index, shortcuts, query, tab ->
        if (index == null) SearchResults.empty() else searchApps(query, index.forTab(tab), scope = tab, shortcuts = shortcuts?.forTab(tab))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SearchResults.empty())

    /** Whether the keyboard comes up on the drawer's field once the drawer has settled open (Settings › Drawer). */
    val drawerKeyboard: StateFlow<Boolean> = graph.settings.flow(Prefs.DrawerKeyboard)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.DrawerKeyboard.default)

    /** Whether the drawer shows its letter bar along the right edge (Settings › Drawer). */
    val drawerLetterBar: StateFlow<Boolean> = graph.settings.flow(Prefs.DrawerLetterBar)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.DrawerLetterBar.default)

    /** What a large folder open full screen shows under it (Settings › Home). */
    val folderBackground: StateFlow<FolderBackgroundChoice> = combine(
        graph.settings.flow(Prefs.FolderBackground),
        graph.settings.flow(Prefs.FolderTint),
        graph.settings.flow(Prefs.FolderTintOpacity),
    ) { background, tint, opacity -> FolderBackgroundChoice(background, tint, opacity) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, FolderBackgroundChoice())

    /** What the drawer has behind its apps (Settings › Drawer › Background, L17). */
    val drawerBackground: StateFlow<DrawerBackground> = graph.settings.flow(Prefs.DrawerBackground)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.DrawerBackground.default)

    /** How home's pages move as they are dragged and settle (Settings › Home › Page transition, L17). */
    val pageTransition: StateFlow<PageTransition> = graph.settings.flow(Prefs.PageTransition)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.PageTransition.default)

    /** Where the drawer's search field sits, top or bottom (Settings › Drawer). */
    val drawerSearchPosition: StateFlow<DrawerSearchPosition> = graph.settings.flow(Prefs.DrawerSearchPosition)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.DrawerSearchPosition.default)

    /**
     * What Enter does for [query], worked out now (not from results that may lag a fast typist): the top hit among
     * every app ([tab] null, the search layer) or the drawer tab's, else a web search.
     */
    fun enterFor(query: String, tab: DrawerTab?): EnterAction<AppEntry>? {
        val index = searchIndex.value ?: return null
        val apps = if (tab == null) index.all else index.forTab(tab)
        return enterAction(searchApps(query, apps, limit = 1), _webSearch.value)
    }

    // Gestures (spec §5.5).

    private val gestureActions: Map<HomeGesture, StateFlow<GestureAction>> = HomeGesture.entries.associateWith { gesture ->
        val own = graph.settings.flow(Prefs.gesture(gesture))
        val action = when (val followed = gesture.follows) {
            null -> own.map { gesture.read(it) }
            // L18: until it is chosen, it does what the gesture it follows does now.
            else -> combine(own, graph.settings.flow(Prefs.gesture(followed))) { stored, theirs ->
                gesture.read(stored, followed.read(theirs))
            }
        }
        action.stateIn(viewModelScope, SharingStarted.Eagerly, gesture.default)
    }

    /** What [gesture] does (Settings › Gestures, L6; L18: the right half's swipe down); its default until the store has answered. */
    fun gestureAction(gesture: HomeGesture): StateFlow<GestureAction> = gestureActions.getValue(gesture)

    // Taken as shown until it has loaded, so the hint can never show twice.
    private val serviceHintShown: StateFlow<Boolean> = graph.settings.flow(Prefs.ServiceHintShown)
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _serviceHint = MutableStateFlow<ServiceNeed?>(null)

    /** The gesture that just needed the accessibility service while it was off: shown once, as an in-tree hint. */
    val serviceHint: StateFlow<ServiceNeed?> = _serviceHint.asStateFlow()

    /**
     * Opens the notifications: the status bar's expand (off after its first failure), else the accessibility
     * service, else the one-time hint, else a message. False when they didn't open.
     */
    fun openNotifications(): Boolean {
        val system = graph.system
        var route = notificationsRoute(system.shadeUsable, system.serviceConnected, serviceHintShown.value)
        if (route == SystemRoute.PLATFORM) {
            if (system.expandShade()) return true
            route = notificationsRoute(platformUsable = false, serviceOn = system.serviceConnected, hintShown = serviceHintShown.value)
        }
        return carryOut(route, ServiceNeed.NOTIFICATIONS, system::openNotificationsWithService)
    }

    /** Locks the screen through the accessibility service, else the one-time hint, else a message. */
    fun lockScreen(): Boolean {
        val system = graph.system
        return carryOut(lockRoute(system.serviceConnected, serviceHintShown.value), ServiceNeed.LOCK, system::lockWithService)
    }

    /** Opens the quick settings as [openNotifications] opens the notifications, with the status bar's settings expand. */
    fun openQuickSettings(): Boolean {
        val system = graph.system
        var route = notificationsRoute(system.quickSettingsUsable, system.serviceConnected, serviceHintShown.value)
        if (route == SystemRoute.PLATFORM) {
            if (system.expandQuickSettings()) return true
            route = notificationsRoute(platformUsable = false, serviceOn = system.serviceConnected, hintShown = serviceHintShown.value)
        }
        return carryOut(route, ServiceNeed.QUICK_SETTINGS, system::openQuickSettingsWithService)
    }

    /** Shows the recent apps as [lockScreen] locks: through the accessibility service only. */
    fun openRecents(): Boolean {
        val system = graph.system
        return carryOut(lockRoute(system.serviceConnected, serviceHintShown.value), ServiceNeed.RECENTS, system::openRecentsWithService)
    }

    private fun carryOut(route: SystemRoute, need: ServiceNeed, withService: () -> Boolean): Boolean = when (route) {
        // The service is on: a refusal is the system's, not a setting to change.
        SystemRoute.SERVICE -> withService().also { if (!it) say(need.failed) }
        SystemRoute.HINT -> {
            _serviceHint.value = need
            false
        }
        SystemRoute.MESSAGE, SystemRoute.PLATFORM -> {
            say(need.message)
            false
        }
    }

    /** The hint was answered (turned on, or not now): it never shows again. */
    fun dismissServiceHint() {
        _serviceHint.value = null
        viewModelScope.launch { if (!graph.settings.set(Prefs.ServiceHintShown, true)) say(R.string.home_save_failed) }
    }

    /** The view model goes: the panel's media thread ends with it. */
    override fun onCleared() {
        panel.close()
    }

    // I4: the home screen lock.

    /**
     * Settings › Home › Lock home screen: while on, nothing on home or in the panel's cards changes the layout. Null
     * until the store has answered (a moment after a cold start); home holds its model back until then.
     */
    val homeLocked: StateFlow<Boolean?> = graph.settings.flow(Prefs.LockHome)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // L1: notification dots.

    /** The icons' dots and the apps' notifications for their menus; [NotificationDots.OFF] while dots are off. */
    val notificationDots: StateFlow<NotificationDots> get() = graph.notifications.dots

    /** Opens notification [key] with [options]; [fallback] runs (on the notifications' thread) when it can't be. */
    fun openNotification(key: String, options: ActivityOptions, fallback: () -> Unit) = graph.notifications.open(key, options, fallback)

    /** Dismisses notification [key]. */
    fun dismissNotification(key: String) = graph.notifications.dismiss(key)

    // L11: the drawer's sort, custom tabs and folders.

    /** The drawer's grids in the chosen sort, with its custom tabs and folders, and the field's search in a custom tab. */
    val drawerGroups: DrawerGroupSources = DrawerGroupSources(graph, viewModelScope, drawer, drawerQuery)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val ZERO_INSETS_GRACE_MS = 300L

        /** The most apps the search layer lists. */
        const val LAYER_RESULTS = 12
    }
}
