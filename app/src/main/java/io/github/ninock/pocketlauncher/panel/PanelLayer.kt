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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.panel.GoogleReach
import io.github.ninock.pocketlauncher.core.panel.PanelPage
import io.github.ninock.pocketlauncher.core.panel.PanelPageEntry
import io.github.ninock.pocketlauncher.core.panel.PanelPages
import io.github.ninock.pocketlauncher.core.panel.PanelStack
import io.github.ninock.pocketlauncher.core.panel.panelStack
import io.github.ninock.pocketlauncher.core.panel.settlePage
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.widgets.WidgetTouch
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

const val PANEL_TAG = "panel"

/** Test tag of a panel page: this prefix plus the page's id (`cards` and `news` for the first ones, `google`). */
const val PANEL_PAGE_TAG_PREFIX = "panel_page:"

/** Test tag of a page's dot in the panel's indicator: this prefix plus the page's id (`google` for Google's Discover). */
const val PANEL_DOT_TAG_PREFIX = "panel_dot:"

private const val SCRIM_ALPHA = 0.45f

/** How far home moves right as the panel comes in, as a share of the width: it gives way, the wallpaper stays. */
const val PANEL_HOME_SHIFT = 0.12f

/**
 * The left panel (spec §5.4): a layer of its own, never a page of the pager, slid in from the left by
 * [HomeState.panelProgress] while the wallpaper dims under a scrim (home fades as it comes in; see `HomeScreen`). It
 * is composed from the first time it is opened on, and stays parked off-screen while closed, so opening it again never
 * waits on composition.
 *
 * - **Pages (L20, L21):** the pages chosen in Settings › Panel › Pages, any number of Cards and News pages, page 1
 *   nearest home and each next one further left. Each Cards page shows its own cards. It always opens on page 1; a
 *   swipe sideways moves between pages, following the finger, and a small indicator at the top shows where it is (a
 *   tap on a dot goes there). Google's Discover, when it follows, comes in from our last page with a swipe right: as
 *   Google's overlay ([HomeState.panelEndExternal]), or as a page of ours that opens Google's Discover screen once the
 *   panel rests on it ([HomeState.googleReach], [GoogleReach.SCREEN]).
 * - **Closing:** a swipe left on page 1 follows the finger (Back and HOME close it through [HomeState]). A swipe a
 *   child takes first stays the child's: a list scrolling, the topic chips, a widget that scrolls sideways (D's rule).
 * - **Dormant while hidden:** a page's sources connect only while the panel is in the stack and home's window is
 *   started, and only for the page in view ([ConnectWhileShown]).
 */
@Composable
fun PanelLayer(state: HomeState, controller: PanelController, widgetTouch: WidgetTouch) {
    val shown = state.panelShown
    var everShown by remember { mutableStateOf(false) }
    SideEffect { if (shown) everShown = true }
    // Shown, and home's window started: what the pages ask for while shown (thumbnails, the News page's clock) follows
    // both. Collected plainly, not "with lifecycle", which would stop at STARTED and never see the window stop. The
    // sources themselves are driven by the lifecycle's own callbacks too ([ConnectWhileShown]), since composition is
    // paused while the window is stopped.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val active = shown && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    var widthPx by remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    val pager = remember(scope) { PanelPager(scope) }
    val sources = controller.sources
    val pages by sources.pages.collectAsStateWithLifecycle()
    val news by sources.news.state.collectAsStateWithLifecycle()
    // Google's Discover overlay follows our last page only while home's activity has set it
    // ([HomeState.panelEndExternal]); as the whole panel it is never ours, which then shows the Cards if it opens.
    val reach = state.googleReach
    val stack = panelStack(pages, news.status, reach).let {
        when {
            it.pages.isEmpty() -> panelStack(pages, news.status, GoogleReach.NONE)
            reach == GoogleReach.OVERLAY -> it.copy(google = state.panelEndExternal != null)
            else -> it
        }
    }
    SideEffect { pager.count = stack.pages.size }
    // Closed, it opens on page 1 again.
    LaunchedEffect(shown) { if (!shown) pager.snapTo(0) }
    GoogleScreenPage(state, controller, stack, pager, active)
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
                .panelSwipeGesture(state, pager, widgetTouch) { widthPx },
        ) {
            PanelContent(state, controller, pages, stack, pager, active)
        }
    }
}

