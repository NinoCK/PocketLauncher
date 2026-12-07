package io.github.ninock.pocketlauncher.drawer

import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.res.stringResource
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.apps.WorkToggleResult
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.drawer.DrawerItem
import io.github.ninock.pocketlauncher.core.drawer.DrawerModel
import io.github.ninock.pocketlauncher.core.drawer.DrawerPage
import io.github.ninock.pocketlauncher.core.drawer.DrawerSearchPosition
import io.github.ninock.pocketlauncher.core.drawer.DrawerTab
import io.github.ninock.pocketlauncher.core.drawer.resolveTab
import io.github.ninock.pocketlauncher.core.look.DrawerBackdropSpec
import io.github.ninock.pocketlauncher.core.search.EnterAction
import io.github.ninock.pocketlauncher.core.search.SearchResults
import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import io.github.ninock.pocketlauncher.home.search.CalculationRow
import io.github.ninock.pocketlauncher.home.search.SearchField
import io.github.ninock.pocketlauncher.home.search.ShortcutRow
import io.github.ninock.pocketlauncher.home.search.PocketSearchRow
import io.github.ninock.pocketlauncher.home.search.imeShowing
import io.github.ninock.pocketlauncher.home.search.raiseKeyboard
import io.github.ninock.pocketlauncher.home.search.WebSearchRow
import io.github.ninock.pocketlauncher.prefs.SearchProvider
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.max

const val DRAWER_TAG = "drawer"
const val DRAWER_SETTINGS_TAG = "drawer_settings"
const val DRAWER_SEARCH_TAG = "drawer_search"

private const val SCRIM_ALPHA = 0.32f

/** The room above and below the search field when it sits at the bottom of the drawer. */
private val BottomBarPadding = 12.dp

/**
 * The app drawer ([DrawerContent]) in the colours that suit what it has behind it (Settings › Drawer › Background,
 * [LocalDrawerBackdrop]).
 */
@Composable
fun DrawerLayer(state: HomeState, vm: HomeViewModel) {
    val backdrop = LocalDrawerBackdrop.current
    DrawerBackdropTheme(backdrop) { DrawerContent(state, vm, backdrop) }
}

/**
 * The app drawer, pulled up over home by [HomeState.drawerProgress]. It stays composed while closed, parked
 * below the screen and invisible, so opening never waits on composition.
 *
 * Its top is a search field (spec §5.2) that always filters the drawer itself, whatever "Search with" says: typing
 * filters the tab showing in place (hidden apps are never in it), best match first, with the calculator's answer above,
 * and Enter launches the top match. Below the matches is "Search the web", or, with PocketSearch installed and chosen,
 * "Search with PocketSearch", which hands the text on ([Action.OpenSearch]): the drawer's only way into PocketSearch.
 *
 * Settings › Drawer can move the field to the bottom, above the keyboard, for one hand: the tabs stay at the top, and
 * the matches line up from the bottom instead, the best one next to the field and "Search the web" (or PocketSearch's
 * row) above the last of them; the list scrolls up for more.
 *
 * The field empties when the drawer closes, and Back empties it before closing the drawer ([HomeState.onBack]). With
 * Settings › Drawer's keyboard on, it takes focus and the keyboard comes up once the drawer has settled open
 * ([HomeState.drawerSettledOpen]); the keyboard goes as soon as the drawer starts to close.
 *
 * L11: the grids follow Settings › Drawer › Sort (the letter bar only in A to Z); All has the drawer's folders, which
 * open in place ([DrawerFolderLayer]); and the user's own tabs come after All and Work ([DrawerTabRow]).
 */
