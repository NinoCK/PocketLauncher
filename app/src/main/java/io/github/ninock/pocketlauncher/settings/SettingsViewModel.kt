package io.github.ninock.pocketlauncher.settings

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.HomeGeometry
import io.github.ninock.pocketlauncher.core.layout.fit
import io.github.ninock.pocketlauncher.core.layout.resolveGeometry
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarPosition
import io.github.ninock.pocketlauncher.home.GridArea
import io.github.ninock.pocketlauncher.home.HomeLook
import io.github.ninock.pocketlauncher.home.HomeModel
import io.github.ninock.pocketlauncher.home.buildHomeModel
import io.github.ninock.pocketlauncher.prefs.IntSetting
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.Setting
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import io.github.ninock.pocketlauncher.prefs.StringSetSetting
import io.github.ninock.pocketlauncher.prefs.StringSetting
import io.github.ninock.pocketlauncher.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The wallpaper's colours, for the preview's backdrop: a top and bottom colour, and whether dark text suits it. */
@Immutable
data class WallpaperBackdrop(val top: Int, val bottom: Int, val darkText: Boolean)

/**
 * The settings screen's state. Settings are read and written through [store]; slider drags are kept as [drafts]
 * (shown and previewed, stored on release). The home preview is the stored layout fitted to the drafted grid, exactly
 * as home would fit it: nothing is written to the layout from here, so changing the grid back restores it.
 */
class SettingsViewModel(private val graph: AppGraph) : ViewModel() {
    val store: SettingsStore get() = graph.settings

    private val _drafts = MutableStateFlow<Map<String, Int>>(emptyMap())

    /** Values of sliders being dragged, by setting key: shown and previewed, but not stored yet. */
    val drafts: StateFlow<Map<String, Int>> = _drafts.asStateFlow()

    /** Stores [value]; a failed write (a full disk, say) is reported on the screen, never thrown. */
    fun <T> set(setting: Setting<T>, value: T) {
        viewModelScope.launch { if (!store.set(setting, value)) say(R.string.settings_save_failed) }
    }

    /** Stores a change to a string-set setting (hidden apps, say), read and written in one transaction. */
    fun update(setting: StringSetSetting, change: (Set<String>) -> Set<String>) {
        viewModelScope.launch { if (!store.update(setting, change)) say(R.string.settings_save_failed) }
    }

    /** I1: stores a change to a string setting (the search bar's items), read and written in one transaction. */
    fun update(setting: StringSetting, change: (String) -> String) {
        viewModelScope.launch { if (!store.update(setting, change)) say(R.string.settings_save_failed) }
    }

    /** Shows [value] for [setting] (and in the preview) without storing it. */
    fun draft(setting: IntSetting, value: Int) {
        val clean = setting.sanitize(value)
        _drafts.update { if (it[setting.key] == clean) it else it + (setting.key to clean) }
    }

    /**
     * Stores the drafted value of [setting] (the slider was released). The draft stays until the store reports the
     * value, so the slider and preview never flick back to the old one in between.
     */
    fun commit(setting: IntSetting) {
        val value = _drafts.value[setting.key] ?: return
        viewModelScope.launch {
            if (store.set(setting, value)) {
                withTimeoutOrNull(COMMIT_WAIT_MS) { store.flow(setting).first { it == value } }
            } else {
                // Nothing was stored: the draft goes, so the slider shows the stored value again.
                say(R.string.settings_save_failed)
            }
            _drafts.update { if (it[setting.key] == value) it - setting.key else it }
        }
    }

    /** [setting] as shown: the draft while dragging, else the stored value. */
    private fun live(setting: IntSetting): Flow<Int> =
        combine(store.flow(setting), drafts) { stored, drafts -> drafts[setting.key] ?: stored }.distinctUntilChanged()

    private val windowArea = MutableStateFlow<GridArea?>(null)

    /** This window's estimate of home's grid area, used until home itself has measured (see [area]). */
    fun onWindowArea(area: GridArea) {
        windowArea.value = area
    }

    /** The space home's grid gets, as home measured it; this window's estimate when home hasn't measured yet. */
    val area: StateFlow<GridArea?> = combine(graph.homeArea, windowArea) { home, own -> home ?: own }
        .stateIn(viewModelScope, SharingStarted.Eagerly, graph.homeArea.value)

    /** The grid and dock the preview shows: the settings with any drag applied, Auto resolved as home resolves it. */
    val previewGeometry: StateFlow<HomeGeometry?> = combine(
        area,
        live(Prefs.HomeColumns),
        live(Prefs.HomeRows),
        live(Prefs.DockSlots),
    ) { area, columns, rows, dock -> area?.let { resolveGeometry(columns, rows, dock, it.widthDp, it.heightDp) } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** How the preview's tiles look, with a dragged icon or label size applied. */
    val previewLook: StateFlow<HomeLook?> = combine(
        live(Prefs.IconSizePercent),
        store.flow(Prefs.ShowLabels),
        store.flow(Prefs.SearchPillVisible),
        store.flow(Prefs.DefaultPage),
        live(Prefs.LabelSizePercent),
    ) { size, labels, pill, page, labelSize -> HomeLook(size, labels, pill, page, labelSize) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** I1: where the preview draws the search bar, as set. */
    val previewBarPosition: StateFlow<SearchBarPosition> = store.flow(Prefs.SearchBarPosition)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Prefs.SearchBarPosition.default)

    /** The stored layout fitted to [previewGeometry], built off the main thread; null until everything is known. */
    val previewModel: StateFlow<HomeModel?> = combine(
        graph.layout.layout.filterNotNull(),
        graph.catalog.state,
        previewGeometry.filterNotNull(),
    ) { layout, catalog, geometry -> if (catalog.loaded) buildHomeModel(fit(layout, geometry), catalog) else null }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /**
     * The app whose icon the shape picker draws in every shape: the first app in the dock (the icon the user sees
     * most), else the first app the catalog lists; null until the catalog has loaded.
     */
    val sampleApp: StateFlow<AppKey?> = combine(graph.layout.layout, graph.catalog.state) { layout, catalog ->
        if (!catalog.loaded) return@combine null
        val listed = catalog.apps.filter { !it.suspended && !it.archived }.map { it.key }.toSet()
        val dock = layout?.items.orEmpty()
            .filter { it.kind == ItemKind.APP && it.container is Container.Dock }
            .sortedBy { it.cell.x }
            .mapNotNull { it.target.appKey }
        dock.firstOrNull { it in listed } ?: catalog.apps.firstOrNull { it.key in listed }?.key
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Home's pages after the (drafted) grid change, for the default-page choice. At least 1. */
    val pageCount: StateFlow<Int> = previewModel.map { it?.pages?.size ?: 1 }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), 1)

