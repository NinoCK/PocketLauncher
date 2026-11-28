package io.github.ninock.pocketlauncher.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.settings.SearchEntry
import io.github.ninock.pocketlauncher.core.settings.searchSettings
import io.github.ninock.pocketlauncher.home.gridAreaFor
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

const val SETTINGS_LIST_TAG = "settings_list"
const val SETTINGS_SEARCH_TAG = "settings_search"

/** Test tag of a section's row on the root: this prefix plus the [SettingsSection] name. */
const val SECTION_TAG_PREFIX = "section:"

/** Test tag of a search result: this prefix plus the row id, or the section name for a section. */
const val SEARCH_RESULT_TAG_PREFIX = "result:"

@Serializable
internal data object RootRoute

/** A section; [focus] is the row a search result points at, scrolled to and briefly highlighted. */
@Serializable
internal data class SectionRoute(val section: String, val focus: String? = null)

@Serializable
internal data class PageRoute(val id: String)

/**
 * The settings screen: the root list of sections with its search, a screen per section, and the pages below them,
 * all built from [SettingsCatalog]. Starts at [startSection] when it has rows; Back from there leaves settings, and
 * the top bar's up arrow goes to the root.
 */
@Composable
fun SettingsApp(vm: SettingsViewModel, startSection: SettingsSection?, onExit: () -> Unit) {
    val nav = rememberNavController()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val host = remember(nav, vm, context) {
        SettingsHost { target ->
            when (target) {
                is SettingsTarget.Page -> nav.navigate(PageRoute(target.id)) { launchSingleTop = true }
                is SettingsTarget.External -> if (!startExternal(context, target.intent(context, vm))) vm.say(R.string.settings_no_app)
                is SettingsTarget.Run -> vm.ask(target)
                is SettingsTarget.Explain -> vm.explain(target)
            }
        }
    }
    val start: Any = startSection?.takeIf { SettingsCatalog.section(it).isShown }?.let { SectionRoute(it.name) } ?: RootRoute

    val resources = LocalResources.current
    LaunchedEffect(vm, snackbar, resources) {
        vm.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
    }

    val slide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    // The same insets home measures its grid in (see HomeInsets).
    val insets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    RefreshOnResume(SettingsCatalog.resumedChecks)
    CompositionLocalProvider(LocalSettingsViewModel provides vm, LocalSettingsHost provides host) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                // Until home has measured itself in this process, the preview estimates home's grid from this window
                // (same screen, same bars), in portrait only.
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    if (constraints.hasBoundedHeight && constraints.maxHeight > constraints.maxWidth) {
                        vm.onWindowArea(gridAreaFor(constraints.maxWidth, constraints.maxHeight, insets.getTop(this), insets.getBottom(this)))
                    }
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                },
        ) {
            NavHost(
                navController = nav,
                startDestination = start,
                enterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, slide) { it / 5 } + fadeIn(fade) },
                exitTransition = { slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, slide) { it / 5 } + fadeOut(fade) },
                popEnterTransition = { slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, slide) { it / 5 } + fadeIn(fade) },
                popExitTransition = { slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, slide) { it / 5 } + fadeOut(fade) },
            ) {
                composable<RootRoute> {
                    RootScreen(
                        snackbar,
                        onSection = { section, focus -> nav.navigate(SectionRoute(section.name, focus)) { launchSingleTop = true } },
                        onBack = onExit,
                    )
                }
                composable<SectionRoute> { entry ->
                    val route = entry.toRoute<SectionRoute>()
                    val section = SettingsSection.entries.firstOrNull { it.name == route.section }
                    if (section == null) {
                        LaunchedEffect(Unit) { nav.upToRoot() }
                    } else {
                        SectionScreen(SettingsCatalog.section(section), route.focus, snackbar, onUp = { nav.upToRoot() })
                    }
                }
                composable<PageRoute> { entry ->
                    val page = SettingsCatalog.page(entry.toRoute<PageRoute>().id)
                    if (page == null) {
                        LaunchedEffect(Unit) { nav.popBackStack() }
                    } else {
                        PageScreen(page, snackbar, onUp = { nav.popBackStack() })
                    }
                }
            }
        }
        ConfirmDialog(vm, host)
    }
}

/** Up: back where we came from, or, for a screen settings was opened at, to the root in its place. */
private fun NavHostController.upToRoot() {
    if (previousBackStackEntry != null) {
        popBackStack()
    } else {
        navigate(RootRoute) { popUpTo(graph.id) { inclusive = true } }
    }
}

