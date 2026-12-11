package io.github.ninock.pocketlauncher.home

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.HomeActionRunner
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.HomeGesture
import io.github.ninock.pocketlauncher.core.gestures.HomeSwipe
import io.github.ninock.pocketlauncher.core.gestures.LEFT_EDGE_DP
import io.github.ninock.pocketlauncher.core.gestures.LEFT_EDGE_EXCLUSION_DP
import io.github.ninock.pocketlauncher.core.gestures.SwipeContext
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.gestures.SwipeOwner
import io.github.ninock.pocketlauncher.core.gestures.TwoFingerMove
import io.github.ninock.pocketlauncher.core.gestures.downSwipeFires
import io.github.ninock.pocketlauncher.core.gestures.iconSwipeFires
import io.github.ninock.pocketlauncher.core.gestures.resolveHomeSwipe
import io.github.ninock.pocketlauncher.core.gestures.swipeDownGesture
import io.github.ninock.pocketlauncher.core.gestures.widgetMayKeepSwipe
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarPosition
import io.github.ninock.pocketlauncher.drawer.DrawerLayer
import io.github.ninock.pocketlauncher.focus.FocusChip
import io.github.ninock.pocketlauncher.focus.FocusPausedDialog
import io.github.ninock.pocketlauncher.home.drag.DragController
import io.github.ninock.pocketlauncher.home.drag.DragOverlay
import io.github.ninock.pocketlauncher.home.drag.dragInput
import io.github.ninock.pocketlauncher.home.folder.FolderLayer
import io.github.ninock.pocketlauncher.home.folder.homeAlphaUnderFolder
import io.github.ninock.pocketlauncher.home.menu.MenuLayer
import io.github.ninock.pocketlauncher.home.search.SearchLayer
import io.github.ninock.pocketlauncher.home.searchbar.RunWhileStarted
import io.github.ninock.pocketlauncher.home.searchbar.SearchBarItemsRow
import io.github.ninock.pocketlauncher.home.widget.WidgetPickerLayer
import io.github.ninock.pocketlauncher.home.widget.WidgetResizeLayer
import io.github.ninock.pocketlauncher.notifications.LocalNotificationDots
import io.github.ninock.pocketlauncher.notifications.rememberNotificationDotSource
import io.github.ninock.pocketlauncher.onboarding.OnboardingLayer
import io.github.ninock.pocketlauncher.panel.PANEL_HOME_SHIFT
import io.github.ninock.pocketlauncher.panel.PanelController
import io.github.ninock.pocketlauncher.panel.PanelLayer
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import io.github.ninock.pocketlauncher.ui.theme.Motion
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter

const val HOME_ROOT_TAG = "home_root"

