package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PanelCardPagesTest {
    private fun card(id: String, position: Int, page: String? = null) =
        PanelCard(id, PanelCardKind.PEOPLE, position = position, extras = page?.let { mapOf(CARD_PAGE_KEY to it) }.orEmpty())

    private val pages = listOf(DEFAULT_CARDS_PAGE_ID, "c2")

    @Test fun cardPageOf_namedPage_elseTheFirstCardsPage() {
        assertEquals("c2", cardPageOf(card("a", 0, "c2"), pages))
        assertEquals("no page named: the old first page", DEFAULT_CARDS_PAGE_ID, cardPageOf(card("a", 0), pages))
        assertEquals("a page that went: the first", DEFAULT_CARDS_PAGE_ID, cardPageOf(card("a", 0, "gone"), pages))
        assertEquals("without the old first page, the first there is", "c2", cardPageOf(card("a", 0), listOf("c2", "c3")))
        assertNull("no Cards page", cardPageOf(card("a", 0), emptyList()))
    }

    @Test fun cardsOnPage_inTheirOrder() {
        val cards = listOf(card("b", 2, "c2"), card("a", 0), card("x", 1, "c2"), card("y", 3, "gone"))
        assertEquals(listOf("a", "y"), cardsOnPage(cards, DEFAULT_CARDS_PAGE_ID, pages).map { it.id })
        assertEquals(listOf("x", "b"), cardsOnPage(cards, "c2", pages).map { it.id })
    }

    @Test fun putCardOnPage_namesThePage_orLeavesItForNoPage() {
        val cards = listOf(card("a", 0), card("b", 1))
        val put = putCardOnPage(cards, "b", "c2")!!
        assertEquals("c2", put[1].extras[CARD_PAGE_KEY])
        assertEquals(cards[0], put[0])
        assertSame(cards, putCardOnPage(cards, "b", null))
        assertNull("nothing added", putCardOnPage(null, "b", "c2"))
        assertNull("no such card", putCardOnPage(cards, "nope", "c2"))
    }

    @Test fun moveCardWithinPage_otherPagesKeepTheirPlaces() {
        // In the list: a(p1) x(c2) b(p1) y(c2) c(p1).
        val cards = listOf(card("a", 0), card("x", 1, "c2"), card("b", 2), card("y", 3, "c2"), card("c", 4))
        val moved = moveCardWithinPage(cards, "c", 0, pages)!!
        assertEquals(listOf("c", "x", "a", "y", "b"), moved.map { it.id })
        assertEquals(listOf(0, 1, 2, 3, 4), moved.map { it.position })
        assertEquals(listOf("c", "a", "b"), cardsOnPage(moved, DEFAULT_CARDS_PAGE_ID, pages).map { it.id })
        assertEquals(listOf("x", "y"), cardsOnPage(moved, "c2", pages).map { it.id })
        assertEquals(listOf("y", "x"), cardsOnPage(moveCardWithinPage(cards, "y", 0, pages)!!, "c2", pages).map { it.id })
        assertEquals("clamped to the end", listOf("y", "x"), cardsOnPage(moveCardWithinPage(cards, "x", 9, pages)!!, "c2", pages).map { it.id })
        assertNull(moveCardWithinPage(cards, "nope", 0, pages))
    }

    @Test fun moveCardToPage_afterThatPagesLastCard() {
        val cards = listOf(card("a", 0), card("x", 1, "c2"), card("b", 2))
        val moved = moveCardToPage(cards, "a", "c2", pages)!!
        assertEquals(listOf("x", "a", "b"), moved.map { it.id })
        assertEquals("c2", moved[1].extras[CARD_PAGE_KEY])
        assertEquals(listOf("x", "a"), cardsOnPage(moved, "c2", pages).map { it.id })
        assertEquals(listOf("b"), cardsOnPage(moved, DEFAULT_CARDS_PAGE_ID, pages).map { it.id })
        val back = moveCardToPage(moved, "x", DEFAULT_CARDS_PAGE_ID, pages)!!
        assertEquals(listOf("a"), cardsOnPage(back, "c2", pages).map { it.id })
        assertEquals(listOf("b", "x"), cardsOnPage(back, DEFAULT_CARDS_PAGE_ID, pages).map { it.id })
        assertSame("there already", moved, moveCardToPage(moved, "a", "c2", pages))
        assertNull("no such page", moveCardToPage(cards, "a", "gone", pages))
        assertNull("no such card", moveCardToPage(cards, "nope", "c2", pages))
    }

    @Test fun moveCardToPage_ontoAnEmptyPage() {
        val cards = listOf(card("a", 0), card("b", 1))
        val moved = moveCardToPage(cards, "a", "c2", pages)!!
        assertEquals(listOf("b"), cardsOnPage(moved, DEFAULT_CARDS_PAGE_ID, pages).map { it.id })
        assertEquals(listOf("a"), cardsOnPage(moved, "c2", pages).map { it.id })
    }
}
