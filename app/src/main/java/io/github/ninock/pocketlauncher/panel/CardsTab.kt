package io.github.ninock.pocketlauncher.panel

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.panel.CardSlot
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.cardsOnPage
import io.github.ninock.pocketlauncher.core.panel.reorderStep
import io.github.ninock.pocketlauncher.home.menu.MenuRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs

const val PANEL_CARDS_TAG = "panel_cards"

/** Test tag of a panel card: this prefix plus the card's id. */
const val PANEL_CARD_TAG_PREFIX = "panel_card:"

const val PANEL_ADD_CARD_TAG = "panel_add_card"

const val PANEL_EDIT_DONE_TAG = "panel_edit_done"

/** Test tag of a card's Remove in edit mode: this prefix plus the card's id. */
const val PANEL_CARD_REMOVE_TAG_PREFIX = "panel_card_remove:"

/** Test tag of a card's Move to page in edit mode (L21): this prefix plus the card's id. */
const val PANEL_CARD_MOVE_TAG_PREFIX = "panel_card_move:"

/** The list key of an empty page's hint (the cards' keys are their ids). */
private const val EMPTY_KEY = "\u0000empty"

/**
 * The Cards tab (spec §5.4, §6.7): the panel's cards in their stored order (media, calendar, widget, people, shortcuts,
 * screen-time and Pocket cards), and nothing under them (L21: no row of Edit and Add card taking room). A long press on
 * a card, or anywhere on a page with no cards, brings in the panel's edit mode: a header with Add card and Done, and on
 * every card a drag handle, Remove (with Undo), a widget's options (Padding, Reconfigure) and its height bar, while
 * the cards' own content takes no touches. Moving on in the long press's gesture, or dragging a card's handle, drags
 * the card through the list, the others making room, and the drop is written once. Back, Done, the tab going, the
 * panel closing and the lock end edit mode. While home is locked there is no edit mode and no Add card: a
 * long press shows a widget's Reconfigure, or the "locked" message. The cards are read (and
 * a new panel given its built-in cards) when the tab first shows. Each card's source connects only while [active].
 *
 * The drag is a simple in-list one, not B's drag controller: that one moves layout items between home's pages and
 * folders, while this only reorders one list (logged in the decisions).
 *
 * L21: the panel can have several Cards pages; this one is [page], and shows only its own cards (`:core`'s
 * [cardsOnPage]; [cardPages] are all the Cards pages' ids, in order). What "Add card" adds goes on it, a drag reorders
 * its cards only, and in edit mode each card can be moved to another Cards page ([pageNames]: their names).
 */