@Composable
private fun DrawerContent(state: HomeState, vm: HomeViewModel, backdrop: DrawerBackdropSpec) {
    val model by vm.drawer.collectAsState()
    val columns by vm.drawerColumns.collectAsState()
    val recentKeys by vm.topRow.collectAsState()
    val showHint by vm.showUsageHint.collectAsState()
    val visible by remember(state) { derivedStateOf { state.drawerProgress > 0f } }
    val runner = LocalActionRunner.current
    val provider by vm.searchProvider.collectAsState()
    val pocketSearch by vm.pocketSearch.collectAsState()
    // PocketSearch installed and chosen: the results end in the row that hands the text on to it.
    val handOff = provider == SearchProvider.POCKET_SEARCH && pocketSearch != null
    val field = state.drawerField
    val results by vm.drawerResults.collectAsState()
    // L11: the grids in the chosen sort, with the drawer's folders and custom tabs; the field's matches in a custom tab.
    val pages by vm.drawerGroups.pages.collectAsState()
    val tabResults by vm.drawerGroups.tabResults.collectAsState()
    val web by vm.webSearchAvailable.collectAsState()
    val focusManager = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    val fieldFocused = remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val window = LocalWindowInfo.current
    val keys = remember(view, keyboard, focusManager) { DrawerKeyboard(view, keyboard, focusManager) }
    val keyboardOnOpen by rememberUpdatedState(vm.drawerKeyboard.collectAsState().value)
    val letterBar by vm.drawerLetterBar.collectAsState()
    val searchPosition by vm.drawerSearchPosition.collectAsState()
    val fromBottom = searchPosition == DrawerSearchPosition.BOTTOM
    val resultsFromBottom by rememberUpdatedState(fromBottom)
    val webFailedMessage = stringResource(R.string.search_web_failed)
    val copiedMessage = stringResource(R.string.search_calc_copied)

    var selected by rememberSaveable { mutableStateOf(DrawerTab.ALL) }
    // The custom tab showing (its id), over the All or Work [selected] underneath; null for those.
    var selectedCustom by rememberSaveable { mutableStateOf<String?>(null) }
    val allGrid = rememberLazyGridState()
    val workGrid = rememberLazyGridState()
    val customGrid = rememberLazyGridState()
    var heightPx by remember { mutableIntStateOf(1) }
    val closeAll = remember(state, allGrid, keys) { CloseDragConnection(state, allGrid, keys) { heightPx } }
    val closeWork = remember(state, workGrid, keys) { CloseDragConnection(state, workGrid, keys) { heightPx } }
    val closeCustom = remember(state, customGrid, keys) { CloseDragConnection(state, customGrid, keys) { heightPx } }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val launchFailedMessage = stringResource(R.string.launch_failed)
    val onLaunchFailed: () -> Unit = {
        scope.launch { snackbar.showSnackbar(launchFailedMessage) }
    }
    val needsHomeMessage = stringResource(R.string.work_toggle_needs_home)
    val workGoneMessage = stringResource(R.string.work_profile_gone)
    val onWorkToggled: (WorkToggleResult) -> Unit = { result ->
        val message = when (result) {
            WorkToggleResult.NOT_ALLOWED -> needsHomeMessage
            WorkToggleResult.GONE -> workGoneMessage
            // The system shows the work challenge itself; the tab updates once the profile resumes.
            WorkToggleResult.OK, WorkToggleResult.CREDENTIALS_PENDING -> null
        }
        if (message != null) scope.launch { snackbar.showSnackbar(message) }
    }

    val resultsGrid = rememberLazyGridState()
    val closeResults = remember(state, resultsGrid, keys) {
        CloseDragConnection(state, resultsGrid, keys, reversed = { resultsFromBottom }) { heightPx }
    }

    // Reopen at the top of the All tab, with an empty field.
    LaunchedEffect(visible) {
        if (!visible) {
            selected = DrawerTab.ALL
            selectedCustom = null
            field.clearText()
            focusManager.clearFocus(force = true)
            allGrid.scrollToItem(0)
            workGrid.scrollToItem(0)
            customGrid.scrollToItem(0)
        }
    }
    // A drawer folder opening puts the keyboard away, as the card takes the middle of the screen.
    LaunchedEffect(state, keys) {
        snapshotFlow { state.drawerFolder != null }.collect { open -> if (open && fieldFocused.value) keys.hide() }
    }
    LaunchedEffect(field, vm) { snapshotFlow { field.text.toString() }.collect { vm.drawerQuery.value = it } }
    // The shortcuts are indexed the first time the drawer opens.
    LaunchedEffect(visible) { if (visible) vm.searchShortcutsWanted() }
    // Settled open, with the setting on: the field takes focus and the keyboard comes up. Never while it is dragged;
    // and as soon as it starts to close (a close, a drag, an app dragged to home), the keyboard goes.
    LaunchedEffect(state, focus, keys) {
        snapshotFlow { state.drawerSettledOpen }.collectLatest { settled ->
            when {
                settled && keyboardOnOpen -> raiseKeyboard(focus, keyboard, window, view)
                !settled && fieldFocused.value -> keys.hide()
            }
        }
    }
    val searching = field.text.isNotBlank()
    val onSearchWeb: (String) -> Unit = { query ->
        if (!runner.run(Action.SearchWeb(query))) scope.launch { snackbar.showSnackbar(webFailedMessage) }
    }
    val onHandOff: (String) -> Unit = { query -> runner.run(Action.OpenSearch(query)) }

    Box(Modifier.fillMaxSize().onSizeChanged { heightPx = it.height.coerceAtLeast(1) }) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (if (backdrop.themed) SCRIM_ALPHA else 1f) * state.drawerProgress }
                // Over the wallpaper the backdrop's own wash (a dim, or a light veil under dark text), fading in as the
                // drawer rises, takes the scrim's place.
                .background(if (backdrop.themed) MaterialTheme.colorScheme.scrim else Color(backdrop.washArgb)),
        )
        Surface(
            // No surface of its own over the wallpaper: the apps sit straight on the backdrop.
            color = if (backdrop.themed) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
            modifier = Modifier
                .fillMaxSize()
                .testTag(DRAWER_TAG)
                .graphicsLayer {
                    translationY = (1f - state.drawerProgress) * size.height
                    alpha = if (state.drawerProgress > 0f) 1f else 0f
                },
        ) {
            // The keyboard's room is the column's: with the field at the bottom, it sits right over the keyboard.
            Column(Modifier.statusBarsPadding().navigationBarsPadding().imePadding()) {
                val tab = model?.let { resolveTab(selected, it) }
                LaunchedEffect(tab) { vm.drawerTab.value = tab ?: DrawerTab.ALL }
                // A custom tab that was deleted meanwhile falls back to the tab under it.
                val custom = pages?.tabs?.firstOrNull { it.id == selectedCustom }
                LaunchedEffect(custom?.id) {
                    vm.drawerGroups.customTab.value = custom?.id
                    customGrid.scrollToItem(0)
                }
                // Only A to Z has letters to jump to: in the other sorts the grids take the whole width (L11).
                val shownLetterBar = letterBar && pages?.sort?.hasSections != false
                // The filter's results arrive a moment behind the field and the tabs. While typing in one tab, the
                // tiles for the keystroke before stay until this one's land (the grid isn't torn down and rebuilt on
                // each key); another tab, or a cleared field, shows no stale tiles.
                val lastShown = remember { arrayOfNulls<SearchResults<AppEntry>>(1) }
                val current = if (custom != null) {
                    tabResults.forTyping(field.text.toString(), custom.id, lastShown[0])
                } else {
                    results.forTyping(field.text.toString(), tab ?: DrawerTab.ALL, lastShown[0])
                }
                lastShown[0] = current
                // The search field, and the settings button at the end: the top row, or the bottom one (Settings ›
                // Drawer), which has the same room above and below it, so it sits in the middle of its band.
                val searchRow: @Composable () -> Unit = {
                    Row(
                        Modifier.fillMaxWidth().padding(
                            start = 16.dp,
                            end = 4.dp,
                            top = if (fromBottom) BottomBarPadding else 8.dp,
                            bottom = if (fromBottom) BottomBarPadding else 4.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SearchField(
                            state = field,
                            placeholder = stringResource(R.string.drawer_search_hint),
                            onSearch = {
                                val text = field.text.toString()
                                val enter = if (custom != null) vm.drawerGroups.enterFor(text, custom.id, web) else vm.enterFor(text, tab ?: DrawerTab.ALL)
                                when (val action = enter) {
                                    is EnterAction.Launch -> if (!runner.run(Action.LaunchApp(action.item.key))) onLaunchFailed()
                                    // With PocketSearch the results end in its row, not the web's, so Enter only launches.
                                    is EnterAction.Web -> if (!handOff) onSearchWeb(action.query)
                                    null -> Unit
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag(DRAWER_SEARCH_TAG)
                                .onFocusChanged { fieldFocused.value = it.isFocused },
                            focusRequester = focus,
                            // Parked below the screen, the drawer's field takes no focus (a hardware keyboard's Tab).
                            enabled = visible,
                        )
                        IconButton(
                            onClick = { runner.run(Action.OpenSettings()) },
                            modifier = Modifier.testTag(DRAWER_SETTINGS_TAG),
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.drawer_settings))
                        }
                    }
                }
                if (!fromBottom) searchRow()
                // The All | Work tabs when there is a work profile, and the custom tabs after them (L11); the filter
                // searches the tab that is showing.
                val customTabs = pages?.tabs.orEmpty()
                if ((model?.work != null || customTabs.isNotEmpty()) && tab != null) {
                    DrawerTabRow(
                        work = model?.work != null,
                        tabs = customTabs,
                        selected = tab,
                        custom = custom?.id,
                        onSelect = {
                            selected = it
                            selectedCustom = null
                        },
                        onSelectCustom = { selectedCustom = it },
                    )
                }
                model?.let { m ->
                    val shown = pages
                    Box(Modifier.weight(1f)) {
                        when {
                            searching && current == null -> Unit
                            searching -> FilteredTab(
                                results = current ?: results,
                                appLabels = remember(m) { (m.all + m.work.orEmpty()).associate { it.key to it.label } },
                                columns = columns,
                                gridState = resultsGrid,
                                vm = vm,
                                webAvailable = web,
                                handOff = handOff,
                                onSearchWeb = onSearchWeb,
                                onHandOff = onHandOff,
                                onCopied = { scope.launch { snackbar.showSnackbar(copiedMessage) } },
                                onLaunchFailed = onLaunchFailed,
                                closeDrag = closeResults,
                                letterBar = shownLetterBar,
                                fromBottom = fromBottom,
                            )
                            shown == null -> Unit
                            custom != null -> CustomTabGrid(custom, m.workPaused, columns, customGrid, vm, onLaunchFailed, closeCustom, shownLetterBar)
                            (tab ?: DrawerTab.ALL) == DrawerTab.ALL -> AllTab(m, shown.all, columns, recentKeys, showHint, allGrid, vm, onLaunchFailed, closeAll, shownLetterBar)
                            else -> shown.work?.let { work ->
                                WorkTab(m, work, columns, workGrid, vm, onLaunchFailed, onWorkToggled, closeWork, Modifier.fillMaxSize(), shownLetterBar)
                            }
                        }
                        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                    }
                }
                // Before the drawer's apps have loaded the grid isn't there: the field still sits at the bottom.
                if (fromBottom) {
                    if (model == null) Box(Modifier.weight(1f))
                    searchRow()
                }
            }
            // L11: a drawer folder opens in place, over the grid.
            DrawerFolderLayer(state, pages?.all, vm.newApps.collectAsState().value, onLaunchFailed)
        }
    }
}

