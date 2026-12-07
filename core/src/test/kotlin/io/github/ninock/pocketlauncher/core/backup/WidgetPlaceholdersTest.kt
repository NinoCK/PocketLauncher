package io.github.ninock.pocketlauncher.core.backup

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetPlaceholdersTest {
    private val placeholder = LayoutItem(
        "w",
        ItemKind.WIDGET,
        Container.Page("p1"),
        Cell(1, 2),
        Span(3, 2),
        target = ItemTarget(widgetProvider = "com.clock/com.clock.W", userSerial = 0),
        extras = mapOf(PENDING_WIDGET_KEY to "0", "stack.id" to "s"),
    )
    private val layout = Layout(listOf(Page("p1", 0)), listOf(placeholder))

    @Test fun pendingWidgetSerial_readsTheMark() {
        assertEquals(14L, pendingWidgetSerial(mapOf(PENDING_WIDGET_KEY to "14")))
        assertNull(pendingWidgetSerial(emptyMap()))
        assertNull(pendingWidgetSerial(mapOf(PENDING_WIDGET_KEY to "yes")))
    }

    @Test fun fillWidgetPlaceholder_setsTheIdAndDropsTheMark() {
        val filled = fillWidgetPlaceholder(layout, "w", 31)!!.item("w")!!
        assertEquals(31, filled.target.widgetId)
        assertEquals(mapOf("stack.id" to "s"), filled.extras)
        assertEquals(placeholder.cell, filled.cell)
        assertEquals(placeholder.span, filled.span)
    }

    @Test fun fillWidgetPlaceholder_onlyFillsAnUnfilledPlaceholder() {
        assertNull(fillWidgetPlaceholder(layout, "gone", 31))
        val filled = fillWidgetPlaceholder(layout, "w", 31)!!
        assertNull(fillWidgetPlaceholder(filled, "w", 32))
        val unmarked = layout.copy(items = listOf(placeholder.copy(extras = emptyMap())))
        assertNull(fillWidgetPlaceholder(unmarked, "w", 31))
    }

    @Test fun fillPanelPlaceholder_setsTheIdAndDropsTheMark() {
        val cards = listOf(
            PanelCard("m", PanelCardKind.MEDIA),
            PanelCard("w", PanelCardKind.WIDGET, null, "com.cal/com.cal.W", 300, 1, extras = mapOf(PENDING_WIDGET_KEY to "14")),
        )
        val filled = fillPanelPlaceholder(cards, "w", 8)!!
        assertEquals(PanelCard("w", PanelCardKind.WIDGET, 8, "com.cal/com.cal.W", 300, 1), filled[1])
        assertEquals(cards[0], filled[0])
        assertNull(fillPanelPlaceholder(filled, "w", 9))
        assertNull(fillPanelPlaceholder(cards, "m", 9))
    }

    @Test fun pendingWidgetSerial_readsOnlyAWholeNumber() {
        assertEquals(0L, pendingWidgetSerial(mapOf(PENDING_WIDGET_KEY to "0")))
        assertEquals(-1L, pendingWidgetSerial(mapOf(PENDING_WIDGET_KEY to "-1")))
        assertNull(pendingWidgetSerial(mapOf(PENDING_WIDGET_KEY to "")))
        assertNull(pendingWidgetSerial(mapOf(PENDING_WIDGET_KEY to " 14")))
        assertNull(pendingWidgetSerial(mapOf(PENDING_WIDGET_KEY to "1.5")))
        assertNull(pendingWidgetSerial(mapOf(PENDING_WIDGET_KEY to "99999999999999999999")))
        assertNull(pendingWidgetSerial(mapOf("other" to "14")))
    }

    @Test fun fillWidgetPlaceholder_onlyTouchesTheItemItIsGiven() {
        val other = LayoutItem("o", ItemKind.APP, Container.Page("p1"), Cell(0, 0), target = ItemTarget.app(AppKey("com.a", "com.a.Main", 0)))
        val twin = placeholder.copy(id = "w2", cell = Cell(0, 4))
        val two = layout.copy(items = listOf(other, placeholder, twin))
        val filled = fillWidgetPlaceholder(two, "w", 31)!!
        assertEquals(listOf("o", "w", "w2"), filled.items.map { it.id })
        assertEquals(other, filled.item("o"))
        assertEquals(31, filled.item("w")!!.target.widgetId)
        assertEquals(twin, filled.item("w2"))
        assertEquals(two.pages, filled.pages)
    }

    @Test fun fillWidgetPlaceholder_refusesAnythingButAWidget_evenWithTheMark() {
        val marked = placeholder.copy(kind = ItemKind.APP)
        assertNull(fillWidgetPlaceholder(layout.copy(items = listOf(marked)), "w", 31))
    }

    @Test fun fillWidgetPlaceholder_refusesAWidgetThatAlreadyHasAnId_evenWithTheMark() {
        val filled = placeholder.copy(target = placeholder.target.copy(widgetId = 5))
        assertNull(fillWidgetPlaceholder(layout.copy(items = listOf(filled)), "w", 31))
    }

    @Test fun fillWidgetPlaceholder_refusesAMarkWithoutAProfile() {
        val bad = placeholder.copy(extras = mapOf(PENDING_WIDGET_KEY to "later"))
        assertNull(fillWidgetPlaceholder(layout.copy(items = listOf(bad)), "w", 31))
    }

    @Test fun fillPanelPlaceholder_refusesAnythingButAnUnfilledMarkedWidgetCard() {
        val mark = mapOf(PENDING_WIDGET_KEY to "14")
        val media = PanelCard("a", PanelCardKind.MEDIA, extras = mark)
        val filled = PanelCard("b", PanelCardKind.WIDGET, 4, "com.cal/com.cal.W", extras = mark)
        val unmarked = PanelCard("c", PanelCardKind.WIDGET, null, "com.cal/com.cal.W")
        val badMark = PanelCard("d", PanelCardKind.WIDGET, null, "com.cal/com.cal.W", extras = mapOf(PENDING_WIDGET_KEY to "x"))
        val cards = listOf(media, filled, unmarked, badMark)
        for (id in listOf("a", "b", "c", "d", "missing")) assertNull(id, fillPanelPlaceholder(cards, id, 9))
        assertNull(fillPanelPlaceholder(emptyList(), "a", 9))
    }

    @Test fun fillPanelPlaceholder_keepsOtherCardsAndOtherExtras() {
        val before = PanelCard("w", PanelCardKind.WIDGET, null, "com.cal/com.cal.W", extras = mapOf(PENDING_WIDGET_KEY to "14", "k" to "v"))
        val first = PanelCard("a", PanelCardKind.MEDIA)
        val last = PanelCard("z", PanelCardKind.CALENDAR, position = 2)
        val filled = fillPanelPlaceholder(listOf(first, before, last), "w", 8)!!
        assertEquals(listOf(first, before.copy(widgetId = 8, extras = mapOf("k" to "v")), last), filled)
    }
}