@Composable
fun CardsTab(controller: PanelController, page: String, cardPages: List<String>, pageNames: Map<String, String>, active: Boolean) {
    val sources = controller.sources
    val all by sources.cards.collectAsStateWithLifecycle()
    val stored = remember(all, page, cardPages) { all?.let { cardsOnPage(it, page, cardPages) } }
    var unreadable by remember { mutableStateOf(false) }
    // A resize the card menu began ends when the tab goes (the panel closed, or the other tab shows).
    DisposableEffect(controller) {
        onDispose {
            controller.stopResize()
            controller.stopEdit()
        }
    }
    // Edit mode ends when the panel closes or home's window stops.
    LaunchedEffect(active) { if (!active) controller.stopEdit() }
    // L13: which apps offer Pocket cards, looked for while the tab shows (for the cards, and for "Add card").
    ConnectWhileShown(active, sources.pocket, sources.pocket::connect, sources.pocket::disconnect)
    // Read (and a new panel seeded with its built-in cards) when the tab shows, and again once readable cards appear.
    LaunchedEffect(sources, stored == null) { unreadable = sources.loadCards() == null }
    val cards = stored
    if (cards == null) {
        Box(Modifier.fillMaxSize().testTag(PANEL_CARDS_TAG), contentAlignment = Alignment.Center) {
            if (unreadable) PanelMessage(R.string.panel_cards_unavailable, null) else if (active) LoadingIndicator()
        }
        return
    }
    val listState = rememberLazyListState()
    val drag = remember { CardDrag() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val order = drag.order ?: cards.map { it.id }
    val byId = remember(cards) { cards.associateBy { it.id } }
    val shown = order.mapNotNull { byId[it] }
    val latestOrder by rememberUpdatedState(shown.map { it.id })

    val canEdit = controller.state.allows(HomeAction.PANEL_REORDER)
    val editing = canEdit && controller.editing
    val onLongPress: (PanelCard, LayoutCoordinates) -> Unit = { card, coordinates ->
        rootBounds(coordinates)?.let { anchor ->
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            if (controller.state.allows(HomeAction.PANEL_REORDER)) {
                // Edit mode comes in (or stays), and moving on in this gesture drags the card.
                controller.startEdit()
                drag.arm(card.id, null)
            } else {
                // While home is locked (I4) there is no edit mode: a widget's Reconfigure, or the "locked" message.
                controller.cardMenu(card, anchor)?.let { controller.state.openMenu(it) }
            }
        }
    }
    val onOptions: (PanelCard, LayoutCoordinates) -> Unit = { card, coordinates ->
        rootBounds(coordinates)?.let { anchor -> controller.cardMenu(card, anchor)?.let { controller.state.openMenu(it) } }
    }
    val onDrop: () -> Unit = drop@{
        val id = drag.draggingId ?: return@drop
        val to = (drag.order ?: return@drop).indexOf(id)
        scope.launch {
            animate(drag.offset, 0f, animationSpec = spatial) { value, _ -> drag.offset = value }
            controller.move(id, to, cardPages)
            drag.finish()
        }
    }
    val dragging = drag.draggingId != null
    // While a card is held near the list's top or bottom edge, the list scrolls under it.
    LaunchedEffect(dragging) {
        if (!dragging) return@LaunchedEffect
        val edge = with(density) { AutoScrollEdge.toPx() }
        while (drag.draggingId != null) {
            withFrameNanos { }
            val height = listState.layoutInfo.viewportSize.height.toFloat()
            val speed = when {
                drag.fingerY < edge -> -(edge - drag.fingerY) / edge
                drag.fingerY > height - edge -> (drag.fingerY - (height - edge)) / edge
                else -> 0f
            }.coerceIn(-1f, 1f) * with(density) { AutoScrollSpeed.toPx() }
            if (abs(speed) > 0.5f) {
                val moved = listState.scrollBy(speed)
                drag.offset += moved
                drag.step(listState)
            }
        }
    }

    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(Modifier.fillMaxSize()) {
    AnimatedVisibility(
        visible = editing,
        enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
    ) {
        // L21: Add card lives here, in edit mode, not in a row of its own under the cards. None while home is locked (I4).
        val onAdd: ((Rect?) -> Unit)? =
            if (controller.state.allows(HomeAction.PANEL_ADD)) ({ anchor -> controller.addCard(anchor, page) }) else null
        EditHeader(onAdd = onAdd, onDone = { controller.stopEdit() })
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .testTag(PANEL_CARDS_TAG)
            .cardDragInput(
                drag,
                listState,
                currentOrder = { latestOrder },
                onStart = {
                    drag.menu?.let { controller.state.closeMenu(it) }
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                },
                onDrop = onDrop,
            ) { with(density) { DragSlop.toPx() } },
        contentPadding = PaddingValues(start = PanelSidePadding, end = PanelSidePadding, top = 4.dp, bottom = bottom + 24.dp),
        verticalArrangement = Arrangement.spacedBy(CardGap),
    ) {
        items(shown, key = { it.id }) { card ->
            val held = drag.draggingId == card.id
            val index = shown.indexOf(card)
            Box(
                if (held) {
                    Modifier
                        .zIndex(1f)
                        .graphicsLayer {
                            translationY = drag.offset
                            scaleX = HELD_SCALE
                            scaleY = HELD_SCALE
                            shadowElevation = 12.dp.toPx()
                            shape = CardShape
                            clip = false
                        }
                } else {
                    Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                },
            ) {
                val moves = cardMoves(controller, card, index, shown.size, cardPages)
                val elsewhere = cardPages.filter { it != page }
                val edit = CardEdit(
                    canEdit = canEdit,
                    editing = editing,
                    onGrip = { if (controller.editing) drag.arm(card.id, null) },
                    onRemove = { controller.remove(card) },
                    onOptions = if (card.kind == PanelCardKind.WIDGET) { coordinates -> onOptions(card, coordinates) } else null,
                    onMoveToPage = if (elsewhere.isEmpty()) null else { coordinates ->
                        rootBounds(coordinates)?.let { anchor ->
                            val targets = elsewhere.map { it to (pageNames[it] ?: it) }
                            controller.state.openMenu(controller.moveToPageMenu(card, anchor, targets, cardPages))
                        }
                    },
                )
                CompositionLocalProvider(LocalCardEdit provides edit) {
                    when (card.kind) {
                        PanelCardKind.MEDIA -> MediaCard(controller, card, active, onLongPress, moves)
                        PanelCardKind.CALENDAR -> CalendarCard(controller, card, active, onLongPress, moves)
                        PanelCardKind.WIDGET -> WidgetCard(controller, card, onLongPress, moves)
                        PanelCardKind.PEOPLE -> PeopleCard(controller, card, onLongPress, moves)
                        PanelCardKind.SHORTCUTS -> ShortcutsCard(controller, card, onLongPress, moves)
                        PanelCardKind.SCREEN_TIME -> ScreenTimeCard(controller, card, active, onLongPress, moves)
                        PanelCardKind.POCKET -> PocketCard(controller, card, active, onLongPress, moves)
                    }
                }
            }
        }
        // A page with no cards yet: a long press anywhere on it brings in edit mode, whose header has Add card.
        if (shown.isEmpty() && !editing && canEdit) item(key = EMPTY_KEY) {
            Box(
                Modifier
                    .fillParentMaxSize()
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { controller.startEdit() }) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.panel_cards_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    }
}

/** Edit mode's header, above the cards: what can be done, Add card ([onAdd], at its button; null while locked), and Done. */
@Composable
private fun EditHeader(onAdd: ((Rect?) -> Unit)?, onDone: () -> Unit) {
    val addAt = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = PanelSidePadding + 8.dp, end = PanelSidePadding, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                stringResource(R.string.panel_editing_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.panel_editing_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onAdd != null) {
            FilledTonalButton(
                onClick = { onAdd(addAt[0]?.let(::rootBounds)) },
                modifier = Modifier.testTag(PANEL_ADD_CARD_TAG).onPlaced { addAt[0] = it },
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.panel_add_card))
            }
            Spacer(Modifier.width(8.dp))
        }
        Button(onClick = onDone, modifier = Modifier.testTag(PANEL_EDIT_DONE_TAG)) {
            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.panel_edit_done))
        }
    }
}