@Composable
private fun AllTab(
    model: DrawerModel,
    page: DrawerPage,
    columns: Int,
    recentKeys: List<AppKey>,
    showHint: Boolean,
    gridState: LazyGridState,
    vm: HomeViewModel,
    onLaunchFailed: () -> Unit,
    closeDrag: NestedScrollConnection,
    letterBar: Boolean,
) {
    val byKey = remember(model) { (model.all + model.work.orEmpty()).associateBy { it.key } }
    val recents = remember(recentKeys, byKey) { recentKeys.mapNotNull { byKey[it] } }
    val headers = remember(recents, showHint) { GridHeaders(recents = recents, showUsageHint = showHint) }
    AppGrid(
        items = page.items,
        columns = columns,
        sections = page.sections,
        gridState = gridState,
        vm = vm,
        onLaunchFailed = onLaunchFailed,
        nestedScroll = closeDrag,
        modifier = Modifier.fillMaxSize(),
        headers = headers,
        // L15: the Hidden apps and Private space containers end the All tab.
        footer = lockedPlacesFooter(vm, columns, onLaunchFailed),
        letterBar = letterBar,
    )
}

/**
 * The drawer filtered by its field: the calculator's answer, the tab's matching apps as tiles, best first, or a line
 * saying nothing matched; then "Search with PocketSearch" while it is installed and chosen ([handOff]), otherwise
 * "Search the web" (when an app handles it). [fromBottom] (the field at the bottom) lines them up from the bottom, in
 * the same order upward: the calculator's answer, or the best matches, right over the field.
 */
