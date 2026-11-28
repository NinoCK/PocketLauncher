package io.github.ninock.pocketlauncher.drawer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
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
import io.github.ninock.pocketlauncher.core.drawer.DrawerModel
import io.github.ninock.pocketlauncher.core.drawer.DrawerTab
import io.github.ninock.pocketlauncher.core.drawer.resolveTab
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel
import kotlinx.coroutines.launch
import kotlin.math.max

const val DRAWER_TAG = "drawer"
const val DRAWER_SETTINGS_TAG = "drawer_settings"

private const val SCRIM_ALPHA = 0.32f

/**
 * The app drawer, pulled up over home by [HomeState.drawerProgress]. It stays composed while closed, parked
 * below the screen and invisible, so opening never waits on composition.
 */
@Composable
fun DrawerLayer(state: HomeState, vm: HomeViewModel) {
    val model by vm.drawer.collectAsState()
    val columns by vm.drawerColumns.collectAsState()
    val recentKeys by vm.recents.collectAsState()
    val showHint by vm.showUsageHint.collectAsState()
    val visible by remember(state) { derivedStateOf { state.drawerProgress > 0f } }
    val runner = LocalActionRunner.current

    var selected by rememberSaveable { mutableStateOf(DrawerTab.ALL) }
    val allGrid = rememberLazyGridState()
    val workGrid = rememberLazyGridState()
    var heightPx by remember { mutableIntStateOf(1) }
    val closeAll = remember(state, allGrid) { CloseDragConnection(state, allGrid) { heightPx } }
    val closeWork = remember(state, workGrid) { CloseDragConnection(state, workGrid) { heightPx } }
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

    // Reopen at the top of the All tab.
    LaunchedEffect(visible) {
        if (!visible) {
            selected = DrawerTab.ALL
            allGrid.scrollToItem(0)
            workGrid.scrollToItem(0)
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { heightPx = it.height.coerceAtLeast(1) }) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = SCRIM_ALPHA * state.drawerProgress }
                .background(MaterialTheme.colorScheme.scrim),
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
            modifier = Modifier
                .fillMaxSize()
                .testTag(DRAWER_TAG)
                .graphicsLayer {
                    translationY = (1f - state.drawerProgress) * size.height
                    alpha = if (state.drawerProgress > 0f) 1f else 0f
                },
        ) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                val tab = model?.let { resolveTab(selected, it) }
                // The top row: the All | Work tabs when there is a work profile, and the settings button at the end.
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (model?.work != null && tab != null) {
                            PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = Color.Transparent) {
                                Tab(
                                    selected = tab == DrawerTab.ALL,
                                    onClick = { selected = DrawerTab.ALL },
                                    text = { Text(stringResource(R.string.drawer_tab_all)) },
                                )
                                Tab(
                                    selected = tab == DrawerTab.WORK,
                                    onClick = { selected = DrawerTab.WORK },
                                    text = { Text(stringResource(R.string.drawer_tab_work)) },
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = { runner.run(Action.OpenSettings()) },
                        modifier = Modifier.testTag(DRAWER_SETTINGS_TAG),
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.drawer_settings))
                    }
                }
                model?.let { m ->
                    Box(Modifier.weight(1f)) {
                        when (tab ?: DrawerTab.ALL) {
                            DrawerTab.ALL -> AllTab(m, columns, recentKeys, showHint, allGrid, vm, onLaunchFailed, closeAll)
                            DrawerTab.WORK -> WorkTab(m, columns, workGrid, vm, onLaunchFailed, onWorkToggled, closeWork, Modifier.fillMaxSize())
                        }
                        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
    }
}

@Composable
private fun AllTab(
    model: DrawerModel,
    columns: Int,
    recentKeys: List<AppKey>,
    showHint: Boolean,
    gridState: LazyGridState,
    vm: HomeViewModel,
    onLaunchFailed: () -> Unit,
    closeDrag: NestedScrollConnection,
) {
    val byKey = remember(model) { (model.all + model.work.orEmpty()).associateBy { it.key } }
    val recents = remember(recentKeys, byKey) { recentKeys.mapNotNull { byKey[it] } }
    val headers = remember(recents, showHint) { GridHeaders(recents = recents, showUsageHint = showHint) }
    AppGrid(
        apps = model.all,
        columns = columns,
        sections = model.allSections,
        gridState = gridState,
        vm = vm,
        onLaunchFailed = onLaunchFailed,
        nestedScroll = closeDrag,
        modifier = Modifier.fillMaxSize(),
        headers = headers,
    )
}

/**
 * Turns a downward drag on a grid already at its top into a drawer close drag. While that drag is live it also
 * takes upward movement, so the drawer follows the finger back up before the grid scrolls.
 */
private class CloseDragConnection(
    private val state: HomeState,
    private val grid: LazyGridState,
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
        val atTop = grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0
        if (dy <= 0f || !atTop) return Offset.Zero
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
