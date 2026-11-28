package io.github.ninock.pocketlauncher.core.panel

/** What a left-panel card shows (Milestone F). */
enum class PanelCardKind { MEDIA, CALENDAR, WIDGET }

/**
 * A card in the left panel: a [kind], and for a widget card its [widgetId] and [widgetProvider] (a flattened
 * `ComponentName`). [heightDp] is the height the user gave it (null: its own), and [position] its index in the panel.
 */
data class PanelCard(
    val id: String,
    val kind: PanelCardKind,
    val widgetId: Int? = null,
    val widgetProvider: String? = null,
    val heightDp: Int? = null,
    val position: Int = 0,
)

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

private fun List<PanelCard>.renumbered(): List<PanelCard> =
    mapIndexed { i, card -> if (card.position == i) card else card.copy(position = i) }
