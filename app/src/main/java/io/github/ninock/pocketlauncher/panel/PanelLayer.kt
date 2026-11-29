package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.gestures.SwipeOwner
import io.github.ninock.pocketlauncher.core.gestures.classifySwipe
import io.github.ninock.pocketlauncher.core.gestures.panelCloseSwipe
import io.github.ninock.pocketlauncher.core.panel.PanelTab
import io.github.ninock.pocketlauncher.core.panel.panelTabs
import io.github.ninock.pocketlauncher.core.panel.shownTab
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.widgets.WidgetTouch

const val PANEL_TAG = "panel"

/** Test tag of a panel tab's button: this prefix plus the tab's name (CARDS, NEWS). */
const val PANEL_TAB_TAG_PREFIX = "panel_tab:"

private const val SCRIM_ALPHA = 0.45f

/** How far home moves right as the panel comes in, as a share of the width: it gives way, the wallpaper stays. */
const val PANEL_HOME_SHIFT = 0.12f

/**
 * The left panel (spec §5.4): a layer of its own, never a page of the pager, slid in from the left by
 * [HomeState.panelProgress] while the wallpaper dims under a scrim (home fades as it comes in; see `HomeScreen`). It
 * is composed from the first time it is opened on, and stays parked off-screen while closed, so opening it again never
 * waits on composition.
 *
 * - **Closing:** a swipe left on it follows the finger (Back and HOME close it through [HomeState]). A swipe a child
 *   takes first stays the child's: a list scrolling, the topic chips, a widget that scrolls sideways (D's rule).
 * - **Tabs:** in Both mode, an Expressive connected button pair, Cards and News; the last tab used is remembered.
 * - **Dormant while hidden:** a tab's sources connect only while the panel is in the stack and home's window is
 *   started, and only for the tab shown ([ConnectWhileShown]).
 */
@Composable
fun PanelLayer(state: HomeState, controller: PanelController, widgetTouch: WidgetTouch) {
    val shown = state.panelShown
    var everShown by remember { mutableStateOf(false) }
    SideEffect { if (shown) everShown = true }
    // Shown, and home's window started: what the tabs ask for while shown (thumbnails, the News tab's clock) follows
    // both. Collected plainly, not "with lifecycle", which would stop at STARTED and never see the window stop. The
    // sources themselves are driven by the lifecycle's own callbacks too ([ConnectWhileShown]), since composition is
    // paused while the window is stopped.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val active = shown && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    var widthPx by remember { mutableIntStateOf(1) }
    Box(Modifier.fillMaxSize().onSizeChanged { widthPx = it.width.coerceAtLeast(1) }) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = SCRIM_ALPHA * state.panelProgress }
                .background(MaterialTheme.colorScheme.scrim),
        )
        if (!shown && !everShown) return@Box
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxSize()
                .testTag(PANEL_TAG)
                .graphicsLayer {
                    val p = state.panelProgress
                    translationX = -(1f - p) * size.width
                    alpha = if (p > 0f) 1f else 0f
                    // Its trailing corners round while it slides, and square off once it fills the screen. All four
                    // corners get the radius (the leading ones are off-screen while it slides): a uniform round rect
                    // clips natively, where two-corner shapes would make a path outline (a clipPath on API 29-32)
                    // every frame. Filling the screen, it needs no clip at all.
                    val corner = CornerRadius.toPx() * (1f - p)
                    shape = RoundedCornerShape(corner)
                    clip = p < 1f
                }
                .panelCloseGesture(state, widgetTouch) { widthPx },
        ) {
            PanelContent(controller, active)
        }
    }
}