/**
 * L21: while Google's Discover is a page of ours ([GoogleReach.SCREEN]), the panel resting fully open on it opens
 * Google's Discover screen, sliding in over it; once that screen covers home (home's window stops), the panel goes back
 * to the page before it, or closes when it was the only page, so Back from Discover lands where the swipe began.
 */
@Composable
private fun GoogleScreenPage(state: HomeState, controller: PanelController, stack: PanelStack, pager: PanelPager, active: Boolean) {
    val index = stack.pages.indexOfFirst { it.kind == PanelPage.GOOGLE }
    if (index < 0) return
    val arrived by remember(pager, index, state) { derivedStateOf { pager.restsOn(index) && state.panelProgress >= 1f } }
    LaunchedEffect(arrived, active) {
        if (!arrived || !active) return@LaunchedEffect
        if (!controller.openGoogleDiscover()) {
            if (index > 0) pager.animateTo(index - 1) else state.closePanel()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (pager.page == index) {
            if (index > 0) pager.snapTo(index - 1) else state.closePanel(animate = false)
        }
    }
}

/** The name of [page] as the panel and its settings show it: "Cards", "News 2", "Google Discover". */
@Composable
internal fun panelPageName(page: PanelPageEntry, pages: PanelPages): String {
    val kind = stringResource(page.kind.label())
    val number = pages.numberOf(page.id) ?: return kind
    return stringResource(R.string.panel_page_numbered, kind, number)
}

@Composable
private fun PanelContent(state: HomeState, controller: PanelController, pages: PanelPages, stack: PanelStack, pager: PanelPager, active: Boolean) {
    val dots = stack.pages.size + if (stack.google) 1 else 0
    val names = stack.pages.map { panelPageName(it, pages) }
    val cardPages = stack.cardPageIds
    val cardNames = stack.pages.zip(names).filter { it.first.kind == PanelPage.CARDS }.associate { it.first.id to it.second }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (dots > 1) {
            PageIndicator(stack, names, pager) { state.panelEndExternal?.open() }
        } else {
            Spacer(Modifier.height(8.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            stack.pages.forEachIndexed { index, page ->
                key(page.id) {
                    // In view: the page shown, or one coming in under the finger.
                    val inView by remember(pager, index) { derivedStateOf { abs(pager.position - index) < 1f } }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .testTag(PANEL_PAGE_TAG_PREFIX + page.id)
                            .graphicsLayer {
                                // Page 1 at the origin, each next one a width further left.
                                translationX = (pager.position - index) * size.width
                                alpha = if (inView) 1f else 0f
                            },
                    ) {
                        when (page.kind) {
                            PanelPage.CARDS -> CardsTab(controller, page.id, cardPages, cardNames, active && inView)
                            PanelPage.NEWS -> NewsTab(controller, active && inView)
                            // Google's Discover screen opens over it once the panel rests here (GoogleScreenPage).
                            PanelPage.GOOGLE -> GoogleDiscoverPage { controller.openGoogleDiscover() }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Where the panel is among its pages: a dot per page, the one in view filled and wide, and an outlined one for Google's
 * Discover (its overlay after our pages, or its page). Laid out as the pages lie, page 1 on the right nearest home. A
 * tap on a dot goes to its page ([openGoogle] for Google's overlay). [names] are our pages' names, in order.
 */
@Composable
private fun PageIndicator(stack: PanelStack, names: List<String>, pager: PanelPager, openGoogle: () -> Unit) {
    val count = stack.pages.size + if (stack.google) 1 else 0
    val labels = names + if (stack.google) listOf(stringResource(R.string.panel_page_google)) else emptyList()
    val selectedColor = MaterialTheme.colorScheme.primary
    val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    Row(
        Modifier.fillMaxWidth().height(40.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Further pages lie further left: the row runs from the last page to page 1.
        for (index in count - 1 downTo 0) {
            val isOverlay = stack.google && index == count - 1
            val isGoogle = isOverlay || stack.pages.getOrNull(index)?.kind == PanelPage.GOOGLE
            val description = stringResource(R.string.panel_page_indicator, labels[index], index + 1, count)
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClickLabel = labels[index]) { if (isOverlay) openGoogle() else pager.animateTo(index) }
                    .semantics {
                        contentDescription = description
                        role = Role.Tab
                        this.selected = !isOverlay && pager.page == index
                    }
                    .testTag(PANEL_DOT_TAG_PREFIX + (if (isOverlay) GOOGLE_DOT else stack.pages[index].id)),
                contentAlignment = Alignment.Center,
            ) {
                val weight by remember(pager, index) { derivedStateOf { (1f - abs(pager.position - index)).coerceIn(0f, 1f) } }
                if (isGoogle) {
                    Box(Modifier.size(8.dp).border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
                } else {
                    Box(
                        Modifier
                            .height(8.dp)
                            .width(8.dp + 12.dp * weight)
                            .background(lerp(unselectedColor, selectedColor, weight), CircleShape),
                    )
                }
            }
        }
    }
}

/** The test tag suffix of the dot of Google's overlay (L19), as its page's id is `google` (L21). */
private const val GOOGLE_DOT = "google"

internal fun PanelPage.label(): Int = when (this) {
    PanelPage.CARDS -> R.string.panel_tab_cards
    PanelPage.NEWS -> R.string.panel_tab_news
    PanelPage.GOOGLE -> R.string.panel_page_google
}

/**
 * Where the panel is among its [count] pages: [position] 0 is page 1, fractional while a swipe or a settle is between
 * pages. Snapshot state, read while drawing.
 */
@Stable
internal class PanelPager(private val scope: CoroutineScope) {
    var position: Float by mutableFloatStateOf(0f)
        private set

    private var pageCount by mutableIntStateOf(1)

    /** How many pages there are; a page that went (News, when PocketNews did) leaves the panel on the last one left. */
    var count: Int
        get() = pageCount
        set(value) {
            if (value == pageCount) return
            pageCount = value.coerceAtLeast(1)
            if (position > pageCount - 1) snapTo(pageCount - 1)
        }

    /** The page nearest [position]. */
    val page: Int get() = position.roundToInt().coerceIn(0, (count - 1).coerceAtLeast(0))

    private var settling: Job? = null
    private var dragStart = 0

    /** A swipe or a settle is moving the pages. Snapshot state. */
    private var moving by mutableStateOf(false)

    /** Bumped on every move, so a cancelled settle never says the pages rest while a newer move runs. */
    private var moveGeneration = 0

    /** L21: the pages rest on page [index]: nothing moves them, and it is the one in view. */
    fun restsOn(index: Int): Boolean = !moving && abs(position - index) < EDGE

    /** On page 1, not between pages: a swipe left closes the panel. */
    val atFirst: Boolean get() = position <= EDGE

    /** On the last page, not between pages: a swipe right goes on to Google's Discover, when it follows. */
    val atLast: Boolean get() = position >= count - 1 - EDGE

    /** A swipe takes the pages from where they are; one settling stops. */
    fun beginDrag() {
        settling?.cancel()
        moveGeneration++
        moving = true
        dragStart = page
    }

    /** The pages follow the finger by [deltaPages] (positive towards the later pages), one page at most from the start. */
    fun dragBy(deltaPages: Float) {
        val low = (dragStart - 1).coerceAtLeast(0).toFloat()
        val high = (dragStart + 1).coerceAtMost(count - 1).coerceAtLeast(0).toFloat()
        position = (position + deltaPages).coerceIn(low, high)
    }

    /** The swipe ended, flung at [velocityPagesPerSec]: the pages settle on the nearest page, or the next when flung. */
    fun settle(velocityPagesPerSec: Float) = animateTo(settlePage(position, velocityPagesPerSec, dragStart, count), velocityPagesPerSec)

    fun animateTo(target: Int, velocity: Float = 0f) {
        settling?.cancel()
        val generation = ++moveGeneration
        moving = true
        settling = scope.launch {
            try {
                animate(position, target.coerceIn(0, (count - 1).coerceAtLeast(0)).toFloat(), velocity, spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                    position = value
                }
            } finally {
                if (generation == moveGeneration) moving = false
            }
        }
    }

    fun snapTo(target: Int) {
        settling?.cancel()
        moveGeneration++
        moving = false
        position = target.coerceIn(0, (count - 1).coerceAtLeast(0)).toFloat()
    }

    private companion object {
        const val EDGE = 0.01f
    }
}

/** Which way a claimed swipe on the panel goes. */
private enum class PanelSwipe { CLOSE, PAGES, GOOGLE }

/**
 * A swipe sideways on the open panel (L20): left on page 1 closes it, following the finger; otherwise it moves between
 * pages; right on the last page slides Google's Discover in when it follows. It is decided after the panel's children
 * have seen each move (the Main pass): a list that scrolls, the topic chips, a card being dragged, or a widget that took
 * the gesture (its content scrolls sideways, D's rule, or already asked not to be intercepted) keep it. Once claimed,
 * the rest of the gesture is taken first (the Initial pass), so nothing below sees it. While the cards are being edited,
 * only closing is left.
 */
private fun Modifier.panelSwipeGesture(state: HomeState, pager: PanelPager, widgetTouch: WidgetTouch, widthPx: () -> Int): Modifier =
    pointerInput(state, pager) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            var total = Offset.Zero
            var swipe: PanelSwipe? = null
            var token = -1
            var settled = false
            try {
                while (true) {
                    val event = awaitPointerEvent(if (swipe != null) PointerEventPass.Initial else PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    tracker.addPointerInputChange(change)
                    val delta = change.position - change.previousPosition
                    if (!change.pressed) {
                        if (swipe != null) {
                            change.consume()
                            settled = true
                            val velocity = tracker.calculateVelocity().x / widthPx()
                            when (swipe) {
                                PanelSwipe.CLOSE -> state.settlePanel(velocity, token)
                                PanelSwipe.PAGES -> pager.settle(velocity)
                                PanelSwipe.GOOGLE -> state.settlePanelEnd(token)
                            }
                        }
                        break
                    }
                    if (swipe == null) {
                        // A child took this move: the rest of the gesture is its.
                        if (change.isConsumed) break
                        total += delta
                        val direction = classifySwipe(total.x, total.y, viewConfiguration.touchSlop) ?: continue
                        if (direction != SwipeDirection.LEFT && direction != SwipeDirection.RIGHT) break
                        val chosen = when {
                            panelCloseSwipe(direction) && (pager.atFirst || state.panelEditing) -> PanelSwipe.CLOSE
                            state.panelEditing -> null
                            direction == SwipeDirection.RIGHT && pager.atLast -> PanelSwipe.GOOGLE.takeIf { state.panelEndExternal != null }
                            else -> PanelSwipe.PAGES
                        } ?: break
                        if (widgetTouch.owner(direction) == SwipeOwner.WIDGET) {
                            widgetTouch.handOver()
                            break
                        }
                        swipe = chosen
                        token = state.beginDrag()
                        change.consume()
                        val fraction = total.x / widthPx()
                        when (chosen) {
                            PanelSwipe.CLOSE -> state.dragPanelBy(fraction, token)
                            PanelSwipe.PAGES -> {
                                pager.beginDrag()
                                pager.dragBy(fraction)
                            }
                            PanelSwipe.GOOGLE -> if (!state.dragPanelEndBy(fraction, token)) break
                        }
                    } else {
                        change.consume()
                        val fraction = delta.x / widthPx()
                        when (swipe) {
                            PanelSwipe.CLOSE -> state.dragPanelBy(fraction, token)
                            PanelSwipe.PAGES -> pager.dragBy(fraction)
                            PanelSwipe.GOOGLE -> if (!state.dragPanelEndBy(fraction, token)) break
                        }
                    }
                }
            } finally {
                // A claimed swipe whose pointer went missing, or was cancelled: it settles where it is.
                if (swipe != null && !settled) {
                    when (swipe) {
                        PanelSwipe.CLOSE -> state.settlePanel(0f, token)
                        PanelSwipe.PAGES -> pager.settle(0f)
                        PanelSwipe.GOOGLE -> state.settlePanelEnd(token)
                    }
                }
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
