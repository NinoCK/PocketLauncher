package io.github.ninock.pocketlauncher.core.panel

/** What a left-panel card shows (Milestone F). POCKET (L13): a card another Pocket app offers, drawn by the launcher. */
enum class PanelCardKind { MEDIA, CALENDAR, WIDGET, PEOPLE, SHORTCUTS, SCREEN_TIME, POCKET }

/**
 * A card in the left panel: a [kind], and for a widget card its [widgetId] and [widgetProvider] (a flattened
 * `ComponentName`). [heightDp] is the height the user gave it (null: its own), and [position] its index in the panel.
 * [padding] is a widget card's Padding: its widget inset inside the card (true, the default) or edge to edge.
 * [extras] holds what a card kind needs beyond these fields (schema 4), as a string map whose keys the kind owns, named
 * `kind.key`; a missing or unreadable value reads as the kind's default, and unknown keys are kept as they are.
 */
data class PanelCard(
    val id: String,
    val kind: PanelCardKind,
    val widgetId: Int? = null,
    val widgetProvider: String? = null,
    val heightDp: Int? = null,
    val position: Int = 0,
    val padding: Boolean = true,
    val extras: Map<String, String> = emptyMap(),
)

/** The cards the panel always knows how to draw itself (no widget behind them), in the order a new panel shows them. */
val BUILT_IN_CARDS: List<PanelCardKind> = listOf(PanelCardKind.MEDIA, PanelCardKind.CALENDAR)

/**
 * The built-in cards "Add card" offers besides [BUILT_IN_CARDS] but a new panel does not start with (L16: screen time,
 * which needs usage access to show anything).
 */
val OPTIONAL_CARDS: List<PanelCardKind> = listOf(PanelCardKind.SCREEN_TIME)

/** The shortest a widget card can be made with its handle, in dp. */
const val PANEL_CARD_MIN_HEIGHT_DP = 72

/** The tallest a widget card can be made with its handle, in dp. */
const val PANEL_CARD_MAX_HEIGHT_DP = 720

/** [cards] with [card] inserted at [at] (the end by default, clamped), positions renumbered 0, 1, 2… */
fun addPanelCard(cards: List<PanelCard>, card: PanelCard, at: Int = cards.size): List<PanelCard> {
    val list = cards.sortedBy { it.position }.filter { it.id != card.id }.toMutableList()
    list.add(at.coerceIn(0, list.size), card)
    return list.renumbered()
}

/** [cards] without the card [id], positions renumbered. */
fun removePanelCard(cards: List<PanelCard>, id: String): List<PanelCard> =
    cards.sortedBy { it.position }.filter { it.id != id }.renumbered()

/** The widget ids the panel's widget cards hold. */
fun panelWidgetIds(cards: List<PanelCard>): Set<Int> = cards.mapNotNullTo(HashSet()) { card ->
    card.widgetId?.takeIf { card.kind == PanelCardKind.WIDGET }
}

/** The widget ids an edit of the panel from [before] to [after] let go of. */
fun panelWidgetIdsRemoved(before: List<PanelCard>, after: List<PanelCard>): Set<Int> = panelWidgetIds(before) - panelWidgetIds(after)

/**
 * [cards] with the card [id] moved to index [to] (clamped), the others keeping their order, positions renumbered; null
 * when there is no such card. A long-press drag in the panel writes its drop with this.
 */
fun movePanelCard(cards: List<PanelCard>, id: String, to: Int): List<PanelCard>? {
    val list = cards.sortedBy { it.position }.toMutableList()
    val from = list.indexOfFirst { it.id == id }
    if (from < 0) return null
    val card = list.removeAt(from)
    list.add(to.coerceIn(0, list.size), card)
    return list.renumbered()
}

/** The built-in cards (media, calendar) the panel doesn't hold now, in their usual order: what "Add card" can add. */
fun missingBuiltIns(cards: List<PanelCard>): List<PanelCardKind> = BUILT_IN_CARDS.filter { kind -> cards.none { it.kind == kind } }

/** The built-in cards "Add card" can add now: [missingBuiltIns], then the [OPTIONAL_CARDS] the panel doesn't hold. */
fun missingCards(cards: List<PanelCard>): List<PanelCardKind> =
    (BUILT_IN_CARDS + OPTIONAL_CARDS).filter { kind -> cards.none { it.kind == kind } }

/**
 * A new panel's cards (spec §5.4): the built-in cards it is missing go first, in their usual order, before whatever
 * it holds. Done once per install, so a built-in card the user removed later stays removed.
 */
fun seedPanelCards(cards: List<PanelCard>, newId: () -> String): List<PanelCard> {
    val seeded = missingBuiltIns(cards).map { PanelCard(newId(), it) }
    return (seeded + cards.sortedBy { it.position }).renumbered()
}

