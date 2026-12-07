package io.github.ninock.pocketlauncher

import android.app.Application
import android.content.Intent
import android.util.Log
import androidx.datastore.preferences.preferencesDataStore
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.apps.HiddenAppsSession
import io.github.ninock.pocketlauncher.apps.NewApps
import io.github.ninock.pocketlauncher.apps.PackageRemoval
import io.github.ninock.pocketlauncher.apps.SearchShortcuts
import io.github.ninock.pocketlauncher.apps.Shortcuts
import io.github.ninock.pocketlauncher.backup.HomeBackups
import io.github.ninock.pocketlauncher.core.apps.addNewApps
import io.github.ninock.pocketlauncher.core.apps.appsToAddToHome
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.home.homeAllows
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.layout.unlistedPackages
import io.github.ninock.pocketlauncher.core.widgets.CellBounds
import io.github.ninock.pocketlauncher.core.widgets.CellSize
import io.github.ninock.pocketlauncher.core.widgets.cellSizeOf
import io.github.ninock.pocketlauncher.core.widgets.expectedPlacement
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.data.FirstRunLayout
import io.github.ninock.pocketlauncher.data.LayoutRepository
import io.github.ninock.pocketlauncher.data.LayoutSnapshots
import io.github.ninock.pocketlauncher.data.RoomLayoutStore
import io.github.ninock.pocketlauncher.drawer.DrawerGroupsStore
import io.github.ninock.pocketlauncher.home.GridArea
import io.github.ninock.pocketlauncher.home.HomeEditor
import io.github.ninock.pocketlauncher.home.PageSidePadding
import io.github.ninock.pocketlauncher.icons.IconCache
import io.github.ninock.pocketlauncher.icons.IconPacks
import io.github.ninock.pocketlauncher.icons.IconSettings
import io.github.ninock.pocketlauncher.notifications.NotificationStore
import io.github.ninock.pocketlauncher.onboarding.OnboardingStepStore
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsMigrations
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import io.github.ninock.pocketlauncher.search.LauncherStateSharing
import io.github.ninock.pocketlauncher.search.PocketSearch
import io.github.ninock.pocketlauncher.system.SystemActions
import io.github.ninock.pocketlauncher.ui.theme.ThemeSettings
import io.github.ninock.pocketlauncher.usage.DrawerRanks
import io.github.ninock.pocketlauncher.usage.LaunchLog
import io.github.ninock.pocketlauncher.usage.RecentsRepository
import io.github.ninock.pocketlauncher.usage.SystemUsage
import io.github.ninock.pocketlauncher.glance.GlanceRenderer
import io.github.ninock.pocketlauncher.weather.DeviceLocation
import io.github.ninock.pocketlauncher.weather.OpenMeteoHttp
import io.github.ninock.pocketlauncher.weather.WeatherRepository
import io.github.ninock.pocketlauncher.widgets.WidgetHost
import io.github.ninock.pocketlauncher.widgets.WidgetTarget
import io.github.ninock.pocketlauncher.widgets.homeSpot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private val Application.settingsDataStore by preferencesDataStore("settings", produceMigrations = { SettingsMigrations.all })
private val Application.usageDataStore by preferencesDataStore("usage")

/** Hand-wired singletons shared by the launcher UI. */
class AppGraph(val app: Application) {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val catalog: AppCatalog by lazy {
        AppCatalog(app, scope).also { catalog ->
            // An item goes only when its app is confirmed uninstalled for that profile (spec §6.4). While the layout
            // is read-only, removals are queued and applied once it is writable.
            scope.launch {
                catalog.packageRemovals.collect { removal -> removeUninstalled(removal.packageName, removal.userSerial) }
            }
            scope.launch { reconcileUninstalled(catalog) }
            scope.launch { watchNewApps(catalog) }
            scope.launch { drawerGroups.reconcileUninstalled(catalog) }
        }
    }
    private val iconsHolder = lazy {
        // The shape and themed icons, and the theme their colours come from (spec §5.6); L4: the icon pack and the
        // apps' custom icons.
        val iconSettings = combine(
            settings.flow(Prefs.IconShape),
            settings.flow(Prefs.ThemedIcons),
            theme.filterNotNull(),
            iconPacks.chosen(settings, catalog.packageChanges),
            settings.flow(Prefs.AppIcons),
            ::IconSettings,
        )
        IconCache(app, catalog, scope, iconSettings, iconPacks).also { cache ->
            scope.launch { catalog.packageChanges.collect { cache.evict(it) } }
        }
    }
    val icons: IconCache by iconsHolder

    /** L4: the installed icon packs, and what the icon cache and the icon picker read from them. */
    val iconPacks: IconPacks by lazy { IconPacks(app) }
    val settings: SettingsStore by lazy { SettingsStore(app.settingsDataStore) }

    /** The first-run flow's step, the one place home's layer and the setup screen both read and write. */
    val onboarding: OnboardingStepStore by lazy { OnboardingStepStore(settings, scope) }