/** A card's accessible alternatives to dragging: move up, move down (none while home is locked). */
@Composable
private fun cardMoves(controller: PanelController, card: PanelCard, index: Int, count: Int, cardPages: List<String>): List<CustomAccessibilityAction> {
    val up = stringResource(R.string.a11y_card_move_up)
    val down = stringResource(R.string.a11y_card_move_down)
    val scope = rememberCoroutineScope()
    if (!controller.state.allows(HomeAction.PANEL_REORDER)) return emptyList()
    return buildList {
        if (index > 0) add(CustomAccessibilityAction(up) { scope.launch { controller.move(card.id, index - 1, cardPages) }; true })
        if (index < count - 1) add(CustomAccessibilityAction(down) { scope.launch { controller.move(card.id, index + 1, cardPages) }; true })
    }
}

/**
 * The state of a long-press drag in the card list. [armedId] is set by a card's long press (its menu is [menu]); the
 * list's input then owns the rest of that gesture, and moving past the slop starts the drag: [draggingId] is held,
 * drawn [offset] px from its slot, the list shown in the live [order]. Fast-changing values are read while drawing.
 */
@Stable
internal class CardDrag {
    var armedId: String? = null
        private set
    var menu: MenuRequest? = null
        private set
    var draggingId: String? by mutableStateOf(null)
        private set
    var offset: Float by mutableFloatStateOf(0f)
    var order: List<String>? by mutableStateOf(null)
        private set

    /** Where the finger is, along the list (px from its top), for the edge scroll. */
    var fingerY = 0f

    fun arm(id: String, menu: MenuRequest?) {
        armedId = id
        this.menu = menu
    }

    /** A new gesture began: nothing is armed until a long press in it. */
    fun disarm() {
        if (draggingId == null) {
            armedId = null
            menu = null
        }
    }

    fun start(order: List<String>) {
        val id = armedId ?: return
        this.order = order
        offset = 0f
        draggingId = id
    }

    fun finish() {
        draggingId = null
        order = null
        offset = 0f
        armedId = null
        menu = null
    }