@Composable
private fun PanelContent(controller: PanelController, active: Boolean) {
    val sources = controller.sources
    val mode by sources.mode.collectAsStateWithLifecycle()
    val news by sources.news.state.collectAsStateWithLifecycle()
    val last by sources.lastTab.collectAsStateWithLifecycle()
    // The tab picked just now, shown at once while the setting is written.
    var picked by remember { mutableStateOf<PanelTab?>(null) }
    val tabs = panelTabs(mode, news.status)
    val tab = shownTab(tabs, picked ?: last)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (tabs.size > 1) {
            PanelTabs(tab) {
                picked = it
                sources.rememberTab(it)
            }
        } else {
            Spacer(Modifier.height(8.dp))
        }
        when (tab) {
            PanelTab.CARDS -> CardsTab(controller, active)
            PanelTab.NEWS -> NewsTab(controller, active)
        }
    }
}

/** Cards | News, as an Expressive connected button pair: the selected one fills, and its corners round fully. */
@Composable
private fun PanelTabs(tab: PanelTab, onSelect: (PanelTab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        PanelTab.entries.forEachIndexed { index, each ->
            val label = stringResource(if (each == PanelTab.CARDS) R.string.panel_tab_cards else R.string.panel_tab_news)
            ToggleButton(
                checked = each == tab,
                onCheckedChange = { onSelect(each) },
                shapes = if (index == 0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.Tab }
                    .testTag(PANEL_TAB_TAG_PREFIX + each.name),
            ) {
                Icon(
                    painterResource(if (each == PanelTab.CARDS) R.drawable.ic_dashboard else R.drawable.ic_newspaper),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(label)
            }
        }
    }
}

/**
 * A swipe left on the open panel closes it, following the finger. It is decided after the panel's children have seen
 * each move (the Main pass): a list that scrolls, the topic chips, a card being dragged, or a widget that took the
 * gesture (its content scrolls sideways, D's rule, or already asked not to be intercepted) keep it. Once claimed, the
 * rest of the gesture is taken first (the Initial pass), so nothing below sees it.
 */
private fun Modifier.panelCloseGesture(state: HomeState, widgetTouch: WidgetTouch, widthPx: () -> Int): Modifier = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        val tracker = VelocityTracker()
        tracker.addPointerInputChange(down)
        var total = Offset.Zero
        var token = -1
        var settled = false
        try {
            while (true) {
                val event = awaitPointerEvent(if (token >= 0) PointerEventPass.Initial else PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                tracker.addPointerInputChange(change)
                val delta = change.position - change.previousPosition
                if (!change.pressed) {
                    if (token >= 0) {
                        change.consume()
                        settled = true
                        state.settlePanel(tracker.calculateVelocity().x / widthPx(), token)
                    }
                    break
                }
                if (token < 0) {
                    // A child took this move: the rest of the gesture is its.
                    if (change.isConsumed) break
                    total += delta
                    val direction = classifySwipe(total.x, total.y, viewConfiguration.touchSlop) ?: continue
                    if (!panelCloseSwipe(direction)) break
                    if (widgetTouch.owner(direction) == SwipeOwner.WIDGET) {
                        widgetTouch.handOver()
                        break
                    }
                    token = state.beginDrag()
                    change.consume()
                    state.dragPanelBy(total.x / widthPx(), token)
                } else {
                    change.consume()
                    state.dragPanelBy(delta.x / widthPx(), token)
                }
            }
        } finally {
            // A claimed swipe whose pointer went missing, or was cancelled: the panel settles where it is.
            if (token >= 0 && !settled) state.settlePanel(0f, token)
        }
    }
}

/**
 * Keeps a panel source connected while [active] (the panel shows what it feeds) and home's window is started: it
 * connects on start and lets go on stop, driven by the lifecycle itself (composition is paused while the window is
 * stopped), so coming back from a settings screen connects again and checks the access it may have been given.
 */
@Composable
internal fun ConnectWhileShown(active: Boolean, source: Any, connect: () -> Unit, disconnect: () -> Unit) {
    if (!active) return
    LifecycleStartEffect(source) {
        connect()
        onStopOrDispose { disconnect() }
    }
}

private val CornerRadius = 28.dp

/** The panel's content below the tabs, edge to edge horizontally; the lists pad themselves. */
internal val PanelSidePadding = 12.dp