    /**
     * The configuration changed (density, night mode, the language, the wallpaper's colours): icons are rendered again
     * when their style changes. The language's app labels are rescanned by the catalog itself.
     */
    fun onConfigurationChanged() {
        if (iconsHolder.isInitialized()) icons.refreshStyle()
        glance.refreshAsync()
    }

    /** The theme settings, shared by every window and followed live; null until they have loaded. */
    val theme: StateFlow<ThemeSettings?> by lazy {
        combine(settings.flow(Prefs.ThemeMode), settings.flow(Prefs.AccentColor), settings.flow(Prefs.AppFont), ::ThemeSettings)
            .stateIn(scope, SharingStarted.Eagerly, null)
    }

    /**
     * The space home last measured for its grid, kept so the settings screen's preview resolves Auto columns and rows
     * exactly as home does. Null until home has measured itself in this process.
     */
    val homeArea = MutableStateFlow<GridArea?>(null)
    val launchLog: LaunchLog by lazy { LaunchLog(app.usageDataStore) }

    /** L9: the packages seen, and the new apps not opened yet (the drawer's "new" mark). */
    val newApps: NewApps by lazy { NewApps(app.usageDataStore, catalog) }
    val systemUsage: SystemUsage by lazy { SystemUsage(app) }
    val recents: RecentsRepository by lazy {
        RecentsRepository(catalog, launchLog, systemUsage, settings, scope) {
            setOf(app.packageName) + packagesResolving(PocketSearch.ACTION_SEARCH)
        }
    }

    /** L11: the drawer's custom tabs and folders. */
    val drawerGroups: DrawerGroupsStore by lazy { DrawerGroupsStore(settings) }

    /** L11: what the drawer's Most used and Recently installed sorts go by. */
    val drawerRanks: DrawerRanks by lazy { DrawerRanks(catalog, launchLog, systemUsage, scope, app.packageName) }

    /** The home layout and its single writer. */
    val layout: LayoutRepository by lazy {
        LayoutRepository(RoomLayoutStore(app), LayoutSnapshots({ File(app.filesDir, "layout-snapshots") }), scope)
    }

    /** The notification shade and the screen lock, for home's gestures (spec §5.5). */
    val system: SystemActions by lazy { SystemActions(app) }

    /** App shortcuts: the long-press menu's list, and the launcher's pinned shortcuts. */
    val shortcuts: Shortcuts by lazy { Shortcuts(app) }

    /** The app shortcuts the built-in search finds (L10). */
    val searchShortcuts: SearchShortcuts by lazy { SearchShortcuts(app, shortcuts) }

    /** Every change home makes to the layout, hidden apps and labels (pins and widget ids kept in step). */
    val editor: HomeEditor by lazy { HomeEditor(layout, shortcuts, settings, widgets = widgets) }

    /** The one widget host, its views and the widgets' system calls, shared by home and the panel (spec §6.6). */
    val widgets: WidgetHost by lazy {
        WidgetHost(app, catalog, scope, ::homeCellSize, { layout.geometry.value?.grid }, ::expectedWidgetPlacement)
    }

    /**
     * Where a new widget of [span] added at [target] is expected to land on home now, as placing it would put it (into
     * a stack: where the stack stands, at its span); null for a panel card, or before home shows its layout. For the
     * size its bind carries.
     */
    private fun expectedWidgetPlacement(target: WidgetTarget, span: Span): CellBounds? {
        if (target is WidgetTarget.Stack) return layout.fitted.value?.layout?.item(target.itemId)?.let { CellBounds(it.cell, it.span) }
        val spot = target.homeSpot() ?: return null
        val fitted = layout.fitted.value ?: return null
        return expectedPlacement(fitted.layout, span, null, spot, fitted.grid)
    }

    /** The size of one home cell now, in dp, from home's measured grid area; null until home has measured itself. */
    fun homeCellSize(): CellSize? {
        val area = homeArea.value ?: return null
        val grid = layout.geometry.value?.grid ?: return null
        return cellSizeOf(area.widthDp, area.heightDp, PageSidePadding.value, grid)
    }

    /**
     * The id of the home page showing now (settled), kept so a pin request lands on it. Null until home has shown a
     * page in this process.
     */
    val currentPageId = MutableStateFlow<String?>(null)

    /** Builds the first-run layout; also what a "reset home layout" rebuilds. */
    val firstRun: FirstRunLayout by lazy { FirstRunLayout(app, catalog, layout) }

    /** L2: backing up home, the panel's cards and the settings to a file the user picks, and restoring them. */
    val backups: HomeBackups by lazy { HomeBackups(app, layout, editor, settings, catalog) }

    /**
     * I1: the search bar's weather, Open-Meteo's forecast kept on disk; the launcher's only network use. Made on first
     * use, which is on the main thread (the chip, the settings' city search), so its folder is only resolved later, on
     * IO: `filesDir` touches the disk.
     */
    val weather: WeatherRepository by lazy {
        WeatherRepository(settings, { File(app.filesDir, "weather") }, OpenMeteoHttp(), DeviceLocation(app))
    }

    /** L8: the At a glance widget's drawing and what keeps it current; idle while no such widget is placed. */
    val glance: GlanceRenderer by lazy { GlanceRenderer(this) }