/** Starts another app's screen; when a screen for one app (a `package:` URI) is missing, the general one. */
private fun startExternal(context: Context, intent: Intent): Boolean {
    val candidates = listOfNotNull(intent, intent.data?.takeIf { it.scheme == "package" }?.let { Intent(intent.action) })
    for (candidate in candidates) {
        try {
            context.startActivity(candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (_: ActivityNotFoundException) {
            // Try the next one.
        } catch (_: SecurityException) {
            // Try the next one.
        }
    }
    return false
}

/** The dialog of a [SettingsTarget.Run] (confirm, then run it) or a [SettingsTarget.Explain] (read, then go on). */
@Composable
private fun ConfirmDialog(vm: SettingsViewModel, host: SettingsHost) {
    val pending by vm.pending.collectAsStateWithLifecycle()
    val running by vm.running.collectAsStateWithLifecycle()
    val confirmation = when (val target = pending) {
        is SettingsTarget.Run -> target.confirmation
        is SettingsTarget.Explain -> target.confirmation
        else -> return
    }
    val onConfirm: () -> Unit = {
        when (val target = pending) {
            is SettingsTarget.Explain -> {
                vm.dismissPending()
                host.open(target.then)
            }
            else -> vm.confirmPending()
        }
    }
    AlertDialog(
        onDismissRequest = vm::dismissPending,
        title = { Text(stringResource(confirmation.title)) },
        text = { Text(stringResource(confirmation.text)) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !running) {
                if (running) LoadingIndicator(Modifier.size(24.dp)) else Text(stringResource(confirmation.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = vm::dismissPending, enabled = !running) { Text(stringResource(R.string.settings_cancel)) }
        },
    )
}

@Composable
private fun barColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
)

@Composable
private fun UpButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.settings_navigate_up))
    }
}

/** A row reference for the search: a section ([rowId] null) or a row of it. */
internal data class SearchKey(val section: SettingsSection, val rowId: String?)

/**
 * What the root's search looks through: every section shown on the root, then every available row in them, with
 * their texts ([text] resolves a string resource), in catalogue order.
 */
internal fun searchEntries(text: (Int) -> String): List<SearchEntry<SearchKey>> {
    val shown = SettingsCatalog.sections.filter { it.isShown }
    val sections = shown.map { SearchEntry(SearchKey(it.section, null), text(it.title), text(it.summary)) }
    val rows = shown.flatMap { spec ->
        spec.availableGroups().flatMap { it.rows }.map { row ->
            SearchEntry(SearchKey(spec.section, row.id), text(row.title), row.summary?.let(text))
        }
    }
    return sections + rows
}