    private val _backdrop = MutableStateFlow<WallpaperBackdrop?>(null)

    /** The wallpaper's colours for the preview; null for a wallpaper without colours (the theme's are used). */
    val backdrop: StateFlow<WallpaperBackdrop?> = _backdrop.asStateFlow()

    /**
     * Re-reads the wallpaper's colours, which can change while the screen is away. Rows re-check their own state on
     * resume through `rememberResumedCheck` and [ResumedCheck].
     */
    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) { _backdrop.value = readBackdrop() }
    }

    fun usageAccessIntent(): Intent = graph.systemUsage.accessSettingsIntent()

    private val _pending = MutableStateFlow<SettingsTarget?>(null)

    /**
     * An action waiting for the user to confirm it (a [SettingsTarget.Run]), or an explanation waiting to be read (a
     * [SettingsTarget.Explain]); kept here so the dialog survives a rotation.
     */
    val pending: StateFlow<SettingsTarget?> = _pending.asStateFlow()

    private val _running = MutableStateFlow(false)

    /** True while a confirmed action runs. */
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 4)

    /** Messages (string resources) for the screen to show, such as the outcome of an action. */
    val messages: SharedFlow<Int> = _messages.asSharedFlow()

    /** Asks the user to confirm [target]. */
    fun ask(target: SettingsTarget.Run) {
        if (!_running.value) _pending.value = target
    }

    /** Shows [target]'s explanation. */
    fun explain(target: SettingsTarget.Explain) {
        if (!_running.value) _pending.value = target
    }

    fun dismissPending() {
        if (!_running.value) _pending.value = null
    }

    /** Runs the confirmed action in the view model's scope, so a rotation can't cut it short, then reports it. */
    fun confirmPending() {
        val target = _pending.value as? SettingsTarget.Run ?: return
        if (_running.value) return
        _running.value = true
        viewModelScope.launch {
            val message = try {
                target.action(this@SettingsViewModel)
            } finally {
                _running.value = false
                _pending.value = null
            }
            _messages.emit(message)
        }
    }

    /** Shows [message] (a string resource) on the screen. */
    fun say(message: Int) {
        _messages.tryEmit(message)
    }

    /**
     * Snapshots the layout, then replaces it with a freshly built first-run layout on home's grid, and points the
     * default page back at the first page. False, with nothing changed, when the snapshot or the write fails.
     */
    suspend fun resetHomeLayout(): Boolean {
        val geometry = graph.layout.geometry.value ?: previewGeometry.value ?: return false
        return try {
            // Through the home editor, so the shortcuts that leave home are unpinned too.
            resetToFirstPage(store) { graph.editor.reset(graph.firstRun.build(geometry)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Reset failed", e)
            false
        }
    }

    /** Blocking binder call: IO only. */
    private fun readBackdrop(): WallpaperBackdrop? = try {
        val colors = graph.app.getSystemService(WallpaperManager::class.java)?.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        colors?.let { backdropOf(it) }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Wallpaper colours unavailable", e)
        null
    }

    private fun backdropOf(colors: WallpaperColors): WallpaperBackdrop {
        val primary = colors.primaryColor.toArgb()
        val secondary = (colors.secondaryColor ?: colors.primaryColor).toArgb()
        val darkText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        } else {
            colors.primaryColor.luminance() > DARK_TEXT_LUMINANCE
        }
        return WallpaperBackdrop(top = primary, bottom = secondary, darkText = darkText)
    }

    private companion object {
        const val TAG = "Settings"
        const val STOP_TIMEOUT_MS = 5_000L
        const val COMMIT_WAIT_MS = 2_000L
        const val DARK_TEXT_LUMINANCE = 0.5f
    }
}

/**
 * Runs [reset] (the layout's reset, which snapshots first and may refuse); once it is done, the default page goes back
 * to the first page, since the old one pointed at pages that are gone. A refused reset changes nothing. Returns
 * whether the layout was reset.
 */
internal suspend fun resetToFirstPage(store: SettingsStore, reset: suspend () -> Boolean): Boolean {
    if (!reset()) return false
    if (!store.set(Prefs.DefaultPage, 0)) Log.w("Settings", "The layout was reset but the default page couldn't be stored")
    return true
}

/** The settings screen's view model, for rows whose texts or options depend on state. */
val LocalSettingsViewModel = staticCompositionLocalOf<SettingsViewModel> { error("No SettingsViewModel provided") }
