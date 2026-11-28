package io.github.ninock.pocketlauncher.home

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.HomeActionRunner
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.gestures.SwipeOwner
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.drawer.DrawerLayer
import io.github.ninock.pocketlauncher.home.drag.DragController
import io.github.ninock.pocketlauncher.home.drag.DragOverlay
import io.github.ninock.pocketlauncher.home.drag.dragInput
import io.github.ninock.pocketlauncher.home.folder.FolderLayer
import io.github.ninock.pocketlauncher.home.menu.MenuLayer
import io.github.ninock.pocketlauncher.home.widget.WidgetPickerLayer
import io.github.ninock.pocketlauncher.home.widget.WidgetResizeLayer
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

const val HOME_ROOT_TAG = "home_root"

/**
 * The whole home window, one Compose tree (spec §6.2): the workspace, the drawer above it, then the open folder, the
 * menu and the drag overlay, and the in-tree role prompt and snackbar. Every action runs through one [ActionRunner]
 * (the window's own unless [runner] is given), provided as [LocalActionRunner]; every interaction through one
 * [HomeController] with its [DragController], provided as [LocalHomeController].
 *
 * The root's gesture arbiter observes the Initial pass: the drag controller first (it owns the stream only from a long
 * press on), then the swipe-up that opens the drawer. A swipe that starts on a widget goes to the widget when its
 * content scrolls, or can scroll, the way the finger moves (`:core`'s swipeOwnerOverWidget): the root then declines,
 * and the widget takes the rest of the gesture, so the pager doesn't page on it either.
 */
@Composable
fun HomeScreen(
    state: HomeState,
    viewModel: HomeViewModel,
    settings: SettingsStore,
    roleHeld: Boolean,
    wallpaperDarkText: Boolean,
    onRoleHeldChanged: (Boolean) -> Unit,
    runner: ActionRunner? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // Starts as true so the card never flashes before DataStore has answered.
    val asked by settings.flow(Prefs.HomeRoleAsked).collectAsState(initial = true)
    val markAsked: () -> Unit = { scope.launch { if (!settings.set(Prefs.HomeRoleAsked, true)) viewModel.say(R.string.home_save_failed) } }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRoleHeldChanged(it.resultCode == Activity.RESULT_OK || HomeRole.isHeld(context))
    }
    var heightPx by remember { mutableIntStateOf(1) }
    val gesture = remember { IntArray(1) }
    val drawerOpen = state.layers.top == Layer.DRAWER
    val actions = runner ?: remember(state, viewModel, view) { HomeActionRunner(context, view, state, viewModel) }
    val model by viewModel.home.collectAsStateWithLifecycle()
    val look by viewModel.look.collectAsStateWithLifecycle()
    val labelStyle = remember(wallpaperDarkText) { HomeLabelStyle.forWallpaper(wallpaperDarkText) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val flight = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.geometry.Offset>()
    val lift = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val controller = remember(state, viewModel, actions) {
        HomeController(state, viewModel, actions, scope, snackbar, resources).also {
            it.drag = DragController(scope, state, density, haptics, it, flight, lift)
        }
    }

    LaunchedEffect(drawerOpen) { if (drawerOpen) viewModel.onDrawerOpened() }
    LaunchedEffect(viewModel, snackbar, resources) {
        viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it.text, *it.args.toTypedArray())) }
    }
    // Edit mode closing (Back, HOME, a tap on a page) removes the pages left empty.
    LaunchedEffect(state, controller) {
        snapshotFlow { state.editMode }.drop(1).filter { !it }.collect { controller.onEditModeClosed() }
    }
    val appsLabel = stringResource(R.string.a11y_apps)
    val widgetTouch = viewModel.widgets.host.touch

    CompositionLocalProvider(LocalActionRunner provides actions, LocalHomeController provides controller) {
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
                .semantics {
                    // The drawer without the swipe: a screen reader's way in.
                    customActions = listOf(CustomAccessibilityAction(appsLabel) { actions.run(Action.OpenDrawer) })
                }
                // First the drag controller: from a long press on it owns the stream, so nothing below sees a drag.
                .dragInput(controller.drag)
                .homeGestures(
                    // Only upward swipes are claimed: horizontal ones stay with the pager. A widget that scrolls that
                    // way keeps the gesture instead.
                    onClaim = {
                        if (widgetTouch.owner(it) == SwipeOwner.WIDGET) {
                            widgetTouch.handOver()
                            return@homeGestures false
                        }
                        val claim = it == SwipeDirection.UP && state.layers.top == null && !controller.drag.ownsPointer
                        if (claim) gesture[0] = state.beginDrag()
                        claim
                    },
                    onDrag = { state.dragDrawerBy(-it.y / heightPx, gesture[0]) },
                    onRelease = { state.settleDrawer(-it.y / heightPx, gesture[0]) },
                    onStart = widgetTouch::onGestureStart,
                ),
        ) {
            // The home content fades out as the drawer rises.
            HomeWorkspace(
                // Nothing is laid out until the real settings are in, so the first page shown is the default page.
                model = model.takeIf { look != null },
                look = look ?: HomeLook(),
                state = state,
                labelStyle = labelStyle,
                onGridArea = viewModel::onGridArea,
                onLaunchFailed = { viewModel.say(R.string.launch_failed) },
                modifier = Modifier.graphicsLayer { alpha = 1f - state.drawerProgress },
            )
            DrawerLayer(state, viewModel)
            FolderLayer(controller, model, iconSize = (look ?: HomeLook()).iconSizeDp.dp, showLabels = (look ?: HomeLook()).showLabels)
            WidgetPickerLayer(controller)
            MenuLayer(state)
            // Above the menu: after a long press the widget's handles show with its menu and can be dragged at once.
            WidgetResizeLayer(controller, model)
            DragOverlay(controller.drag)
            if (!roleHeld && !asked && state.layers.top == null) {
                RolePromptCard(
                    onMakeDefault = {
                        markAsked()
                        request.launch(HomeRole.requestIntent(context))
                    },
                    onDismiss = markAsked,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(16.dp),
                )
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
        }
    }
}
