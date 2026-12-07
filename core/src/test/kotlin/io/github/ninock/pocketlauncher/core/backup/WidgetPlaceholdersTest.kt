package io.github.ninock.pocketlauncher.core.backup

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
}
