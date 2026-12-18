package io.github.ninock.pocketlauncher.core.panel

/*
 * Which Cards page each card is on (L21). The panel's cards stay one ordered list, stored with the layout; a card
 * names its page in its extras ([CARD_PAGE_KEY]). A card that names no page, or a page that is gone, is on the panel's
 * first Cards page ([DEFAULT_CARDS_PAGE_ID] while it is there, as every card was before pages), so removing a Cards page
 * never loses its cards, and they show again on the page that takes them.
 */

/** The extras key of the Cards page a card is on: the page's id ([PanelPageEntry.id]). */
const val CARD_PAGE_KEY = "panel.page"

/**
 * The Cards page [card] is on, among the Cards pages [cardPages] (their ids, in order): the one it names while that
 * page is there, else the first Cards page ([DEFAULT_CARDS_PAGE_ID] when it is there). Null when there is no Cards page.
 */
fun cardPageOf(card: PanelCard, cardPages: List<String>): String? {
    val named = card.extras[CARD_PAGE_KEY]
    return when {
        named != null && named in cardPages -> named
        DEFAULT_CARDS_PAGE_ID in cardPages -> DEFAULT_CARDS_PAGE_ID
        else -> cardPages.firstOrNull()
    }
}

/** The cards on the Cards page [pageId] (one of [cardPages]), in their order. */
fun cardsOnPage(cards: List<PanelCard>, pageId: String, cardPages: List<String>): List<PanelCard> =
    cards.sortedBy { it.position }.filter { cardPageOf(it, cardPages) == pageId }

/** This card on the Cards page [pageId]. */
fun PanelCard.onPage(pageId: String): PanelCard =
    if (extras[CARD_PAGE_KEY] == pageId) this else copy(extras = extras + (CARD_PAGE_KEY to pageId))

/**
 * [cards] (an edit's result; null: nothing to save) with the card [id] put on the Cards page [pageId]; for a null
 * [pageId], as they are. Null when [cards] is, or holds no card [id].
 */
fun putCardOnPage(cards: List<PanelCard>?, id: String, pageId: String?): List<PanelCard>? {
    if (cards == null || cards.none { it.id == id }) return null
    if (pageId == null) return cards
    return cards.map { if (it.id == id) it.onPage(pageId) else it }
}

/**
 * [cards] with the card [id] moved to index [to] (clamped) among the cards of its own page, which keep their order
 * otherwise; the other pages' cards keep their places in the list. Positions renumbered; null when there is no card [id].
 */
fun moveCardWithinPage(cards: List<PanelCard>, id: String, to: Int, cardPages: List<String>): List<PanelCard>? {
    val all = cards.sortedBy { it.position }
    val card = all.firstOrNull { it.id == id } ?: return null
    val page = cardPageOf(card, cardPages)
    val slots = all.indices.filter { cardPageOf(all[it], cardPages) == page }
    val onPage = slots.map { all[it] }.toMutableList()
    onPage.remove(card)
    onPage.add(to.coerceIn(0, onPage.size), card)
    val result = all.toMutableList()
    slots.forEachIndexed { i, slot -> result[slot] = onPage[i] }
    return result.renumberedCards()
}

/**
 * [cards] with the card [id] moved onto the Cards page [pageId] (one of [cardPages]), after that page's last card.
 * Positions renumbered; null when there is no card [id] or no such page, and [cards] unchanged when it is there already.
 */
fun moveCardToPage(cards: List<PanelCard>, id: String, pageId: String, cardPages: List<String>): List<PanelCard>? {
    if (pageId !in cardPages) return null
    val all = cards.sortedBy { it.position }.toMutableList()
    val index = all.indexOfFirst { it.id == id }
    if (index < 0) return null
    if (cardPageOf(all[index], cardPages) == pageId && all[index].extras[CARD_PAGE_KEY] == pageId) return cards
    val card = all.removeAt(index).onPage(pageId)
    val lastOnPage = all.indexOfLast { cardPageOf(it, cardPages) == pageId }
    all.add(lastOnPage + 1, card)
    return all.renumberedCards()
}

private fun List<PanelCard>.renumberedCards(): List<PanelCard> =
    mapIndexed { i, card -> if (card.position == i) card else card.copy(position = i) }