    /**
     * L1: the notifications behind the icons' dots and the apps' menus, in memory only, fed by the notification
     * listener while dots are on. A notification's profile maps to the serial the launcher shows it under, so a work
     * app's notifications dot the work app; private space's are never kept.
     */
    val notifications: NotificationStore by lazy {
        NotificationStore(app, settings.flow(Prefs.NotificationDots), { user -> catalog.shownSerialOf(user) }, scope)
    }

    /**
     * L15: whether locked hidden apps are unlocked now. Made with the graph, in the app's onCreate before any activity
     * starts, so it sees every PocketLauncher window come and go.
     */
    val hiddenAppsSession: HiddenAppsSession = HiddenAppsSession(app)

    /** L5: the hidden apps, labels and shortcuts shared with PocketSearch, for its provider and shortcut trampoline. */
    val launcherState: LauncherStateSharing by lazy { LauncherStateSharing(app, settings, catalog, scope) }

    private val seeding = AtomicBoolean(false)

    /** Stores the first-run layout once the home grid is known, if the layout is empty. Safe to call repeatedly. */
    fun seedLayoutIfEmpty() {
        if (seeding.compareAndSet(false, true)) scope.launch { firstRun.seedIfEmpty() }
    }

    /**
     * Startup reconciliation (spec §6.4): uninstalls missed while the process was dead. Once the catalog has loaded,
     * each placed item whose package the scan didn't list is checked for its own profile (running and unlocked
     * profiles only); only a confirmed uninstall removes it. Archived, suspended and paused apps stay, greyed.
     */
    private suspend fun reconcileUninstalled(catalog: AppCatalog) {
        val apps = catalog.state.first { it.loaded }.apps
        val stored = layout.awaitLoaded()
        val listed = apps.mapTo(HashSet()) { PackageUser(it.key.packageName, it.key.userSerial) }
        val candidates = unlistedPackages(stored, listed).map { PackageRemoval(it.packageName, it.userSerial) }
        if (candidates.isEmpty()) return
        val gone = withContext(Dispatchers.IO) { catalog.confirmUninstalled(candidates) }
        for (removal in gone) {
            Log.i("AppGraph", "Removing items of ${removal.packageName}, uninstalled while the launcher was not running")
            removeUninstalled(removal.packageName, removal.userSerial)
        }
    }

    /**
     * L9: once the catalog has loaded, forgets the packages that were uninstalled while the launcher was not running
     * (confirmed, as [reconcileUninstalled] does: a disabled or paused app is not gone), then follows the catalog: each
     * listing is compared with what was seen, and the apps installed since are put on home when Settings › Home › Add
     * new apps to home is on and home isn't locked. The comparison is stored either way, so an app installed while
     * the setting was off is never added later; nor is one whose icon the user removed. Hidden apps, and apps already
     * on home, are left out; nothing is added while home is empty (the first-run layout is still to come).
     */
    private suspend fun watchNewApps(catalog: AppCatalog) {
        val first = catalog.state.first { it.loaded }.apps
        val listed = first.mapTo(HashSet()) { PackageUser(it.key.packageName, it.key.userSerial) }
        val gone = newApps.unlisted(listed).map { PackageRemoval(it.packageName, it.userSerial) }
        if (gone.isNotEmpty()) {
            withContext(Dispatchers.IO) { catalog.confirmUninstalled(gone) }.forEach { newApps.forget(PackageUser(it.packageName, it.userSerial)) }
        }
        catalog.state.filter { it.loaded }.collect { state ->
            val scan = newApps.compare(state.apps) ?: return@collect
            if (scan.arrivals.isEmpty() || !settings.flow(Prefs.AddNewAppsToHome).first()) return@collect
            if (!homeAllows(HomeAction.ADD_TO_HOME, locked = settings.flow(Prefs.LockHome).first())) return@collect
            val hidden = settings.flow(Prefs.HiddenApps).first()
            val page = settings.flow(Prefs.DefaultPage).first()
            editor.edit { layout, geometry ->
                addNewApps(layout, appsToAddToHome(scan.arrivals, hidden, layout), page, geometry.grid) { UUID.randomUUID().toString() }
            }
        }
    }

    /**
     * Removes an uninstalled package's items (a system edit), and frees the ids of its widgets that went with them; its
     * apps leave the drawer's tabs and folders too (L11).
     */
    private suspend fun removeUninstalled(packageName: String, userSerial: Long) {
        newApps.forget(PackageUser(packageName, userSerial))
        drawerGroups.removeUninstalled(packageName, userSerial)
        val result = layout.removeUninstalled(packageName, userSerial)
        if (result is EditResult.Saved) editor.releaseWidgets(result.before, result.layout)
    }

    /** Packages with an activity for [action]; empty if the query fails, so callers keep at least the own package. */
    private fun packagesResolving(action: String): Set<String> = try {
        app.packageManager.queryIntentActivities(Intent(action), 0)
            .mapTo(HashSet()) { it.activityInfo.packageName }
    } catch (e: Exception) {
        Log.w("Recents", "Package query failed", e)
        emptySet()
    }
}