    /**
     * Trades the held card's place with its neighbour once it has been dragged past that one's middle (`:core`'s
     * [reorderStep]), keeping it under the finger. Waits for the list to lay out the last swap first.
     */
    fun step(list: LazyListState) {
        val id = draggingId ?: return
        val live = order ?: return
        val infos = list.layoutInfo.visibleItemsInfo
        val held = infos.firstOrNull { it.key == id } ?: return
        // The list hasn't laid out the previous swap yet.
        if (held.index != live.indexOf(id)) return
        val others = infos.filter { it.key != id && it.key != EMPTY_KEY && it.key is String }.map { CardSlot(it.key as String, it.offset, it.size) }
        val step = reorderStep(CardSlot(id, held.offset, held.size), offset, others) ?: return
        val from = live.indexOf(id)
        val to = live.indexOf(step.with)
        if (from < 0 || to < 0) return
        // The first card shown stays put while the held one passes it (the list anchors its scroll to the first key).
        if (list.firstVisibleItemIndex == from || list.firstVisibleItemIndex == to) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        order = live.toMutableList().apply {
            this[from] = step.with
            this[to] = id
        }
        offset = step.offset
    }
}

/**
 * The card list's input for [drag]: it sees every pointer first (the Initial pass) but takes nothing until a card's
 * long press armed a drag in this gesture; from then on it owns the stream (the card's content, a widget's included,
 * gets a cancel, never a click), and once the finger has moved [slop] px it starts the drag over the cards in
 * [currentOrder] and closes the menu ([onStart]). Letting go drops ([onDrop]); with no drag, the menu stays open. A
 * stream cancelled mid-drag puts the cards back as they were.
 */
private fun Modifier.cardDragInput(
    drag: CardDrag,
    list: LazyListState,
    currentOrder: () -> List<String>,
    onStart: () -> Unit,
    onDrop: () -> Unit,
    slop: () -> Float,
): Modifier = pointerInput(drag, list) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        drag.disarm()
        var from: Offset? = null
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (drag.armedId == null) {
                    if (!change.pressed) break
                    continue
                }
                event.changes.forEach { it.consume() }
                if (!change.pressed) {
                    if (drag.draggingId != null) onDrop() else drag.disarm()
                    break
                }
                val start = from ?: change.position.also { from = it }
                drag.fingerY = change.position.y
                if (drag.draggingId == null) {
                    if ((change.position - start).getDistance() > slop()) {
                        drag.start(currentOrder())
                        onStart()
                    }
                } else {
                    drag.offset += change.position.y - change.previousPosition.y
                    drag.step(list)
                }
            }
        } catch (e: CancellationException) {
            if (drag.draggingId != null) drag.finish()
            throw e
        }
    }
}

internal fun rootBounds(coordinates: LayoutCoordinates): Rect? =
    coordinates.takeIf { it.isAttached }?.let { it.findRootCoordinates().localBoundingBoxOf(it, clipBounds = false) }

/**
 * What edit mode gives a card, provided by the Cards tab around each one. [canEdit] is false while home is locked;
 * while [editing], the card shows its handle ([onGrip] arms the list's drag), Remove, for a widget its options, and,
 * when the panel has other Cards pages, Move to page ([onMoveToPage], L21).
 */
internal class CardEdit(
    val canEdit: Boolean,
    val editing: Boolean,
    val onGrip: () -> Unit,
    val onRemove: () -> Unit,
    val onOptions: ((LayoutCoordinates) -> Unit)?,
    val onMoveToPage: ((LayoutCoordinates) -> Unit)? = null,
)

internal val LocalCardEdit = compositionLocalOf<CardEdit?> { null }

/**
 * The frame every card sits in: a rounded surface. With [longPress], a long press anywhere on it (its buttons too)
 * brings in edit mode and arms a drag; a widget card passes false, since its widget's own view reports long presses.
 * In edit mode the card is outlined and drawn a little smaller, its content takes no touches (a long press anywhere
 * still drags it), and its handle, Remove and options sit over it; [footer] (a widget card's height bar) stays usable
 * below. [moves] are the accessible ways to reorder it; edit mode (or, while locked, its menu) is one more.
 */