/**
 * The whole home window, one Compose tree (spec §6.2): the workspace, the drawer above it, then the open folder, the
 * widget picker, built-in search, the menu and the drag overlay, and the in-tree prompts and snackbar. Every action
 * runs through one [ActionRunner] (the window's own unless [runner] is given), provided as [LocalActionRunner]; every
 * interaction through one [HomeController] with its [DragController], provided as [LocalHomeController].
 *
 * The root's gesture arbiter observes the Initial pass: the drag controller first (it owns the stream only from a long
 * press on), then the swipes (`:core`'s resolveHomeSwipe, spec §5.5): up opens the drawer, which follows the finger;
 * down opens the notifications or search, as set, once the finger has gone [downSwipeFires]'s distance; right on the
 * first page or from the left edge pulls the left panel in, following the finger (spec §5.4; home fades and the
 * wallpaper dims as it comes); sideways otherwise stays with the pager. The left edge is kept from the system's back
 * gesture where Android allows it, while nothing is open over home. A swipe that starts on a
 * widget goes to the widget when its content scrolled, or can scroll for it (`:core`'s keepingScrolls and
 * swipeOwnerOverWidget: any vertical scroll keeps up and down swipes, sideways the way the finger moves): the root
 * then declines, and the widget takes the rest of the gesture, so the pager doesn't page on it either. A double tap on
 * empty space locks the screen when set (in the workspace).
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
    // Starts as true so the card never flashes before DataStore has answered. The flow is made once, not on every
    // recomposition (a new flow would restart the collection).
    val askedFlow = remember(settings) { settings.flow(Prefs.HomeRoleAsked) }
    val asked by askedFlow.collectAsState(initial = true)
    val markAsked: () -> Unit = viewModel::markHomeRoleAsked
    val onboardingDone by viewModel.onboardingDone.collectAsStateWithLifecycle()
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRoleHeldChanged(it.resultCode == Activity.RESULT_OK || HomeRole.isHeld(context))
    }
    var heightPx by remember { mutableIntStateOf(1) }
    var widthPx by remember { mutableIntStateOf(1) }
    val gesture = remember { IntArray(1) }
    // The swipe the arbiter claimed (and its way), how far down it has gone, and whether its action has run.
    val claimed = remember { arrayOfNulls<HomeSwipe>(1) }
    val claimedWay = remember { arrayOfNulls<SwipeDirection>(1) }
    // L18: which swipe-down gesture a claimed swipe down runs, by the half of home it began on.
    val downGesture = remember { arrayOf(HomeGesture.SWIPE_DOWN) }
    val travel = remember { FloatArray(1) }
    val fired = remember { BooleanArray(1) }
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val actions = runner ?: remember(state, viewModel, view) { HomeActionRunner(context, view, state, viewModel) }
    val model by viewModel.home.collectAsStateWithLifecycle()
    val look by viewModel.look.collectAsStateWithLifecycle()
    val labelStyle = remember(wallpaperDarkText) { HomeLabelStyle.forWallpaper(wallpaperDarkText) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val flight = Motion.dragFlight<androidx.compose.ui.geometry.Offset>()
    val lift = Motion.dragLift<Float>()
    val controller = remember(state, viewModel, actions) {
        HomeController(state, viewModel, actions, scope, snackbar, resources).also {
            it.drag = DragController(scope, state, density, haptics, it, flight, lift)
        }
    }
    val panel = remember(state, viewModel, controller, actions) { PanelController(state, viewModel, controller, actions, scope) }

    // Once the drawer has settled open, not on its first drag frame: the usage read stays out of the open animation,
    // and a menu or search opening and closing over the drawer doesn't read again.
    LaunchedEffect(state.drawerSettledOpen) { if (state.drawerSettledOpen) viewModel.onDrawerOpened() }
    LaunchedEffect(viewModel, snackbar, resources) {
        viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it.text, *it.args.toTypedArray())) }
    }
    // Edit mode having gone (Back, HOME, a tap on a page: the leave has run out, not merely begun, so a turnaround
    // keeps the pages just added) removes the pages left empty.
    LaunchedEffect(state, controller) {
        snapshotFlow { Layer.EDIT in state.layers.layers }.drop(1).filter { !it }.collect { controller.onEditModeClosed() }
    }
    val appsLabel = stringResource(R.string.a11y_apps)
    val panelLabel = stringResource(R.string.a11y_panel)
    val widgetTouch = viewModel.widgets.host.touch
    val leftEdgePx = with(density) { LEFT_EDGE_DP.dp.toPx() }
    val exclusionPx = with(density) { LEFT_EDGE_EXCLUSION_DP.dp.toPx() }
    val doubleTap by viewModel.gestureAction(HomeGesture.DOUBLE_TAP).collectAsStateWithLifecycle()
    val pageTransition by viewModel.pageTransition.collectAsStateWithLifecycle()
    // L1: every icon in this window reads its notification dot from here; only an icon whose dot changes recomposes.
    val notificationDots = rememberNotificationDotSource(viewModel.notificationDots.collectAsStateWithLifecycle())
    val serviceHint by viewModel.serviceHint.collectAsStateWithLifecycle()
    // L16: Focus is read again whenever home is shown and every minute while it is (never in the background).
    val focus = viewModel.focus
    val focusStatus by focus.status.collectAsStateWithLifecycle()
    RunWhileStarted(focus) { focus.tickWhileShown() }
    // I1: where the search bar sits and what it shows; the hints follow it to the top or the bottom.
    val bar by viewModel.searchBar.look.collectAsStateWithLifecycle()
    val barAtTop = bar?.position == SearchBarPosition.TOP && (look ?: HomeLook()).searchPillVisible
    val hintPlace = if (barAtTop) {
        Modifier.statusBarsPadding().padding(16.dp)
    } else {
        Modifier.navigationBarsPadding().padding(16.dp)
    }
    val hintAlignment = if (barAtTop) Alignment.TopCenter else Alignment.BottomCenter

    CompositionLocalProvider(
        LocalActionRunner provides actions,
        LocalHomeController provides controller,
        LocalLabelScale provides (look ?: HomeLook()).labelScale,
        LocalNotificationDots provides notificationDots,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged {
                    heightPx = it.height.coerceAtLeast(1)
                    widthPx = it.width.coerceAtLeast(1)
                }
                .semantics {
                    // The drawer and the panel without the swipes: a screen reader's ways in (not under the first-run
                    // flow, which covers home).
                    customActions = if (Layer.ONBOARDING in state.layers.layers) {
                        emptyList()
                    } else {
                        listOf(
                            CustomAccessibilityAction(appsLabel) { actions.run(Action.OpenDrawer) },
                            CustomAccessibilityAction(panelLabel) { actions.run(Action.OpenPanel) },
                        )
                    }
                }
                // The left edge's swipe opens the panel: keep the system's back gesture off a stretch of it (Android
                // allows 200 dp per edge), while nothing is open over home.
                .then(
                    if (state.layers.top == null) {
                        Modifier.systemGestureExclusion { coordinates ->
                            val middle = coordinates.size.height / 2f
                            Rect(0f, middle - exclusionPx / 2f, leftEdgePx, middle + exclusionPx / 2f)
                        }
                    } else {
                        Modifier
                    },
                )
                // First the drag controller: from a long press on it owns the stream, so nothing below sees a drag.
                .dragInput(controller.drag)
                .homeGestures(
                    onClaim = { direction, start ->
                        // L7: a vertical swipe that starts on a widget stack shows its next or previous widget, over
                        // home's own swipe and its widgets' scrolling.
                        val nothingOver = state.layers.top == null && !controller.drag.ownsPointer
                        if (nothingOver && state.allows(HomeAction.STACK_SWIPE) && controller.stacks.claim(direction, start)) {
                            claimed[0] = HomeSwipe.NONE
                            return@homeGestures true
                        }
                        val fromLeftEdge = start.x <= leftEdgePx
                        val panelAvailable = actions.supports(Action.OpenPanel)
                        // A widget that scrolls that way keeps the gesture; not the left edge's swipe right (the panel's).
                        if (widgetMayKeepSwipe(direction, fromLeftEdge, panelAvailable) && widgetTouch.owner(direction) == SwipeOwner.WIDGET) {
                            widgetTouch.handOver()
                            return@homeGestures false
                        }
                        val swipe = resolveHomeSwipe(
                            direction,
                            SwipeContext(
                                layerOpen = state.layers.top != null,
                                dragging = controller.drag.ownsPointer,
                                onFirstPage = controller.pager?.canScrollBackward == false,
                                fromLeftEdge = fromLeftEdge,
                                panelAvailable = panelAvailable,
                                icon = controller.pressedSwipes,
                            ),
                        )
                        if (swipe == HomeSwipe.NONE) return@homeGestures false
                        claimed[0] = swipe
                        claimedWay[0] = direction
                        downGesture[0] = swipeDownGesture(start.x, widthPx.toFloat())
                        gesture[0] = state.beginDrag()
                        travel[0] = 0f
                        fired[0] = false
                        true
                    },
                    onDrag = { delta ->
                        if (controller.stacks.claimed) controller.stacks.drag(delta.y)
                        when (claimed[0]) {
                            HomeSwipe.DRAWER -> state.dragDrawerBy(-delta.y / heightPx, gesture[0])
                            // The panel follows the finger in from the left.
                            HomeSwipe.PANEL -> state.dragPanelBy(delta.x / widthPx, gesture[0])
                            HomeSwipe.SWIPE_DOWN -> {
                                travel[0] += delta.y
                                if (!fired[0] && downSwipeFires(travel[0], touchSlop) && state.isCurrent(gesture[0])) {
                                    fired[0] = true
                                    controller.runGesture(viewModel.gestureAction(downGesture[0]).value)
                                }
                            }
                            // L6: the pressed icon's own action that way.
                            HomeSwipe.ICON -> {
                                travel[0] += delta.y
                                val way = claimedWay[0]
                                if (way != null && !fired[0] && iconSwipeFires(way, travel[0], touchSlop) && state.isCurrent(gesture[0])) {
                                    fired[0] = true
                                    controller.runIconSwipe(way)
                                }
                            }
                            else -> Unit
                        }
                    },
                    onRelease = {
                        if (controller.stacks.claimed) controller.stacks.release(it.y)
                        when (claimed[0]) {
                            HomeSwipe.DRAWER -> state.settleDrawer(-it.y / heightPx, gesture[0])
                            HomeSwipe.PANEL -> state.settlePanel(it.x / widthPx, gesture[0])
                            else -> Unit
                        }
                    },
                    onStart = { pointer ->
                        widgetTouch.onGestureStart()
                        controller.onGestureStart(pointer)
                    },
                    // L6: two fingers on home's empty space or its icons, when a two-finger gesture has an action;
                    // never on a widget (either finger), over anything open, or during a drag.
                    onSecondFinger = {
                        state.layers.top == null && !controller.drag.ownsPointer && !widgetTouch.onWidget &&
                            TwoFingerMove.entries.mapNotNull { it.gesture }.any { viewModel.gestureAction(it).value != GestureAction.None }
                    },
                    onTwoFingers = { move ->
                        val twoFingers = move.gesture
                        if (twoFingers != null && state.layers.top == null) controller.runGesture(viewModel.gestureAction(twoFingers).value)
                    },
                ),
        ) {
            // Everything of home below the first-run flow; hidden from screen readers while the flow covers it.
            val onboardingShown by remember(state) { derivedStateOf { Layer.ONBOARDING in state.layers.layers } }
            Box(Modifier.fillMaxSize().then(if (onboardingShown) Modifier.clearAndSetSemantics {} else Modifier)) {
                // The home content fades out as the drawer rises, as the panel comes in (giving way to the right), or
                // as a large folder opens full screen (only the wallpaper, blurred, is left under it).
                val barItems = bar?.items.orEmpty()
                HomeWorkspace(
                    // Nothing is laid out until the real settings are in, so the first page shown is the default page
                    // and the search bar is where it belongs; nor before the lock is known, so a long press in the first
                    // moments after a cold start can't open edit mode on a locked home.
                    model = model.takeIf { look != null && bar != null && state.lockKnown },
                    look = look ?: HomeLook(),
                    state = state,
                    labelStyle = labelStyle,
                    onGridArea = viewModel::onGridArea,
                    onLaunchFailed = { viewModel.say(R.string.launch_failed) },
                    doubleTap = doubleTap,
                    barPosition = bar?.position ?: SearchBarPosition.BOTTOM,
                    barItems = if (barItems.isEmpty() && !focusStatus.active) {
                        null
                    } else { anchor ->
                        // The Focus indicator comes first; in edit mode, like the items, it is empty space.
                        if (focusStatus.active) {
                            FocusChip(focusStatus.untilMillis) {
                                if (state.editMode) state.exitEditMode() else actions.run(Action.OpenSettings(SettingsSection.FOCUS))
                            }
                        }
                        if (barItems.isNotEmpty()) SearchBarItemsRow(barItems, anchor, state, viewModel, actions)
                    },
                    pageTransition = pageTransition,
                    modifier = Modifier.graphicsLayer {
                        val panelIn = state.homePanelProgress
                        alpha = (1f - state.drawerProgress) * (1f - panelIn) * state.homeAlphaUnderFolder()
                        translationX = panelIn * PANEL_HOME_SHIFT * size.width
                    },
                )
                // A layer of its own over home, never a page of the pager; below the drawer and everything opened over
                // it.
                PanelLayer(state, panel, widgetTouch)
                DrawerLayer(state, viewModel)
                FolderLayer(
                    controller,
                    model,
                    iconSize = (look ?: HomeLook()).iconSizeDp.dp,
                    showLabels = (look ?: HomeLook()).showLabels,
                )
                WidgetPickerLayer(controller)
                // Above the drawer (spec §5.3: it opens over it); opening it closes a menu or folder first.
                SearchLayer(state, viewModel)
                MenuLayer(state)
                FocusPausedDialog(focus) { prompt -> if (!actions.run(prompt.then)) viewModel.say(R.string.launch_failed) }
                // Above the menu: after a long press the widget's handles show with its menu and can be dragged at
                // once.
                WidgetResizeLayer(controller, model)
                DragOverlay(controller.drag)
                val hint = serviceHint
                if (hint != null && state.layers.top == null) {
                    ServiceHintCard(
                        need = hint,
                        onTurnOn = {
                            viewModel.dismissServiceHint()
                            if (!actions.run(Action.OpenAccessibilitySettings)) viewModel.say(R.string.settings_no_app)
                        },
                        onDismiss = viewModel::dismissServiceHint,
                        modifier = Modifier.align(hintAlignment).then(hintPlace),
                    )
                } else if (!roleHeld && !asked && onboardingDone == true && state.layers.top == null) {
                    // The "Just once" safety: home picked once from the system's chooser, after a first-run flow that
                    // never asked for the role (skipped before its home-app step), offers it once more.
                    RolePromptCard(
                        onMakeDefault = {
                            markAsked()
                            request.launch(HomeRole.requestIntent(context))
                        },
                        onDismiss = markAsked,
                        modifier = Modifier.align(hintAlignment).then(hintPlace),
                    )
                }
            }
            // The first-run flow, over everything but the messages (spec §5.1).
            OnboardingLayer(
                state = state,
                viewModel = viewModel,
                roleHeld = roleHeld,
                onRequestRole = {
                    markAsked()
                    request.launch(HomeRole.requestIntent(context))
                },
            )
            // Above the keyboard too, so search's messages are seen.
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 88.dp))
        }
    }
}
