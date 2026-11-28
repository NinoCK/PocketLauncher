package io.github.ninock.pocketlauncher.core.gestures

import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.core.panel.addPanelCard
import io.github.ninock.pocketlauncher.core.panel.panelWidgetIds
import io.github.ninock.pocketlauncher.core.panel.removePanelCard
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetGesturesTest {
    @Test fun fingerDirection_mapsToTheContentScrollItNeeds() {
        assertEquals(ContentScroll(vertical = true, direction = 1), contentScrollFor(SwipeDirection.UP))
        assertEquals(ContentScroll(vertical = true, direction = -1), contentScrollFor(SwipeDirection.DOWN))
        assertEquals(ContentScroll(vertical = false, direction = 1), contentScrollFor(SwipeDirection.LEFT))
        assertEquals(ContentScroll(vertical = false, direction = -1), contentScrollFor(SwipeDirection.RIGHT))
    }

    @Test fun aWidgetThatScrolledOrCanScroll_keepsTheGesture() {
        assertEquals(SwipeOwner.WIDGET, swipeOwnerOverWidget(widgetScrolled = true, canScroll = false))
        assertEquals(SwipeOwner.WIDGET, swipeOwnerOverWidget(widgetScrolled = false, canScroll = true))
        assertEquals("a static widget, or a list at its end", SwipeOwner.HOME, swipeOwnerOverWidget(widgetScrolled = false, canScroll = false))
    }

    @Test fun aWidgetWhoseContentIsBlocked_neverKeepsTheGesture() {
        // Edit mode: the content gets no touches, so it can't scroll; the swipe pages or opens the drawer as usual.
        assertEquals(SwipeOwner.HOME, swipeOwnerOverWidget(widgetScrolled = false, canScroll = true, contentBlocked = true))
        assertEquals(SwipeOwner.HOME, swipeOwnerOverWidget(widgetScrolled = true, canScroll = true, contentBlocked = true))
    }

    @Test fun panelCards_addRemoveAndWidgetIds() {
        val media = PanelCard("m", PanelCardKind.MEDIA)
        val widget = PanelCard("w", PanelCardKind.WIDGET, widgetId = 9, widgetProvider = "p/p.W")
        val cards = addPanelCard(addPanelCard(emptyList(), media), widget, at = 0)
        assertEquals(listOf("w" to 0, "m" to 1), cards.map { it.id to it.position })
        assertEquals(setOf(9), panelWidgetIds(cards))
        assertEquals(listOf("m" to 0), removePanelCard(cards, "w").map { it.id to it.position })
    }
}
