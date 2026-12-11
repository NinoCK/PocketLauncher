package io.github.ninock.pocketlauncher.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.BuildConfig
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.drawer.DrawerSearchPosition
import io.github.ninock.pocketlauncher.core.drawer.DrawerSort
import io.github.ninock.pocketlauncher.core.drawer.TopRowMode
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.HomeGesture
import io.github.ninock.pocketlauncher.core.gestures.ServiceUse
import io.github.ninock.pocketlauncher.core.home.FolderBackground
import io.github.ninock.pocketlauncher.core.icons.ThemedIconMode
import io.github.ninock.pocketlauncher.core.layout.GridLimits
import io.github.ninock.pocketlauncher.core.look.AppFont
import io.github.ninock.pocketlauncher.core.look.DrawerBackground
import io.github.ninock.pocketlauncher.core.look.PageTransition
import io.github.ninock.pocketlauncher.core.news.FeedContract
import io.github.ninock.pocketlauncher.core.notifications.DotMode
import io.github.ninock.pocketlauncher.core.panel.FeedStatus
import io.github.ninock.pocketlauncher.core.panel.GoogleCheck
import io.github.ninock.pocketlauncher.core.panel.GoogleFeedStatus
import io.github.ninock.pocketlauncher.core.panel.GoogleRoute
import io.github.ninock.pocketlauncher.core.panel.ModeBlock
import io.github.ninock.pocketlauncher.core.panel.PanelMode
import io.github.ninock.pocketlauncher.core.panel.panelModeChoices
import io.github.ninock.pocketlauncher.feed.GoogleFeedClient
import io.github.ninock.pocketlauncher.news.FeedCheck
import io.github.ninock.pocketlauncher.news.PocketNews
import io.github.ninock.pocketlauncher.core.settings.IntScale
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarPosition
import io.github.ninock.pocketlauncher.core.weather.TemperatureChoice
import io.github.ninock.pocketlauncher.core.weather.TemperatureUnit
import io.github.ninock.pocketlauncher.home.searchbar.regionTemperatureUnit
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SearchProvider
import io.github.ninock.pocketlauncher.prefs.ThemeMode
import io.github.ninock.pocketlauncher.search.PocketSearch
import io.github.ninock.pocketlauncher.system.PocketNotificationListener
import io.github.ninock.pocketlauncher.system.SystemActions
import kotlinx.coroutines.flow.first

/**
 * Every settings section, row and page, declared once (spec §5.7). The root list, each section's screen, the search
 * and `Action.OpenSettings(section)` all read from here:
 * - a new setting is a `Prefs` entry plus one row entry in its section's groups;
 * - a section appears on the root as soon as it has an available row (every section has rows now);
 * - a sub-screen is a [PageSpec] in [pages] plus a [NavRow] pointing at it.
 */
object SettingsCatalog {
    /** Whether the launcher's accessibility service is on (null until the first check); checked on every resume. */
    private val serviceOn = ResumedCheck<Boolean?>(null) { graph -> graph.system.serviceEnabled() }

    /**
     * Whether the status bar's own expand can still open the notifications in this process: it turns itself off
     * after its first failure, and swipe down then needs the accessibility service.
     */
    private val shadeWorks = ResumedCheck(true) { graph -> graph.system.shadeUsable }

    /** L6: the same for the quick settings, with the status bar's settings expand. */
    private val quickSettingsWork = ResumedCheck(true) { graph -> graph.system.quickSettingsUsable }

    /**
     * PocketNews as Settings › Panel shows it (null until the first check): one check per resume for both its rows,
     * and only while they are composed (the Panel section, or anywhere else its rows show), so the other settings
     * screens never call into PocketNews. Presence first (no provider call), then `info` only when PocketNews is there
     * and lets the launcher in.
     */
    private val pocketNews = ResumedCheck<FeedCheck?>(null) { graph -> PocketNews.check(graph.app) }

    /**
     * L19: whether Google's Discover panel can be had (the Google app's overlay service, and a debug build or a signed
     * PocketLauncher Feed), for Settings › Panel; package-manager lookups only, once per resume while its rows show.
     */
    private val google = ResumedCheck<GoogleCheck?>(null) { graph -> GoogleFeedClient.check(graph.app) }

    /** L4: whether the chosen icon pack can style the apps it has no icon for; false with System icons. */
    private val packStyles = ResumedCheck(false) { graph -> graph.iconPacks.stylesUnthemed(graph.settings.flow(Prefs.IconPack).first()) }

    private val accessibilitySettings = SettingsTarget.External { _, _ -> SystemActions.accessibilitySettingsIntent() }

    /** What an action that needs the service is told, when it is chosen while the service is off; going on opens its settings. */
    private val explainService = SettingsTarget.Explain(
        Confirmation(R.string.settings_service_explain_title, R.string.settings_service_explain_text, R.string.settings_service_explain_confirm),
        accessibilitySettings,
    )

    /**
     * L1: whether the launcher has notification access, which notification dots need (null until the first check);
     * watched by the dots' row only, so other screens never ask.
     */
    private val notificationAccess = ResumedCheck<Boolean?>(null) { graph -> PocketNotificationListener.accessGranted(graph.app) }

    /** L1: what notification dots need, shown when they are turned on without access; going on opens its settings. */
    private val explainNotificationAccess = SettingsTarget.Explain(
        Confirmation(R.string.settings_dots_explain_title, R.string.settings_dots_explain_text, R.string.settings_dots_explain_confirm),
        SettingsTarget.External { _, _ -> PocketNotificationListener.settingsIntent() },
    )

