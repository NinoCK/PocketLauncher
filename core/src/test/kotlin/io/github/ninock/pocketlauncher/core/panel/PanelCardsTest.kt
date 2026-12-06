package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanelCardsTest {
    private val media = PanelCard("m", PanelCardKind.MEDIA, position = 0)
    private val calendar = PanelCard("c", PanelCardKind.CALENDAR, position = 1)
    private val clock = PanelCard("w1", PanelCardKind.WIDGET, widgetId = 11, widgetProvider = "a/a.Clock", position = 2)
    private val notes = PanelCard("w2", PanelCardKind.WIDGET, widgetId = 12, widgetProvider = "b/b.Notes", heightDp = 200, position = 3)
    private val panel = listOf(media, calendar, clock, notes)

    private fun ids(cards: List<PanelCard>?) = cards!!.map { it.id }

    private fun positions(cards: List<PanelCard>) = cards.map { it.position }

    private fun ids(prefix: String): () -> String {
        var n = 0
        return { prefix + n++ }
    }

    @Test fun move_putsTheCardAtItsNewIndex_andRenumbers() {
        val down = movePanelCard(panel, "m", 2)!!
        assertEquals(listOf("c", "w1", "m", "w2"), ids(down))
        assertEquals(listOf(0, 1, 2, 3), positions(down))
        assertEquals(listOf("w2", "m", "c", "w1"), ids(movePanelCard(panel, "w2", 0)))
        // Clamped at both ends; a move to its own index changes nothing.
        assertEquals(listOf("c", "w1", "w2", "m"), ids(movePanelCard(panel, "m", 99)))
        assertEquals(listOf("c", "m", "w1", "w2"), ids(movePanelCard(panel, "c", -5)))
        assertEquals(panel, movePanelCard(panel, "w1", 2))
        assertNull(movePanelCard(panel, "gone", 0))
    }

    @Test fun move_ordersByPosition_notByListOrder() {
        val shuffled = listOf(notes, media, clock, calendar)
        assertEquals(listOf("c", "m", "w1", "w2"), ids(movePanelCard(shuffled, "c", 0)))
    }

    @Test fun aNewPanel_getsTheBuiltInCardsFirst_once() {
        val seeded = seedPanelCards(emptyList(), ids("seed"))
        assertEquals(listOf(PanelCardKind.MEDIA, PanelCardKind.CALENDAR), seeded.map { it.kind })
        assertEquals(listOf(0, 1), positions(seeded))
        // Only what is missing is added, ahead of what the panel holds.
        val partial = seedPanelCards(listOf(clock.copy(position = 0), calendar.copy(position = 1)), ids("seed"))
        assertEquals(listOf(PanelCardKind.MEDIA, PanelCardKind.WIDGET, PanelCardKind.CALENDAR), partial.map { it.kind })
        assertEquals(panel, seedPanelCards(panel, ids("seed")))
    }

    @Test fun addCard_offersTheMissingBuiltIns() {
        assertEquals(emptyList<PanelCardKind>(), missingBuiltIns(panel))
        assertEquals(listOf(PanelCardKind.MEDIA, PanelCardKind.CALENDAR), missingBuiltIns(listOf(clock)))
        val withoutMedia = removePanelCard(panel, "m")
        assertEquals(listOf(PanelCardKind.MEDIA), missingBuiltIns(withoutMedia))
        val added = addBuiltInCard(withoutMedia, PanelCardKind.MEDIA, ids("new"))!!
        assertEquals(listOf("c", "w1", "w2", "new0"), ids(added))
        assertEquals(listOf(0, 1, 2, 3), positions(added))
        assertNull("already there", addBuiltInCard(panel, PanelCardKind.CALENDAR, ids("new")))
        assertNull("widgets come from the picker", addBuiltInCard(panel, PanelCardKind.WIDGET, ids("new")))
    }

    @Test fun addCard_alsoOffersTheOptionalCards_butAPanelIsNotSeededWithThem() {
        assertEquals(listOf(PanelCardKind.SCREEN_TIME), missingCards(panel))
        assertEquals(listOf(PanelCardKind.MEDIA, PanelCardKind.CALENDAR, PanelCardKind.SCREEN_TIME), missingCards(emptyList()))
        assertEquals(listOf(PanelCardKind.MEDIA, PanelCardKind.CALENDAR), seedPanelCards(emptyList(), ids("s")).map { it.kind })
        val added = addBuiltInCard(panel, PanelCardKind.SCREEN_TIME, ids("new"))!!
        assertEquals(PanelCardKind.SCREEN_TIME, added.last().kind)
        assertEquals(emptyList<PanelCardKind>(), missingCards(added))
    }

    @Test fun height_isClampedAndOnlyForWidgetCards() {
        assertEquals(300, setPanelCardHeight(panel, "w1", 300)!!.single { it.id == "w1" }.heightDp)
        assertEquals(PANEL_CARD_MIN_HEIGHT_DP, setPanelCardHeight(panel, "w1", 4)!!.single { it.id == "w1" }.heightDp)
        assertEquals(PANEL_CARD_MAX_HEIGHT_DP, setPanelCardHeight(panel, "w2", 5_000)!!.single { it.id == "w2" }.heightDp)
        assertNull(setPanelCardHeight(panel, "m", 300))
        assertNull(setPanelCardHeight(panel, "gone", 300))
        assertEquals("the rest is untouched", panel.filter { it.id != "w1" }, setPanelCardHeight(panel, "w1", 300)!!.filter { it.id != "w1" })
    }

    @Test fun padding_isOnByDefault_setPerWidgetCard_andKeptThroughMovesAndUndo() {
        assertEquals(true, panel.all { it.padding })
        val off = setPanelCardPadding(panel, "w1", false)!!
        assertEquals(false, off.single { it.id == "w1" }.padding)
        assertEquals("the rest is untouched", panel.filter { it.id != "w1" }, off.filter { it.id != "w1" })
        assertEquals("already off", off, setPanelCardPadding(off, "w1", false))
        assertNull("built-in cards have no widget to pad", setPanelCardPadding(panel, "m", false))
        assertNull(setPanelCardPadding(panel, "gone", false))
        assertEquals(false, movePanelCard(off, "w1", 0)!!.single { it.id == "w1" }.padding)
        assertEquals(false, setPanelCardHeight(off, "w1", 300)!!.single { it.id == "w1" }.padding)
        val removed = removePanelCard(off, "w1")
        assertEquals(false, undoPanelRemoval(off, removed, removed)!!.single { it.id == "w1" }.padding)
    }

    @Test fun undo_putsARemovedCardBackWhereItWas() {
        val after = removePanelCard(panel, "w1")
        assertEquals(setOf(11), panelWidgetIdsRemoved(panel, after))
        val undone = undoPanelRemoval(panel, after, after)!!
        assertEquals(ids(panel), ids(undone))
        assertEquals(listOf(0, 1, 2, 3), positions(undone))
        assertEquals("the very widget comes back", clock, undone.single { it.id == "w1" })
        // Cards moved meanwhile keep their new order; the removed one goes back at its old index.
        val moved = movePanelCard(after, "w2", 0)!!
        assertEquals(listOf("w2", "m", "w1", "c"), ids(undoPanelRemoval(panel, after, moved)))
        // Nothing to put back: already there, or nothing was removed.
        assertNull(undoPanelRemoval(panel, after, panel))
        assertNull(undoPanelRemoval(panel, panel, panel))
    }

    @Test fun widgetIds_ofWidgetCardsOnly() {
        assertEquals(setOf(11, 12), panelWidgetIds(panel))
        assertEquals(emptySet<Int>(), panelWidgetIds(listOf(media.copy(widgetId = 99))))
    }

    // The in-list drag: cards 100 px tall with 10 px gaps.

    private val slots = listOf(CardSlot("a", 0, 100), CardSlot("b", 110, 100), CardSlot("c", 220, 300), CardSlot("d", 530, 100))

    private fun others(key: String) = slots.filter { it.key != key }

    @Test fun reorder_swapsOncePastTheNeighboursCentre_andKeepsTheCardUnderTheFinger() {
        val a = slots[0]
        // Not past b's centre (160) yet: a's centre is at 50 + offset.
        assertNull(reorderStep(a, 100f, others("a")))
        val step = reorderStep(a, 120f, others("a"))!!
        assertEquals("b", step.with)
        // After the swap a's slot starts at 110 (b's bottom 210 minus a's 100); drawn at 120, so 10 px from the slot.
        assertEquals(10f, step.offset)
        assertEquals("drawn where it was", a.top + 120f, 110 + step.offset)
    }

    @Test fun reorder_upwards_andPastATallerCard() {
        val d = slots[3]
        assertNull(reorderStep(d, -200f, others("d")))
        val step = reorderStep(d, -220f, others("d"))!!
        assertEquals("c", step.with)
        // d moves into c's slot at 220; drawn at 530 - 220 = 310, so 90 px below the slot.
        assertEquals(90f, step.offset)
        val down = reorderStep(slots[1], 260f, others("b"))!!
        assertEquals("c", down.with)
        // b's new slot: c's bottom (520) minus b's 100 = 420; drawn at 370, so -50.
        assertEquals(-50f, down.offset)
    }

    @Test fun reorder_stopsAtTheEnds_andWithoutMovement() {
        assertNull(reorderStep(slots[0], -80f, others("a")))
        assertNull(reorderStep(slots[3], 500f, others("d")))
        assertNull(reorderStep(slots[1], 0f, others("b")))
    }
}