/** [cards] with a built-in card of [kind] added at the end ("Add card"); null when it is there already, or a widget. */
fun addBuiltInCard(cards: List<PanelCard>, kind: PanelCardKind, newId: () -> String): List<PanelCard>? {
    if (kind == PanelCardKind.WIDGET || cards.any { it.kind == kind }) return null
    return addPanelCard(cards, PanelCard(newId(), kind))
}

/**
 * The card kinds the user fills with their own picks (L14): people and app shortcuts. Unlike the built-in cards, a
 * panel may hold several of each, and a new panel starts with none.
 */
val CONTENT_CARDS: List<PanelCardKind> = listOf(PanelCardKind.PEOPLE, PanelCardKind.SHORTCUTS)

/** [cards] with a new, empty card of [kind] added at the end; null when [kind] isn't one of [CONTENT_CARDS]. */
fun addContentCard(cards: List<PanelCard>, kind: PanelCardKind, newId: () -> String): List<PanelCard>? {
    if (kind !in CONTENT_CARDS) return null
    return addPanelCard(cards, PanelCard(newId(), kind))
}

/** [heightDp] within what a card's handle allows, [PANEL_CARD_MIN_HEIGHT_DP]..[PANEL_CARD_MAX_HEIGHT_DP]. */
fun clampCardHeight(heightDp: Int): Int = heightDp.coerceIn(PANEL_CARD_MIN_HEIGHT_DP, PANEL_CARD_MAX_HEIGHT_DP)

/** [cards] with the widget card [id] [heightDp] tall (clamped); null when there is no such widget card. */
fun setPanelCardHeight(cards: List<PanelCard>, id: String, heightDp: Int): List<PanelCard>? {
    val card = cards.firstOrNull { it.id == id && it.kind == PanelCardKind.WIDGET } ?: return null
    val height = clampCardHeight(heightDp)
    return cards.map { if (it === card) it.copy(heightDp = height) else it }
}

/** [cards] with the widget card [id]'s Padding on or off; null when there is no such widget card. */
fun setPanelCardPadding(cards: List<PanelCard>, id: String, padding: Boolean): List<PanelCard>? {
    val card = cards.firstOrNull { it.id == id && it.kind == PanelCardKind.WIDGET } ?: return null
    if (card.padding == padding) return cards
    return cards.map { if (it === card) it.copy(padding = padding) else it }
}

/**
 * Undo for a removal from [before] to [after]: the cards it removed go back into [current] (the cards stored now) at
 * the places they had, unless they are there already. Null when there is nothing to put back.
 */
fun undoPanelRemoval(before: List<PanelCard>, after: List<PanelCard>, current: List<PanelCard>): List<PanelCard>? {
    val ordered = before.sortedBy { it.position }
    val removed = ordered.filter { card -> after.none { it.id == card.id } && current.none { it.id == card.id } }
    if (removed.isEmpty()) return null
    val list = current.sortedBy { it.position }.toMutableList()
    for (card in removed) list.add(ordered.indexOf(card).coerceIn(0, list.size), card)
    return list.renumbered()
}

private fun List<PanelCard>.renumbered(): List<PanelCard> =
    mapIndexed { i, card -> if (card.position == i) card else card.copy(position = i) }

/** A card of the panel's list as laid out now, for an in-list drag: its [key], [top] and [size] along the list (px). */
data class CardSlot(val key: String, val top: Int, val size: Int) {
    val center: Float get() = top + size / 2f
}

/** A swap an in-list drag makes: the dragged card trades places with [with]; [offset] keeps it under the finger. */
data class ReorderStep(val with: String, val offset: Float)

/**
 * One step of a long-press drag in the panel's card list. [dragged] is the dragged card as laid out (its slot, not
 * where it is drawn), [offset] how far it is drawn from that slot, and [others] the other cards laid out now. When the
 * dragged card's centre has passed the centre of the next card in the direction it moves, the two trade places, and
 * the returned offset is the one that keeps the card where it is drawn once the list has laid it out in its new slot
 * (gaps between cards included). Null when it stays.
 */
fun reorderStep(dragged: CardSlot, offset: Float, others: List<CardSlot>): ReorderStep? {
    val center = dragged.center + offset
    return if (offset > 0f) {
        val next = others.filter { it.top > dragged.top }.minByOrNull { it.top } ?: return null
        if (center <= next.center) return null
        // The card below moves up into the dragged card's slot; the dragged card ends where that card's bottom was.
        val newTop = next.top + next.size - dragged.size
        ReorderStep(next.key, offset - (newTop - dragged.top))
    } else if (offset < 0f) {
        val previous = others.filter { it.top < dragged.top }.maxByOrNull { it.top } ?: return null
        if (center >= previous.center) return null
        val newTop = previous.top
        ReorderStep(previous.key, offset - (newTop - dragged.top))
    } else {
        null
    }
}