    private val home = SectionSpec(
        section = SettingsSection.HOME,
        title = R.string.settings_section_home,
        summary = R.string.settings_section_home_summary,
        header = { HomePreviewHeader() },
        groups = listOf(
            RowGroup(
                R.string.settings_group_grid,
                listOf(
                    SliderRow(
                        id = "home_columns",
                        title = R.string.settings_home_columns,
                        summary = R.string.settings_home_columns_summary,
                        setting = Prefs.HomeColumns,
                        scale = IntScale(GridLimits.COLUMNS, auto = Prefs.HomeColumns.auto),
                        valueLabel = { gridValueLabel(it) { geometry -> geometry.grid.columns } },
                        resolved = { resolvedGrid { geometry -> geometry.grid.columns } },
                    ),
                    SliderRow(
                        id = "home_rows",
                        title = R.string.settings_home_rows,
                        summary = R.string.settings_home_rows_summary,
                        setting = Prefs.HomeRows,
                        scale = IntScale(GridLimits.ROWS, auto = Prefs.HomeRows.auto),
                        valueLabel = { gridValueLabel(it) { geometry -> geometry.grid.rows } },
                        resolved = { resolvedGrid { geometry -> geometry.grid.rows } },
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_icons,
                listOf(
                    SliderRow(
                        id = "icon_size",
                        title = R.string.settings_icon_size,
                        summary = R.string.settings_icon_size_summary,
                        setting = Prefs.IconSizePercent,
                        scale = IntScale(Prefs.IconSizePercent.range, step = 5),
                        valueLabel = { stringResource(R.string.settings_value_percent, it) },
                    ),
                    SwitchRow(
                        id = "show_labels",
                        title = R.string.settings_show_labels,
                        summary = R.string.settings_show_labels_summary,
                        setting = Prefs.ShowLabels,
                    ),
                    SliderRow(
                        id = "label_size",
                        title = R.string.settings_label_size,
                        summary = R.string.settings_label_size_summary,
                        setting = Prefs.LabelSizePercent,
                        scale = IntScale(Prefs.LabelSizePercent.range, step = 5),
                        valueLabel = { stringResource(R.string.settings_value_percent, it) },
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_layout,
                listOf(
                    // The search bar's switch is in Settings › Search bar (I1), with its position and items.
                    ChoiceRow(
                        id = "default_page",
                        title = R.string.settings_default_page,
                        summary = R.string.settings_default_page_summary,
                        setting = Prefs.DefaultPage,
                        options = { pageOptions() },
                        // Home clamps the default page to the pages that exist; show the page it really uses.
                        shownAs = { page, options -> page.coerceIn(0, (options.size - 1).coerceAtLeast(0)) },
                    ),
                    // L17: how pages move as they are swiped.
                    ChoiceRow(
                        id = "page_transition",
                        title = R.string.settings_page_transition,
                        summary = R.string.settings_page_transition_summary,
                        setting = Prefs.PageTransition,
                        options = {
                            listOf(
                                ChoiceOption(
                                    PageTransition.SLIDE,
                                    stringResource(R.string.settings_page_transition_slide),
                                    stringResource(R.string.settings_page_transition_slide_summary),
                                ),
                                ChoiceOption(
                                    PageTransition.FADE,
                                    stringResource(R.string.settings_page_transition_fade),
                                    stringResource(R.string.settings_page_transition_fade_summary),
                                ),
                                ChoiceOption(
                                    PageTransition.DEPTH,
                                    stringResource(R.string.settings_page_transition_depth),
                                    stringResource(R.string.settings_page_transition_depth_summary),
                                ),
                                ChoiceOption(
                                    PageTransition.CUBE,
                                    stringResource(R.string.settings_page_transition_cube),
                                    stringResource(R.string.settings_page_transition_cube_summary),
                                ),
                                ChoiceOption(
                                    PageTransition.STACK,
                                    stringResource(R.string.settings_page_transition_stack),
                                    stringResource(R.string.settings_page_transition_stack_summary),
                                ),
                            )
                        },
                    ),
                    // I4: nothing changes the layout by accident while it is on.
                    SwitchRow(
                        id = "lock_home",
                        title = R.string.settings_lock_home,
                        summary = R.string.settings_lock_home_summary,
                        setting = Prefs.LockHome,
                    ),
                    // L9: a new app's icon goes on the default page, or the next with room.
                    SwitchRow(
                        id = "add_new_apps",
                        title = R.string.settings_add_new_apps,
                        summary = R.string.settings_add_new_apps_summary,
                        setting = Prefs.AddNewAppsToHome,
                    ),
                ),
            ),
            // K3: what a large folder open full screen shows under it, and the colour's colour and opacity.
            RowGroup(
                R.string.settings_group_folders,
                listOf(
                    ChoiceRow(
                        id = "folder_background",
                        title = R.string.settings_folder_background,
                        summary = R.string.settings_folder_background_summary,
                        setting = Prefs.FolderBackground,
                        options = {
                            listOf(
                                ChoiceOption(
                                    FolderBackground.BLUR,
                                    stringResource(R.string.settings_folder_background_blur),
                                    stringResource(R.string.settings_folder_background_blur_summary),
                                ),
                                ChoiceOption(
                                    FolderBackground.NONE,
                                    stringResource(R.string.settings_folder_background_none),
                                    stringResource(R.string.settings_folder_background_none_summary),
                                ),
                                ChoiceOption(
                                    FolderBackground.COLOR,
                                    stringResource(R.string.settings_folder_background_color),
                                    stringResource(R.string.settings_folder_background_color_summary),
                                ),
                            )
                        },
                    ),
                    CustomRow(
                        id = "folder_tint",
                        title = R.string.settings_folder_tint,
                        summary = R.string.settings_folder_tint_summary,
                        cells = { folderTintCells() },
                        edits = listOf(Prefs.FolderTint, Prefs.FolderTintOpacity),
                    ),
                ),
            ),
            RowGroup(
                null,
                listOf(
                    NavRow(
                        id = "reset_layout",
                        title = R.string.settings_reset_layout,
                        summary = R.string.settings_reset_layout_summary,
                        target = SettingsTarget.Run(
                            Confirmation(R.string.settings_reset_title, R.string.settings_reset_text, R.string.settings_reset_confirm),
                        ) { vm -> if (vm.resetHomeLayout()) R.string.settings_reset_done else R.string.settings_reset_failed },
                    ),
                    // L3: import from another launcher.
                    NavRow(
                        id = "import_layout",
                        title = R.string.settings_import_layout,
                        summary = R.string.settings_import_layout_summary,
                        target = SettingsTarget.Page(IMPORT_LAYOUT_PAGE),
                    ),
                ),
            ),
        ),
    )

    private val dock = SectionSpec(
        section = SettingsSection.DOCK,
        title = R.string.settings_section_dock,
        summary = R.string.settings_section_dock_summary,
        header = { HomePreviewHeader() },
        groups = listOf(
            RowGroup(
                null,
                listOf(
                    SliderRow(
                        id = "dock_slots",
                        title = R.string.settings_dock_slots,
                        summary = R.string.settings_dock_slots_summary,
                        setting = Prefs.DockSlots,
                        scale = IntScale(GridLimits.DOCK_SLOTS, auto = Prefs.DockSlots.auto),
                        valueLabel = { gridValueLabel(it) { geometry -> geometry.dock.slots } },
                        resolved = { resolvedGrid { geometry -> geometry.dock.slots } },
                    ),
                ),
            ),
        ),
    )

    private val drawer = SectionSpec(
        section = SettingsSection.DRAWER,
        title = R.string.settings_section_drawer,
        summary = R.string.settings_section_drawer_summary,
        groups = listOf(
            RowGroup(
                null,
                listOf(
                    SliderRow(
                        id = "drawer_columns",
                        title = R.string.settings_drawer_columns,
                        summary = R.string.settings_drawer_columns_summary,
                        setting = Prefs.DrawerColumns,
                        scale = IntScale(Prefs.DrawerColumns.range),
                        valueLabel = { it.toString() },
                    ),
                    SwitchRow(
                        id = "drawer_keyboard",
                        title = R.string.settings_drawer_keyboard,
                        summary = R.string.settings_drawer_keyboard_summary,
                        setting = Prefs.DrawerKeyboard,
                    ),
                    SwitchRow(
                        id = "drawer_letter_bar",
                        title = R.string.settings_drawer_letter_bar,
                        summary = R.string.settings_drawer_letter_bar_summary,
                        setting = Prefs.DrawerLetterBar,
                    ),
                    // L11: the drawer's order; only A to Z has the letter bar.
                    ChoiceRow(
                        id = "drawer_sort",
                        title = R.string.settings_drawer_sort,
                        summary = R.string.settings_drawer_sort_summary,
                        setting = Prefs.DrawerSort,
                        options = {
                            listOf(
                                ChoiceOption(
                                    DrawerSort.ALPHABETICAL,
                                    stringResource(R.string.settings_drawer_sort_az),
                                    stringResource(R.string.settings_drawer_sort_az_summary),
                                ),
                                ChoiceOption(
                                    DrawerSort.MOST_USED,
                                    stringResource(R.string.settings_drawer_sort_used),
                                    stringResource(R.string.settings_drawer_sort_used_summary),
                                ),
                                ChoiceOption(
                                    DrawerSort.RECENTLY_INSTALLED,
                                    stringResource(R.string.settings_drawer_sort_installed),
                                    stringResource(R.string.settings_drawer_sort_installed_summary),
                                ),
                            )
                        },
                    ),
                    ChoiceRow(
                        id = "drawer_top_row",
                        title = R.string.settings_drawer_top_row,
                        summary = R.string.settings_drawer_top_row_summary,
                        setting = Prefs.DrawerTopRow,
                        options = {
                            listOf(
                                ChoiceOption(
                                    TopRowMode.RECENT,
                                    stringResource(R.string.settings_drawer_top_row_recent),
                                    stringResource(R.string.settings_drawer_top_row_recent_summary),
                                ),
                                ChoiceOption(
                                    TopRowMode.SUGGESTED,
                                    stringResource(R.string.settings_drawer_top_row_suggested),
                                    stringResource(R.string.settings_drawer_top_row_suggested_summary),
                                ),
                                ChoiceOption(
                                    TopRowMode.OFF,
                                    stringResource(R.string.settings_drawer_top_row_off),
                                    stringResource(R.string.settings_drawer_top_row_off_summary),
                                ),
                            )
                        },
                    ),
                    ChoiceRow(
                        id = "drawer_search_position",
                        title = R.string.settings_drawer_search_position,
                        summary = R.string.settings_drawer_search_position_summary,
                        setting = Prefs.DrawerSearchPosition,
                        options = {
                            listOf(
                                ChoiceOption(
                                    DrawerSearchPosition.TOP,
                                    stringResource(R.string.settings_drawer_search_top),
                                    stringResource(R.string.settings_drawer_search_top_summary),
                                ),
                                ChoiceOption(
                                    DrawerSearchPosition.BOTTOM,
                                    stringResource(R.string.settings_drawer_search_bottom),
                                    stringResource(R.string.settings_drawer_search_bottom_summary),
                                ),
                            )
                        },
                    ),
                    // L17: what lies behind the drawer's apps.
                    ChoiceRow(
                        id = "drawer_background",
                        title = R.string.settings_drawer_background,
                        summary = R.string.settings_drawer_background_summary,
                        setting = Prefs.DrawerBackground,
                        options = {
                            listOf(
                                ChoiceOption(
                                    DrawerBackground.THEME,
                                    stringResource(R.string.settings_drawer_background_theme),
                                    stringResource(R.string.settings_drawer_background_theme_summary),
                                ),
                                ChoiceOption(
                                    DrawerBackground.BLUR,
                                    stringResource(R.string.settings_drawer_background_blur),
                                    stringResource(R.string.settings_drawer_background_blur_summary),
                                ),
                                ChoiceOption(
                                    DrawerBackground.DIM,
                                    stringResource(R.string.settings_drawer_background_dim),
                                    stringResource(R.string.settings_drawer_background_dim_summary),
                                ),
                                ChoiceOption(
                                    DrawerBackground.TRANSPARENT,
                                    stringResource(R.string.settings_drawer_background_transparent),
                                    stringResource(R.string.settings_drawer_background_transparent_summary),
                                ),
                            )
                        },
                    ),
                ),
            ),
            // L11: the drawer's own tabs, after All (and Work).
            RowGroup(
                R.string.settings_group_drawer_tabs,
                listOf(
                    CustomRow(
                        id = "drawer_tabs",
                        title = R.string.settings_drawer_tabs,
                        summary = R.string.settings_drawer_tabs_summary,
                        cells = { drawerTabCells() },
                        edits = listOf(Prefs.DrawerGroups),
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_recents,
                listOf(
                    NavRow(
                        id = "usage_access",
                        title = R.string.settings_usage_access,
                        summary = R.string.settings_usage_access_summary,
                        target = SettingsTarget.External { _, vm -> vm.usageAccessIntent() },
                        state = { usageAccessState() },
                    ),
                ),
            ),
        ),
    )

    private val search = SectionSpec(
        section = SettingsSection.SEARCH,
        title = R.string.settings_section_search,
        summary = R.string.settings_section_search_summary,
        groups = listOf(
            RowGroup(
                null,
                listOf(
                    ChoiceRow(
                        id = "search_provider",
                        title = R.string.settings_search_with,
                        summary = R.string.settings_search_with_summary,
                        setting = Prefs.SearchProvider,
                        options = {
                            val installed = rememberResumedCheck<Boolean?>(null) { graph -> PocketSearch.isInstalled(graph.app) }
                            listOf(
                                // Still selectable while missing: it applies as soon as PocketSearch is installed.
                                ChoiceOption(
                                    SearchProvider.POCKET_SEARCH,
                                    stringResource(R.string.settings_search_pocketsearch),
                                    stringResource(
                                        if (installed == false) R.string.settings_search_pocketsearch_missing else R.string.settings_search_pocketsearch_summary,
                                    ),
                                ),
                                ChoiceOption(
                                    SearchProvider.BUILT_IN,
                                    stringResource(R.string.settings_search_builtin),
                                    stringResource(R.string.settings_search_builtin_summary),
                                ),
                            )
                        },
                    ),
                    // L10: the built-in search's and the drawer's shortcut results.
                    SwitchRow(
                        id = "shortcuts_in_search",
                        title = R.string.settings_shortcuts_in_search,
                        summary = R.string.settings_shortcuts_in_search_summary,
                        setting = Prefs.ShortcutsInSearch,
                    ),
                    InfoRow(
                        id = "search_state",
                        title = R.string.settings_search_state,
                        summary = R.string.settings_search_state_summary,
                        value = { searchState() },
                    ),
                    SwitchRow(
                        id = "share_with_pocketsearch",
                        title = R.string.settings_share_with_pocketsearch,
                        summary = R.string.settings_share_with_pocketsearch_summary,
                        setting = Prefs.ShareWithPocketSearch,
                    ),
                ),
            ),
        ),
    )

    /**
     * The left panel (spec §5.4, §5.7): what it shows (the News modes can be chosen only while PocketNews works, and
     * say what is missing otherwise), PocketNews's state, and the access its media and calendar cards need. All of it
     * is checked again on every resume.
     */
    private val panel = SectionSpec(
        section = SettingsSection.PANEL,
        title = R.string.settings_section_panel,
        summary = R.string.settings_section_panel_summary,
        groups = listOf(
            RowGroup(
                null,
                listOf(
                    ChoiceRow(
                        id = "panel_mode",
                        title = R.string.settings_panel_mode,
                        summary = R.string.settings_panel_mode_summary,
                        setting = Prefs.PanelMode,
                        options = { panelModeOptions(pocketNews.watch(), google.watch()) },
                    ),
                    SwitchRow(
                        id = "news_in_browser",
                        title = R.string.settings_news_in_browser,
                        summary = R.string.settings_news_in_browser_summary,
                        setting = Prefs.NewsInBrowser,
                    ),
                    InfoRow(
                        id = "pocketnews_state",
                        title = R.string.settings_pocketnews,
                        summary = R.string.settings_pocketnews_summary,
                        value = { pocketNewsState(pocketNews.watch()) },
                    ),
                    InfoRow(
                        id = "google_discover_state",
                        title = R.string.settings_google_discover,
                        summary = R.string.settings_google_discover_summary,
                        value = { googleDiscoverState(google.watch()) },
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_panel_cards,
                listOf(
                    NavRow(
                        id = "notification_access",
                        title = R.string.settings_notification_access,
                        summary = R.string.settings_notification_access_summary,
                        target = SettingsTarget.External { _, _ -> PocketNotificationListener.settingsIntent() },
                        state = { allowedState(rememberResumedCheck<Boolean?>(null) { graph -> PocketNotificationListener.accessGranted(graph.app) }) },
                    ),
                    NavRow(
                        id = "calendar_access",
                        title = R.string.settings_calendar_access,
                        summary = R.string.settings_calendar_access_summary,
                        // Asked for from the calendar card; here, the launcher's App info, where it can be given or taken back.
                        target = SettingsTarget.External { context, _ -> SystemActions.launcherAppInfoIntent(context) },
                        state = {
                            allowedState(
                                rememberResumedCheck<Boolean?>(null) { graph ->
                                    graph.app.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
                                },
                            )
                        },
                    ),
                ),
            ),
        ),
    )

    /**
     * The icons' shape and themed icons (spec §5.6), the icon pack (L4) and their notification dots (L1), then the theme.
     * The home preview above them follows a new shape, themed-icons or pack choice as soon as it is picked: the icon
     * cache renders every icon again in it.
     */
    private val iconsAndLook = SectionSpec(
        section = SettingsSection.ICONS_AND_LOOK,
        title = R.string.settings_section_look,
        summary = R.string.settings_section_look_summary,
        header = { HomePreviewHeader() },
        groups = listOf(
            RowGroup(
                R.string.settings_group_look_icons,
                listOf(
                    CustomRow(
                        id = "icon_shape",
                        title = R.string.settings_icon_shape,
                        summary = R.string.settings_icon_shape_summary,
                        cells = { listOf(CustomCell("picker") { shapes, highlighted -> IconShapePicker(shapes, highlighted) }) },
                        edits = listOf(Prefs.IconShape),
                    ),
                    ChoiceRow(
                        id = "themed_icons",
                        title = R.string.settings_themed_icons,
                        summary = R.string.settings_themed_icons_choice_summary,
                        setting = Prefs.ThemedIcons,
                        options = {
                            listOf(
                                ChoiceOption(ThemedIconMode.OFF, stringResource(R.string.settings_themed_icons_off)),
                                ChoiceOption(
                                    ThemedIconMode.SUPPORTED,
                                    stringResource(R.string.settings_themed_icons_supported),
                                    // What the on/off switch of 1.0.0 said: this option draws exactly what on did.
                                    stringResource(R.string.settings_themed_icons_summary),
                                ),
                                ChoiceOption(
                                    ThemedIconMode.ALL,
                                    stringResource(R.string.settings_themed_icons_all),
                                    stringResource(R.string.settings_themed_icons_all_summary),
                                ),
                            )
                        },
                        // Monochrome icon layers exist from Android 13.
                        available = { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
                    ),
                    // L4: an icon pack, and whether it styles the apps it has no icon for.
                    ChoiceRow(
                        id = "icon_pack",
                        title = R.string.settings_icon_pack,
                        summary = R.string.settings_icon_pack_summary,
                        setting = Prefs.IconPack,
                        options = { iconPackOptions(packStyles) },
                        // A pack that is no longer installed draws nothing: System icons is what is in effect.
                        shownAs = { stored, options -> stored.takeIf { pack -> options.any { it.value == pack } } ?: "" },
                    ),
                    SwitchRow(
                        id = "icon_pack_style_unthemed",
                        title = R.string.settings_icon_pack_style,
                        summary = R.string.settings_icon_pack_style_summary,
                        setting = Prefs.IconPackStyleUnthemed,
                        available = { packStyles.value },
                    ),
                    // L1: dots need notification access; turned on without it, the way to give it follows, and until
                    // it is given the options say so.
                    ChoiceRow(
                        id = "notification_dots",
                        title = R.string.settings_notification_dots,
                        summary = R.string.settings_notification_dots_summary,
                        setting = Prefs.NotificationDots,
                        options = {
                            val needsAccess = notificationAccess.watch() == false
                            listOf(
                                ChoiceOption(
                                    DotMode.OFF,
                                    stringResource(R.string.settings_notification_dots_off),
                                    stringResource(R.string.settings_notification_dots_off_summary),
                                ),
                                ChoiceOption(
                                    DotMode.DOT,
                                    stringResource(R.string.settings_notification_dots_dot),
                                    stringResource(if (needsAccess) R.string.settings_notification_dots_needs_access else R.string.settings_notification_dots_dot_summary),
                                ),
                                ChoiceOption(
                                    DotMode.COUNT,
                                    stringResource(R.string.settings_notification_dots_count),
                                    stringResource(if (needsAccess) R.string.settings_notification_dots_needs_access else R.string.settings_notification_dots_count_summary),
                                ),
                            )
                        },
                        onChosen = { choice -> if (choice != DotMode.OFF && notificationAccess.value == false) explainNotificationAccess else null },
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_theme,
                listOf(
                    ChoiceRow(
                        id = "theme_mode",
                        title = R.string.settings_theme,
                        summary = R.string.settings_theme_summary,
                        setting = Prefs.ThemeMode,
                        options = {
                            listOf(
                                ChoiceOption(ThemeMode.SYSTEM, stringResource(R.string.settings_theme_system)),
                                ChoiceOption(ThemeMode.LIGHT, stringResource(R.string.settings_theme_light)),
                                ChoiceOption(ThemeMode.DARK, stringResource(R.string.settings_theme_dark)),
                            )
                        },
                    ),
                    // L17: the wallpaper's colours (Android 12+) or a seed colour's scheme; and the typeface.
                    CustomRow(
                        id = "accent_color",
                        title = R.string.settings_accent_color,
                        summary = R.string.settings_accent_color_summary,
                        cells = { listOf(CustomCell("picker") { shapes, highlighted -> AccentColorPicker(shapes, highlighted) }) },
                        edits = listOf(Prefs.AccentColor),
                    ),
                    ChoiceRow(
                        id = "app_font",
                        title = R.string.settings_font,
                        summary = R.string.settings_font_summary,
                        setting = Prefs.AppFont,
                        options = {
                            listOf(
                                ChoiceOption(AppFont.SYSTEM, stringResource(R.string.settings_font_system)),
                                ChoiceOption(AppFont.SANS_SERIF, stringResource(R.string.settings_font_sans_serif)),
                                ChoiceOption(AppFont.SERIF, stringResource(R.string.settings_font_serif)),
                                ChoiceOption(AppFont.MONOSPACE, stringResource(R.string.settings_font_monospace)),
                                ChoiceOption(AppFont.CONDENSED, stringResource(R.string.settings_font_condensed)),
                            )
                        },
                    ),
                ),
            ),
        ),
    )

    /**
     * The home gestures (spec §5.5; L6: any action for each, and two-finger gestures), the swipes on icons, and the
     * accessibility service the actions may need. Swipe up (the drawer) and swipe right (the panel) aren't settings. An
     * action that needs the service while it is off stays selectable, and says so; choosing one then explains the
     * service and offers its settings.
     */
    private val gestures = SectionSpec(
        section = SettingsSection.GESTURES,
        title = R.string.settings_section_gestures,
        summary = R.string.settings_section_gestures_summary,
        groups = listOf(
            RowGroup(
                R.string.settings_group_one_finger,
                listOf(
                    gestureRow(HomeGesture.SWIPE_DOWN, "swipe_down", R.string.settings_swipe_down, R.string.settings_swipe_down_summary, ::needsService, ::explainIfNeeded),
                    gestureRow(
                        HomeGesture.SWIPE_DOWN_RIGHT,
                        "swipe_down_right",
                        R.string.settings_swipe_down_right,
                        R.string.settings_swipe_down_right_summary,
                        ::needsService,
                        ::explainIfNeeded,
                    ),
                    gestureRow(HomeGesture.DOUBLE_TAP, "double_tap", R.string.settings_double_tap, R.string.settings_double_tap_summary, ::needsService, ::explainIfNeeded),
                ),
            ),
            RowGroup(
                R.string.settings_group_two_fingers,
                listOf(
                    gestureRow(
                        HomeGesture.TWO_FINGER_SWIPE_UP,
                        "two_finger_swipe_up",
                        R.string.settings_two_finger_swipe_up,
                        R.string.settings_two_finger_swipe_up_summary,
                        ::needsService,
                        ::explainIfNeeded,
                    ),
                    gestureRow(
                        HomeGesture.TWO_FINGER_SWIPE_DOWN,
                        "two_finger_swipe_down",
                        R.string.settings_two_finger_swipe_down,
                        R.string.settings_two_finger_swipe_down_summary,
                        ::needsService,
                        ::explainIfNeeded,
                    ),
                    gestureRow(HomeGesture.PINCH_IN, "pinch_in", R.string.settings_pinch_in, R.string.settings_pinch_in_summary, ::needsService, ::explainIfNeeded),
                    gestureRow(HomeGesture.PINCH_OUT, "pinch_out", R.string.settings_pinch_out, R.string.settings_pinch_out_summary, ::needsService, ::explainIfNeeded),
                ),
            ),
            RowGroup(
                null,
                listOf(
                    InfoRow(
                        id = "icon_swipes",
                        title = R.string.settings_icon_swipes,
                        summary = R.string.settings_icon_swipes_summary,
                        value = { stringResource(R.string.settings_icon_swipes_value) },
                    ),
                    NavRow(
                        id = "accessibility_service",
                        title = R.string.settings_service,
                        summary = R.string.settings_service_summary,
                        target = accessibilitySettings,
                        state = { serviceState(serviceOn.value) },
                    ),
                ),
            ),
        ),
    )

    /**
     * L16: Focus. Focus now for a chosen time, the schedules (name, days, hours; overnight ones work), and the apps
     * that pause while focus is on. The rows are custom: lists and dialogs, kept in `FocusRows`.
     */
    private val focus = SectionSpec(
        section = SettingsSection.FOCUS,
        title = R.string.settings_section_focus,
        summary = R.string.settings_section_focus_summary,
        groups = listOf(
            RowGroup(
                R.string.settings_group_focus_now,
                listOf(
                    CustomRow(
                        id = "focus_now",
                        title = R.string.settings_focus_now,
                        summary = R.string.settings_focus_now_summary,
                        cells = { focusNowCells() },
                        edits = listOf(Prefs.FocusNow),
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_focus_schedules,
                listOf(
                    CustomRow(
                        id = "focus_schedules",
                        title = R.string.settings_focus_schedules,
                        summary = R.string.settings_focus_schedules_summary,
                        cells = { focusScheduleCells() },
                        edits = listOf(Prefs.FocusSchedules),
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_focus_apps,
                listOf(
                    CustomRow(
                        id = "focus_apps",
                        title = R.string.settings_focus_apps,
                        summary = R.string.settings_focus_apps_summary,
                        cells = { focusAppsCells() },
                        edits = listOf(Prefs.FocusApps),
                    ),
                ),
            ),
        ),
    )

    /**
     * Whether [action] can't work as things stand: it needs the accessibility service ([ServiceUse.ALWAYS], or the
     * status bar's own expand no longer works for it) and the service is off.
     */
    private fun needsService(action: GestureAction): Boolean {
        if (serviceOn.value != false) return false
        return when (action.serviceUse) {
            ServiceUse.ALWAYS -> true
            ServiceUse.FALLBACK -> if (action == GestureAction.QuickSettings) !quickSettingsWork.value else !shadeWorks.value
            ServiceUse.NONE -> false
        }
    }

    /** What choosing [action] opens: the service's explanation when it can't work without it. */
    private fun explainIfNeeded(action: GestureAction): SettingsTarget? = if (needsService(action)) explainService else null

    /** The apps hidden from the drawer (hidden from an app's long-press menu), each with Unhide. */
    private val hiddenApps = SectionSpec(
        section = SettingsSection.HIDDEN_APPS,
        title = R.string.settings_section_hidden,
        summary = R.string.settings_section_hidden_summary,
        groups = listOf(
            // L15: the lock, above the list it guards.
            RowGroup(
                null,
                listOf(
                    CustomRow(
                        id = "hidden_apps_lock",
                        title = R.string.settings_hidden_apps_lock,
                        summary = R.string.settings_hidden_apps_lock_summary,
                        cells = { hiddenAppsLockCells() },
                        edits = listOf(Prefs.HiddenAppsLocked),
                    ),
                ),
            ),
            RowGroup(
                null,
                listOf(
                    CustomRow(
                        id = "hidden_apps",
                        title = R.string.settings_hidden_apps,
                        summary = R.string.settings_hidden_apps_summary,
                        cells = { hiddenAppCells() },
                        edits = listOf(Prefs.HiddenApps),
                    ),
                ),
            ),
        ),
    )

    // L2: backup and restore to a file. The rows run the system's file pickers; they edit no setting of their own.
    private val backup = SectionSpec(
        section = SettingsSection.BACKUP,
        title = R.string.settings_section_backup,
        summary = R.string.settings_section_backup_summary,
        groups = listOf(
            RowGroup(
                null,
                listOf(
                    CustomRow.single(BACKUP_ROW, R.string.backup_create, R.string.backup_create_summary) { shapes, highlighted ->
                        BackUpCell(shapes, highlighted)
                    },
                    CustomRow.single(RESTORE_ROW, R.string.backup_restore, R.string.backup_restore_summary) { shapes, highlighted ->
                        RestoreCell(shapes, highlighted)
                    },
                ),
            ),
        ),
    )

    private val about = SectionSpec(
        section = SettingsSection.ABOUT,
        title = R.string.settings_section_about,
        summary = R.string.settings_section_about_summary,
        groups = listOf(
            RowGroup(
                null,
                listOf(
                    InfoRow(
                        id = "version",
                        title = R.string.settings_version,
                        summary = null,
                        value = { stringResource(R.string.settings_version_value, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE) },
                    ),
                    NavRow(
                        id = "license",
                        title = R.string.settings_license,
                        summary = R.string.settings_license_summary,
                        target = SettingsTarget.Page(License.MIT.pageId),
                    ),
                    NavRow(
                        id = "open_source",
                        title = R.string.settings_open_source,
                        summary = R.string.settings_open_source_summary,
                        target = SettingsTarget.Page(OPEN_SOURCE_PAGE),
                    ),
                    NavRow(
                        id = "source_code",
                        title = R.string.settings_source_code,
                        summary = R.string.settings_source_code_url,
                        // No INTERNET permission: the link is shown as text and handed to the browser. The address
                        // lives in one place, the string resource the row shows.
                        target = SettingsTarget.External { context, _ ->
                            Intent(Intent.ACTION_VIEW, sourceUri(context.getString(R.string.settings_source_code_url)))
                                .addCategory(Intent.CATEGORY_BROWSABLE)
                        },
                    ),
                ),
            ),
        ),
    )

    /**
     * I1: the search bar (batch I): shown or hidden, at the top or the bottom, its items in order (at most three
     * show), and the weather's place and units. The weather is Open-Meteo's, the launcher's only network use.
     */
    private val searchBar = SectionSpec(
        section = SettingsSection.SEARCH_BAR,
        title = R.string.settings_section_search_bar,
        summary = R.string.settings_section_search_bar_summary,
        groups = listOf(
            RowGroup(
                null,
                listOf(
                    SwitchRow(
                        id = "search_pill",
                        title = R.string.settings_search_pill,
                        summary = R.string.settings_search_pill_summary,
                        setting = Prefs.SearchPillVisible,
                    ),
                    ChoiceRow(
                        id = "search_bar_position",
                        title = R.string.settings_search_bar_position,
                        summary = R.string.settings_search_bar_position_summary,
                        setting = Prefs.SearchBarPosition,
                        options = {
                            listOf(
                                ChoiceOption(
                                    SearchBarPosition.TOP,
                                    stringResource(R.string.settings_search_bar_top),
                                    stringResource(R.string.settings_search_bar_top_summary),
                                ),
                                ChoiceOption(
                                    SearchBarPosition.BOTTOM,
                                    stringResource(R.string.settings_search_bar_bottom),
                                    stringResource(R.string.settings_search_bar_bottom_summary),
                                ),
                            )
                        },
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_search_bar_items,
                listOf(
                    CustomRow(
                        id = "search_bar_items",
                        title = R.string.settings_search_bar_items,
                        summary = R.string.settings_search_bar_items_summary,
                        cells = { searchBarItemCells() },
                        edits = listOf(Prefs.SearchBarItems),
                    ),
                ),
            ),
            RowGroup(
                R.string.settings_group_weather,
                listOf(
                    CustomRow(
                        id = "weather_location",
                        title = R.string.settings_weather_location,
                        summary = R.string.settings_weather_location_summary,
                        cells = { weatherLocationCells() },
                        edits = listOf(Prefs.WeatherLocation, Prefs.WeatherPlace),
                    ),
                    ChoiceRow(
                        id = "weather_units",
                        title = R.string.settings_weather_units,
                        summary = R.string.settings_weather_units_summary,
                        setting = Prefs.WeatherUnits,
                        options = {
                            listOf(
                                ChoiceOption(
                                    TemperatureChoice.CELSIUS,
                                    stringResource(R.string.settings_weather_celsius),
                                    stringResource(R.string.settings_weather_celsius_summary),
                                ),
                                ChoiceOption(
                                    TemperatureChoice.FAHRENHEIT,
                                    stringResource(R.string.settings_weather_fahrenheit),
                                    stringResource(R.string.settings_weather_fahrenheit_summary),
                                ),
                            )
                        },
                        // Until one is picked, the region's own unit (°F in the US) is the one in effect.
                        shownAs = { stored, _ ->
                            when (stored) {
                                TemperatureChoice.BY_REGION ->
                                    if (regionTemperatureUnit() == TemperatureUnit.FAHRENHEIT) TemperatureChoice.FAHRENHEIT else TemperatureChoice.CELSIUS
                                else -> stored
                            }
                        },
                    ),
                    InfoRow(
                        id = "weather_source",
                        title = R.string.settings_weather_source,
                        summary = R.string.settings_weather_source_summary,
                        value = { stringResource(R.string.settings_weather_source_value) },
                    ),
                ),
            ),
        ),
    )

    /**
     * The [ResumedCheck]s that rows' `available` reads; the settings screen refreshes each one on every resume. A row
     * whose availability depends on something outside the app (a permission, another app) declares its check here.
     */
    val resumedChecks: List<ResumedCheck<*>> = listOf(serviceOn, shadeWorks, packStyles, quickSettingsWork)

    /** Every section, in root order. Each [SettingsSection] has exactly one. */
    val sections: List<SectionSpec> = listOf(home, dock, drawer, search, searchBar, panel, iconsAndLook, gestures, focus, hiddenApps, backup, about)

    /** How the root groups its sections; a section shows once it has rows. */
    val rootGroups: List<List<SettingsSection>> = listOf(
        listOf(
            SettingsSection.HOME,
            SettingsSection.DOCK,
            SettingsSection.DRAWER,
            SettingsSection.SEARCH,
            SettingsSection.SEARCH_BAR,
            SettingsSection.PANEL,
        ),
        listOf(SettingsSection.ICONS_AND_LOOK, SettingsSection.GESTURES, SettingsSection.FOCUS, SettingsSection.HIDDEN_APPS, SettingsSection.BACKUP),
        listOf(SettingsSection.ABOUT),
    )

    const val OPEN_SOURCE_PAGE = "open_source"

    // L3: import from another launcher.
    const val IMPORT_LAYOUT_PAGE = "import_layout"

    /** Screens below the sections. */
    val pages: List<PageSpec> = listOf(
        PageSpec(OPEN_SOURCE_PAGE, R.string.settings_open_source) { padding -> OpenSourcePage(padding) },
        PageSpec(FOCUS_APPS_PAGE, R.string.settings_focus_apps) { padding -> FocusAppsPage(padding) },
        // L3: import from another launcher.
        PageSpec(IMPORT_LAYOUT_PAGE, R.string.settings_import_layout) { padding -> ImportLayoutPage(padding) },
    ) + License.entries.map { license -> PageSpec(license.pageId, license.title) { padding -> LicenseTextPage(license, padding) } }

    fun section(section: SettingsSection): SectionSpec = sections.first { it.section == section }

    fun page(id: String): PageSpec? = pages.firstOrNull { it.id == id }

    /** The section holding the row [rowId], if any. */
    fun sectionOfRow(rowId: String): SectionSpec? = sections.firstOrNull { spec -> spec.rows.any { it.id == rowId } }
}

/** The web address of the source code, as the About row shows it (without a scheme): an https link. */
internal fun sourceUri(shown: String): android.net.Uri = sourceUrl(shown).toUri()

/** [shown] (an address without a scheme, as the About row shows it) as an https URL. */
internal fun sourceUrl(shown: String): String = if (shown.startsWith("https://")) shown else "https://$shown"

/** "Auto (5)" for the Auto value, showing what Auto currently resolves to; otherwise the number. */
@Composable
private fun gridValueLabel(value: Int, resolved: (io.github.ninock.pocketlauncher.core.layout.HomeGeometry) -> Int): String {
    if (value != io.github.ninock.pocketlauncher.core.layout.AUTO) return value.toString()
    val vm = LocalSettingsViewModel.current
    val geometry by vm.previewGeometry.collectAsStateWithLifecycle()
    return geometry?.let { stringResource(R.string.settings_value_auto_resolved, resolved(it)) }
        ?: stringResource(R.string.settings_value_auto)
}

/** What Auto stands for now on this screen (the preview's geometry); null until home's size is known. */
@Composable
private fun resolvedGrid(resolved: (io.github.ninock.pocketlauncher.core.layout.HomeGeometry) -> Int): Int? {
    val vm = LocalSettingsViewModel.current
    val geometry by vm.previewGeometry.collectAsStateWithLifecycle()
    return geometry?.let(resolved)
}

/** One option per home page, as "Page 1", "Page 2"… */
@Composable
private fun pageOptions(): List<ChoiceOption<Int>> {
    val vm = LocalSettingsViewModel.current
    val pages by vm.pageCount.collectAsStateWithLifecycle()
    return List(pages.coerceAtLeast(1)) { ChoiceOption(it, stringResource(R.string.settings_page_number, it + 1)) }
}

@Composable
private fun usageAccessState(): String? {
    // A SecurityException (access revoked mid-check) counts as not allowed.
    val access = rememberResumedCheck<Boolean?>(null) { graph -> runCatching { graph.systemUsage.hasAccess() }.getOrDefault(false) }
    return when (access) {
        true -> stringResource(R.string.settings_state_allowed)
        false -> stringResource(R.string.settings_state_not_allowed)
        null -> null
    }
}

/**
 * The panel-mode options for PocketNews as [feed] found it and Google's panel as [google] did: Cards always; News and
 * Both only while PocketNews works, Google only while its panel can be had, each saying what is missing otherwise.
 */
@Composable
private fun panelModeOptions(feed: FeedCheck?, google: GoogleCheck?): List<ChoiceOption<PanelMode>> {
    val blocks = mapOf(
        ModeBlock.INSTALL_POCKETNEWS to stringResource(R.string.settings_panel_install_pocketnews),
        ModeBlock.UPDATE_POCKETNEWS to stringResource(R.string.settings_panel_update_pocketnews),
        ModeBlock.REINSTALL_LAUNCHER to stringResource(R.string.settings_panel_reinstall_launcher),
        ModeBlock.CHECKING to stringResource(R.string.settings_panel_checking),
        ModeBlock.INSTALL_GOOGLE_APP to stringResource(R.string.settings_panel_install_google_app),
        ModeBlock.INSTALL_FEED_BRIDGE to stringResource(R.string.settings_panel_install_feed_bridge),
    )
    val checkingGoogle = stringResource(R.string.settings_panel_checking_google)
    val labels = mapOf(
        PanelMode.CARDS to (stringResource(R.string.settings_panel_mode_cards) to stringResource(R.string.settings_panel_mode_cards_summary)),
        PanelMode.NEWS to (stringResource(R.string.settings_panel_mode_news) to stringResource(R.string.settings_panel_mode_news_summary)),
        PanelMode.BOTH to (stringResource(R.string.settings_panel_mode_both) to stringResource(R.string.settings_panel_mode_both_summary)),
        PanelMode.GOOGLE to (stringResource(R.string.settings_panel_mode_google) to stringResource(R.string.settings_panel_mode_google_summary)),
    )
    return panelModeChoices(feed?.status, google?.status).map { choice ->
        val (label, summary) = labels.getValue(choice.mode)
        val reason = when {
            choice.mode == PanelMode.GOOGLE && choice.blockedBy == ModeBlock.CHECKING -> checkingGoogle
            else -> choice.blockedBy?.let(blocks::getValue)
        }
        ChoiceOption(choice.mode, label, summary, enabled = choice.enabled, disabledReason = reason)
    }
}

/** Google's Discover panel as [google] found it: how it is reached, or what is missing. */
@Composable
private fun googleDiscoverState(google: GoogleCheck?): String = when (google?.status) {
    null -> stringResource(R.string.settings_panel_checking_google)
    GoogleFeedStatus.AVAILABLE -> stringResource(
        if (google.route == GoogleRoute.DIRECT) R.string.settings_google_discover_ready_debug else R.string.settings_google_discover_ready,
    )
    GoogleFeedStatus.NO_GOOGLE_APP -> stringResource(R.string.settings_google_discover_no_google)
    GoogleFeedStatus.NO_BRIDGE -> stringResource(R.string.settings_google_discover_no_bridge)
}

/** PocketNews as [feed] found it: connected, missing, too old, or not letting the launcher in. */
@Composable
private fun pocketNewsState(feed: FeedCheck?): String {
    return when (feed?.status) {
        null -> stringResource(R.string.settings_pocketnews_checking)
        FeedStatus.READY -> stringResource(
            if (feed.packageName == FeedContract.DEBUG_PACKAGE) R.string.settings_pocketnews_ready_debug else R.string.settings_pocketnews_ready,
        )
        FeedStatus.MISSING -> stringResource(R.string.settings_pocketnews_missing)
        FeedStatus.TOO_OLD -> stringResource(R.string.settings_pocketnews_too_old)
        FeedStatus.NO_PERMISSION -> stringResource(R.string.settings_pocketnews_no_permission)
    }
}

@Composable
private fun allowedState(allowed: Boolean?): String? = when (allowed) {
    true -> stringResource(R.string.settings_state_allowed)
    false -> stringResource(R.string.settings_state_not_allowed)
    null -> null
}

@Composable
private fun serviceState(on: Boolean?): String? = when (on) {
    true -> stringResource(R.string.settings_state_on)
    false -> stringResource(R.string.settings_state_off)
    null -> null
}

@Composable
private fun searchState(): String {
    val installed = rememberResumedCheck<Boolean?>(null) { graph -> PocketSearch.isInstalled(graph.app) }
    val provider = rememberStored(Prefs.SearchProvider)
    return when {
        installed == null -> stringResource(R.string.settings_search_state_checking)
        installed == false -> stringResource(R.string.settings_search_state_missing)
        provider == SearchProvider.BUILT_IN -> stringResource(R.string.settings_search_state_installed_builtin)
        else -> stringResource(R.string.settings_search_state_installed)
    }
}
