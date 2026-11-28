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

    @Test fun verticalSwipes_areKeptByContentThatScrollsVerticallyEitherWay() {
        val vertical = setOf(ContentScroll(vertical = true, direction = 1), ContentScroll(vertical = true, direction = -1))
        // Up or down, at a list's top or at its end: any vertical scroll keeps the swipe.
        assertEquals(vertical, keepingScrolls(SwipeDirection.UP).toSet())
        assertEquals(vertical, keepingScrolls(SwipeDirection.DOWN).toSet())
        // Sideways only the way the finger moves, so a horizontal list gives the swipe back to the pager at its end.
        assertEquals(listOf(ContentScroll(vertical = false, direction = 1)), keepingScrolls(SwipeDirection.LEFT))
        assertEquals(listOf(ContentScroll(vertical = false, direction = -1)), keepingScrolls(SwipeDirection.RIGHT))
    }

    @Test fun aListAtItsTop_keepsASwipeDown_andAtItsEnd_aSwipeUp() {
        // A list at its top can only scroll toward its end (1); at its end only toward its start (-1).
        val atTop = setOf(ContentScroll(vertical = true, direction = 1))
        val atEnd = setOf(ContentScroll(vertical = true, direction = -1))
        fun owner(direction: SwipeDirection, scrolls: Set<ContentScroll>) =
            swipeOwnerOverWidget(widgetScrolled = false, canScroll = keepingScrolls(direction).any { it in scrolls })
        assertEquals(SwipeOwner.WIDGET, owner(SwipeDirection.DOWN, atTop))
        assertEquals(SwipeOwner.WIDGET, owner(SwipeDirection.UP, atEnd))
        assertEquals(SwipeOwner.WIDGET, owner(SwipeDirection.UP, atTop))
        // A static widget keeps nothing; a vertical list doesn't keep sideways swipes.
        assertEquals(SwipeOwner.HOME, owner(SwipeDirection.DOWN, emptySet()))
        assertEquals(SwipeOwner.HOME, owner(SwipeDirection.LEFT, atTop + atEnd))
        // A horizontal list at its end gives a further swipe back to the pager.
        assertEquals(SwipeOwner.HOME, owner(SwipeDirection.LEFT, setOf(ContentScroll(vertical = false, direction = -1))))
    }

    @Test fun aWidgetThatScrolledOrCanScroll_keepsTheGesture() {
        assertEquals(SwipeOwner.WIDGET, swipeOwnerOverWidget(widgetScrolled = true, canScroll = false))
        assertEquals(SwipeOwner.WIDGET, swipeOwnerOverWidget(widgetScrolled = false, canScroll = true))
        assertEquals("a widget that can't scroll that way", SwipeOwner.HOME, swipeOwnerOverWidget(widgetScrolled = false, canScroll = false))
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
