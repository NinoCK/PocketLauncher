package io.github.ninock.pocketlauncher.home

import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.apps.WorkToggleResult
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.drawerApps
import io.github.ninock.pocketlauncher.core.drawer.DrawerModel
import io.github.ninock.pocketlauncher.core.drawer.drawerModel
import io.github.ninock.pocketlauncher.core.layout.resolveGeometry
import io.github.ninock.pocketlauncher.icons.IconCache
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.widgets.WidgetController
import kotlinx.coroutines.Dispatchers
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
) {
    val iconSizeDp: Float get() = IconCache.BASE_DP * iconSizePercent / 100f
}

/** A short in-tree message: a string resource and its format arguments. */
data class HomeMessage(val text: Int, val args: List<Any> = emptyList())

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

    /** Hidden apps (flattened AppKeys): out of the drawer, its sections and recents; kept on home. */
    val hiddenApps: StateFlow<Set<String>> = graph.settings.flow(Prefs.HiddenApps)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** null until the catalog has loaded. Hidden apps are left out and label overrides applied (spec §5.2). */
    val drawer: StateFlow<DrawerModel?> = run {
        val labelOrder = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        combine(graph.catalog.state, hiddenApps, appLabels) { state, hidden, labels ->
            if (!state.loaded) {
                null
            } else {
                drawerModel(
                    apps = drawerApps(state.apps, hidden, labels),
                    hasWorkProfile = state.work != null,
                    workPaused = state.work?.paused ?: false,
                    labelOrder = labelOrder,
                )
            }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)
    }

    val recents: StateFlow<List<AppKey>> get() = graph.recents.recents

    val drawerColumns: StateFlow<Int> = graph.settings.flow(Prefs.DrawerColumns)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), Prefs.DrawerColumns.default)

    /** The home settings; null until they have loaded, so nothing is laid out from placeholder values. */
    val look: StateFlow<HomeLook?> = combine(
        graph.settings.flow(Prefs.IconSizePercent),
        graph.settings.flow(Prefs.ShowLabels),
        graph.settings.flow(Prefs.SearchPillVisible),
        graph.settings.flow(Prefs.DefaultPage),
    ) { size, labels, pill, page -> HomeLook(size, labels, pill, page) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What home draws: null until the layout, the grid and the catalog are all known. */
    val home: StateFlow<HomeModel?> = combine(graph.layout.fitted, graph.catalog.state, appLabels) { fitted, catalog, labels ->
        if (fitted == null || !catalog.loaded) null else buildHomeModel(fitted, catalog, labels)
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
        graph::homeCellSize,
    ) { message, args -> say(message, *args) }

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

    // Assumed granted until the first check, so the hint never flashes.
    private val usageAccess = MutableStateFlow(true)

    /** True while usage access is missing and the user has not dismissed or followed the hint. */
    val showUsageHint: StateFlow<Boolean> = combine(usageAccess, graph.settings.flow(Prefs.UsageHintShown)) { access, shown ->
        !access && !shown
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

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
        viewModelScope.launch { graph.widgets.sweepOrphans(graph.layout, setOfNotNull(widgets.pendingWidgetId)) }
        viewModelScope.launch {
            graph.icons.ensureSizeDp(iconSizeDp.first())
            val defaultPage = graph.settings.flow(Prefs.DefaultPage).first()
            val model = home.filterNotNull().first { it.pages.isNotEmpty() }
            val page = model.pages[defaultPage.coerceIn(0, model.pages.lastIndex)]
            graph.icons.warm((page.tiles + model.dock).flatMap { it.iconKeys }.distinct())
            _ready.value = true
        }
    }

    /** The home screen reports the space its grid gets; Auto columns and rows are worked out from it. */
    fun onGridArea(area: GridArea) {
        gridArea.value = area
        // The settings preview resolves Auto from the same measurement (a zero-inset reading is only provisional).
        if (area.insetsKnown) graph.homeArea.value = area
    }

    /** Starts the app; the launch is logged only when the system accepted it. */
    fun launch(key: AppKey, sourceBounds: Rect?, options: Bundle?): Boolean {
        val started = graph.catalog.launch(key, sourceBounds, options)
        if (started) viewModelScope.launch { graph.launchLog.record(key, System.currentTimeMillis()) }
        return started
    }

    fun launchShortcut(packageName: String, shortcutId: String, userSerial: Long, sourceBounds: Rect?, options: Bundle?): Boolean =
        graph.catalog.launchShortcut(packageName, shortcutId, userSerial, sourceBounds, options)

    fun setWorkPaused(paused: Boolean): WorkToggleResult = graph.catalog.setWorkPaused(paused)

    fun openAppInfo(key: AppKey, sourceBounds: Rect?, options: Bundle?): Boolean = graph.catalog.openAppDetails(key, sourceBounds, options)

    fun uninstallIntent(key: AppKey): Intent? = graph.catalog.uninstallIntent(key)

    fun onDrawerOpened() {
        graph.recents.refreshSystem()
        refreshUsageAccess()
    }

    private fun refreshUsageAccess() {
        viewModelScope.launch(Dispatchers.IO) { usageAccess.value = graph.systemUsage.hasAccess() }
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

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val ZERO_INSETS_GRACE_MS = 300L
    }
}