@Composable
private fun FilteredTab(
    results: SearchResults<io.github.ninock.pocketlauncher.core.apps.AppEntry>,
    appLabels: Map<AppKey, String>,
    columns: Int,
    gridState: LazyGridState,
    vm: HomeViewModel,
    webAvailable: Boolean,
    handOff: Boolean,
    onSearchWeb: (String) -> Unit,
    onHandOff: (String) -> Unit,
    onCopied: () -> Unit,
    onLaunchFailed: () -> Unit,
    closeDrag: NestedScrollConnection,
    letterBar: Boolean,
    fromBottom: Boolean,
) {
    val apps = remember(results) { results.apps.map { DrawerItem.App(it.item) } }
    // The list starts again at the top for every new query.
    LaunchedEffect(results.query) { gridState.scrollToItem(0) }
    val calculation = results.calculation
    val headers = GridHeaders(
        card = when {
            calculation != null -> { { CalculationRow(results.query, calculation, onCopied, Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large)) } }
            apps.isEmpty() && results.shortcuts.isEmpty() -> { { NoMatches(results.webQuery) } }
            else -> null
        },
    )
    val webRow: (@Composable () -> Unit)? = when {
        handOff -> {
            { PocketSearchRow(results.webQuery, onClick = { onHandOff(results.webQuery) }, modifier = Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large)) }
        }
        webAvailable -> {
            { WebSearchRow(results.webQuery, onClick = { onSearchWeb(results.webQuery) }, modifier = Modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.large)) }
        }
        else -> null
    }
    // The shortcuts that match (L10) and then "Search the web", under the apps; lined up from the bottom, the same order
    // read upward: the best shortcut next to the apps, the web row last.
    val footer: (@Composable () -> Unit)? = if (webRow == null && results.shortcuts.isEmpty()) {
        null
    } else {
        {
            Column {
                if (fromBottom) webRow?.invoke()
                (if (fromBottom) results.shortcuts.asReversed() else results.shortcuts).forEach { hit ->
                    key(hit.item.entry.run { "$packageName/$id#$userSerial" }) {
                        ShortcutRow(hit, appLabels[hit.item.entry.app].orEmpty(), onLaunchFailed, Modifier.padding(horizontal = 8.dp))
                    }
                }
                if (!fromBottom) webRow?.invoke()
            }
        }
    }
    AppGrid(
        items = apps,
        columns = columns,
        sections = emptyList(),
        gridState = gridState,
        vm = vm,
        onLaunchFailed = onLaunchFailed,
        nestedScroll = closeDrag,
        modifier = Modifier.fillMaxSize(),
        headers = headers,
        footer = footer,
        // The filtered list has no letters to jump to; it keeps the same width as the tab it filters.
        letterBar = letterBar,
        fromBottom = fromBottom,
    )
}

