package io.github.ninock.pocketlauncher.home

import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.drawer.DrawerModel
import io.github.ninock.pocketlauncher.core.drawer.drawerModel
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

class HomeViewModel(private val graph: AppGraph) : ViewModel() {
    /** null until the catalog has loaded. */
    val drawer: StateFlow<DrawerModel?> = run {
        val labelOrder = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        graph.catalog.state
            .map { state ->
                if (!state.loaded) {
                    null
                } else {
                    drawerModel(
                        apps = state.apps,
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

    /** Starts the app; the launch is logged only when the system accepted it. */
    fun launch(key: AppKey, sourceBounds: Rect?, options: Bundle?): Boolean {
        val started = graph.catalog.launch(key, sourceBounds, options)
        if (started) viewModelScope.launch { graph.launchLog.record(key, System.currentTimeMillis()) }
        return started
    }

    /** False when the system refused, for example while this is not the default home app. */
    fun setWorkPaused(paused: Boolean): Boolean = graph.catalog.setWorkPaused(paused)

    // Assumed granted until the first check, so the hint never flashes.
    private val usageAccess = MutableStateFlow(true)

    /** True while usage access is missing and the user has not dismissed or followed the hint. */
    val showUsageHint: StateFlow<Boolean> = combine(usageAccess, graph.settings.flow(Prefs.UsageHintShown)) { access, shown ->
        !access && !shown
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    init {
        // Decided before the first drawer open, so the grid does not jump when the hint appears.
        refreshUsageAccess()
    }

    fun onDrawerOpened() {
        graph.recents.refreshSystem()
        refreshUsageAccess()
    }

    private fun refreshUsageAccess() {
        viewModelScope.launch(Dispatchers.IO) { usageAccess.value = graph.systemUsage.hasAccess() }
    }

    fun dismissUsageHint() {
        viewModelScope.launch { graph.settings.set(Prefs.UsageHintShown, true) }
    }

    fun usageAccessIntent(): Intent = graph.systemUsage.accessSettingsIntent()

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