@Composable
internal fun PanelCardFrame(
    card: PanelCard,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
    modifier: Modifier = Modifier,
    longPress: Boolean = true,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val edit = LocalCardEdit.current
    val editing = edit?.editing == true
    val optionsLabel = stringResource(if (edit?.canEdit == true) R.string.a11y_panel_edit else R.string.a11y_card_options)
    val scale by animateFloatAsState(if (editing) EDIT_SCALE else 1f, label = "cardEditScale")
    val outline = if (editing) Modifier.border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), CardShape) else Modifier
    Surface(
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = modifier
            .fillMaxWidth()
            .testTag(PANEL_CARD_TAG_PREFIX + card.id)
            .onPlaced { coordinates[0] = it }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(outline)
            .then(if (longPress || editing) Modifier.cardLongPress { coordinates[0]?.let { onLongPress(card, it) } } else Modifier)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(optionsLabel) {
                        coordinates[0]?.let { onLongPress(card, it) }
                        true
                    },
                ) + moves
            },
    ) {
        Column {
            Box {
                Column(content = content)
                if (editing && edit != null) {
                    // Over the content: it takes no touches in edit mode (the list still scrolls, a long press drags).
                    Box(
                        Modifier.matchParentSize().pointerInput(Unit) {
                            awaitEachGesture {
                                do {
                                    val event = awaitPointerEvent()
                                } while (event.changes.any { it.pressed })
                            }
                        },
                    )
                    EditChrome(card, edit) { coordinates[0] }
                }
            }
            footer?.invoke(this)
        }
    }
}

/** A card's controls in edit mode: its drag handle at the top left, its options and Remove at the top right. */
@Composable
private fun EditChrome(card: PanelCard, edit: CardEdit, coordinates: () -> LayoutCoordinates?) {
    val scheme = MaterialTheme.colorScheme
    val dragLabel = stringResource(R.string.a11y_card_drag)
    Box(Modifier.fillMaxWidth().padding(8.dp)) {
        Surface(
            shape = CircleShape,
            color = scheme.secondaryContainer,
            contentColor = scheme.onSecondaryContainer,
            shadowElevation = 2.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(ChromeButtonSize)
                .semantics { contentDescription = dragLabel }
                // A touch on the handle arms the list's drag at once: no long press needed.
                .pointerInput(card.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        edit.onGrip()
                    }
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_drag_indicator), contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
        Row(Modifier.align(Alignment.TopEnd), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val moveToPage = edit.onMoveToPage
            if (moveToPage != null) {
                FilledTonalIconButton(
                    onClick = { coordinates()?.let(moveToPage) },
                    modifier = Modifier.size(ChromeButtonSize).testTag(PANEL_CARD_MOVE_TAG_PREFIX + card.id),
                ) {
                    Icon(painterResource(R.drawable.ic_flip_to_front), contentDescription = stringResource(R.string.a11y_card_move_to_page), modifier = Modifier.size(20.dp))
                }
            }
            val options = edit.onOptions
            if (options != null) {
                FilledTonalIconButton(
                    onClick = { coordinates()?.let(options) },
                    modifier = Modifier.size(ChromeButtonSize),
                ) {
                    Icon(painterResource(R.drawable.ic_tune), contentDescription = stringResource(R.string.a11y_card_options), modifier = Modifier.size(20.dp))
                }
            }
            FilledTonalIconButton(
                onClick = edit.onRemove,
                modifier = Modifier.size(ChromeButtonSize).testTag(PANEL_CARD_REMOVE_TAG_PREFIX + card.id),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = scheme.errorContainer,
                    contentColor = scheme.onErrorContainer,
                ),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.a11y_card_remove), modifier = Modifier.size(20.dp))
            }
        }
    }
}

/**
 * A long press anywhere on a card, its buttons included: watched in the Initial pass (before the card's own
 * clickables), taking nothing until it fires. After it fires the rest of the gesture is consumed here, so no button
 * under the finger clicks when it lifts.
 */
private fun Modifier.cardLongPress(onLongPress: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        // Non-null when the gesture lifted, moved, or was taken before the long-press timeout: no long press.
        val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var ended = false
            while (!ended) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id }
                ended = change == null || !change.pressed || change.isConsumed || event.changes.size > 1 ||
                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop
            }
        }
        if (endedEarly != null) return@awaitEachGesture
        onLongPress()
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) break
        }
    }
}

/** A short message in a card or a tab, with an optional detail below. */
@Composable
internal fun PanelMessage(title: Int, detail: Int?, modifier: Modifier = Modifier) {
    Column(modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (detail != null) {
            Spacer(Modifier.size(8.dp))
            Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal val CardShape = RoundedCornerShape(28.dp)
private val CardGap = 12.dp
private val DragSlop = 12.dp
private val AutoScrollEdge = 64.dp
private val AutoScrollSpeed = 14.dp
private const val HELD_SCALE = 1.03f
private const val EDIT_SCALE = 0.97f
private val ChromeButtonSize = 36.dp