@Composable
private fun NoMatches(query: String) {
    Text(
        stringResource(R.string.search_no_apps, query),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/**
 * The keyboard as the drawer sees it: whether it is up, read from the window's insets when asked (so nothing recomposes
 * for it), and putting it away with the field's focus.
 */
private class DrawerKeyboard(
    private val view: View,
    private val keyboard: SoftwareKeyboardController?,
    private val focusManager: FocusManager,
) {
    val isUp: Boolean get() = imeShowing(view)

    fun hide() {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }
}

/**
 * Turns a downward drag on a grid already at its top into a drawer close drag. While that drag is live it also
 * takes upward movement, so the drawer follows the finger back up before the grid scrolls. With the keyboard up, the
 * same swipe closes the drawer straight away (the owner's call, over H1's keyboard-first swipe): the keyboard goes as
 * the drawer starts to close. A [reversed] grid (lined up from the bottom) is at its top when it can't scroll on toward
 * its end, which lies above.
 */
private class CloseDragConnection(
    private val state: HomeState,
    private val grid: LazyGridState,
    private val keys: DrawerKeyboard,
    private val reversed: () -> Boolean = { false },
    private val heightPx: () -> Int,
) : NestedScrollConnection {
    private var token: Int? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        val dy = available.y
        val current = token
        val height = heightPx()
        if (current != null) {
            // A live close drag: follow down-moves, and up-moves only until the drawer is fully open again.
            if (dy < 0f) {
                if (state.drawerProgress >= 1f) {
                    token = null
                    return Offset.Zero
                }
                val consumed = max(dy, -(1f - state.drawerProgress) * height)
                state.dragDrawerBy(-consumed / height, current)
                return Offset(0f, consumed)
            }
            if (dy > 0f) state.dragDrawerBy(-dy / height, current)
            return Offset(0f, dy.coerceAtLeast(0f))
        }
        val atTop = if (reversed()) {
            !grid.canScrollForward
        } else {
            grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0
        }
        if (dy <= 0f || !atTop) return Offset.Zero
        // The drawer starts to close: the keyboard goes now, in this same swipe (the drawer's effect would also put it
        // away a frame later, as the drawer stops being settled open).
        if (keys.isUp) keys.hide()
        val gesture = state.beginDrag().also { token = it }
        state.dragDrawerBy(-dy / height, gesture)
        return Offset(0f, dy)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val gesture = token ?: return Velocity.Zero
        token = null
        state.settleDrawer(-available.y / heightPx(), gesture)
        return available
    }
}