@Composable
private fun RootScreen(snackbar: SnackbarHostState, onSection: (SettingsSection, String?) -> Unit, onBack: () -> Unit) {
    val resources = LocalResources.current
    var query by rememberSaveable { mutableStateOf("") }
    // derivedStateOf: rows whose availability is snapshot state (a ResumedCheck) join and leave the search live.
    val entries by remember(resources) { derivedStateOf { searchEntries(resources::getString) } }
    val results = remember(query, entries) { searchSettings(entries, query) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = { UpButton(onBack) },
                colors = barColors(),
                scrollBehavior = scroll,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding().testTag(SETTINGS_LIST_TAG),
            contentPadding = listPadding(padding),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            item(key = "search") {
                SearchField(query, onQueryChange = { query = it }, modifier = Modifier.padding(bottom = 12.dp))
            }
            if (query.isBlank()) {
                SettingsCatalog.rootGroups.forEachIndexed { groupIndex, group ->
                    val sections = group.map(SettingsCatalog::section).filter { it.isShown }
                    if (groupIndex > 0 && sections.isNotEmpty()) item(key = "gap:$groupIndex") { Box(Modifier.size(12.dp)) }
                    itemsIndexed(sections, key = { _, spec -> spec.section.name }) { index, spec ->
                        SegmentedListItem(
                            onClick = { onSection(spec.section, null) },
                            shapes = ListItemDefaults.segmentedShapes(index = index, count = sections.size),
                            modifier = Modifier.testTag(SECTION_TAG_PREFIX + spec.section.name),
                            leadingContent = { SectionBadge(spec.section) },
                            supportingContent = { Text(stringResource(spec.summary)) },
                            colors = rowColors(highlighted = false),
                        ) { Text(stringResource(spec.title)) }
                    }
                }
            } else if (results.isEmpty()) {
                item(key = "none") {
                    Text(
                        stringResource(R.string.settings_search_none, query.trim()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                }
            } else {
                itemsIndexed(results, key = { _, entry -> "result:${entry.key.section}:${entry.key.rowId}" }) { index, entry ->
                    val section = SettingsCatalog.section(entry.key.section)
                    SegmentedListItem(
                        onClick = { onSection(entry.key.section, entry.key.rowId) },
                        shapes = ListItemDefaults.segmentedShapes(index = index, count = results.size),
                        modifier = Modifier.testTag(SEARCH_RESULT_TAG_PREFIX + (entry.key.rowId ?: entry.key.section.name)),
                        leadingContent = { SectionBadge(entry.key.section) },
                        overlineContent = if (entry.key.rowId != null) ({ Text(stringResource(section.title)) }) else null,
                        supportingContent = entry.summary?.let { { Text(it) } },
                        colors = rowColors(highlighted = false),
                    ) { Text(entry.title) }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().testTag(SETTINGS_SEARCH_TAG),
        singleLine = true,
        shape = CircleShape,
        placeholder = { Text(stringResource(R.string.settings_search_hint)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.settings_search_clear))
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // The results are already showing; the search key just puts the keyboard away.
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = scheme.surfaceBright,
            unfocusedContainerColor = scheme.surfaceBright,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** One entry of a section's list: a group title, or one list item of a row. */
private class ListEntry(val key: String, val rowId: String?, val content: @Composable () -> Unit)

/**
 * The list entries of [groups]: each group's title, then its rows' cells. Each row's cells are worked out under its
 * own key, so a row appearing or going (its `available` changing) never shifts another row's remembered state.
 */
@Composable
private fun sectionEntries(groups: List<RowGroup>, highlighted: String?): List<ListEntry> {
    val entries = ArrayList<ListEntry>()
    groups.forEachIndexed { groupIndex, group ->
        entries += ListEntry("group:$groupIndex", null) { GroupHeader(group.title, first = groupIndex == 0) }
        val cells = group.rows.flatMap { row -> key(row.id) { cellsOf(row, highlighted == row.id) } }
        val items = cells.sumOf { it.items }
        var start = 0
        cells.forEach { cell ->
            val first = start
            entries += ListEntry(cell.key, cell.rowId) {
                cell.content { index -> ListItemDefaults.segmentedShapes(index = first + index, count = items) }
            }
            start += cell.items
        }
    }
    return entries
}

@Composable
private fun SectionScreen(spec: SectionSpec, focus: String?, snackbar: SnackbarHostState, onUp: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var highlighted by rememberSaveable { mutableStateOf(focus) }
    val entries = sectionEntries(spec.availableGroups(), highlighted)
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        val target = highlighted ?: return@LaunchedEffect
        val index = entries.indexOfFirst { it.rowId == target }
        if (index >= 0) listState.animateScrollToItem((index - 1).coerceAtLeast(0))
        delay(HIGHLIGHT_MS)
        highlighted = null
    }
    SectionScaffold(spec.title, scroll, snackbar, onUp) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            spec.header?.invoke()
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).testTag(SETTINGS_LIST_TAG),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                entries.forEach { entry -> item(key = entry.key) { entry.content() } }
            }
        }
    }
}

@Composable
private fun PageScreen(page: PageSpec, snackbar: SnackbarHostState, onUp: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    SectionScaffold(page.title, scroll, snackbar, onUp) { padding -> page.content(padding) }
}

@Composable
private fun SectionScaffold(
    title: Int,
    scroll: TopAppBarScrollBehavior,
    snackbar: SnackbarHostState,
    onUp: () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = { UpButton(onUp) },
                colors = barColors(),
                scrollBehavior = scroll,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        content = content,
    )
}

/** The padding of a full-height list: the bars, plus the side and bottom margins of the grouped cards. */
internal fun listPadding(padding: PaddingValues): PaddingValues = PaddingValues(
    start = 16.dp,
    end = 16.dp,
    top = padding.calculateTopPadding(),
    bottom = padding.calculateBottomPadding() + 24.dp,
)

/** How long a row a search result led to stays highlighted. */
private const val HIGHLIGHT_MS = 1_600L

/** Loading content of a page. */
@Composable
internal fun PageLoading(padding: PaddingValues) {
    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
}
