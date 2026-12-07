package io.github.ninock.pocketlauncher.core.gestures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGestureRulesTest {
    private val home = SwipeContext(panelAvailable = true)

    @Test fun swipeDown_runsTheSwipeDownAction_andSwipeUp_opensTheDrawer() {
        assertEquals(HomeSwipe.SWIPE_DOWN, resolveHomeSwipe(SwipeDirection.DOWN, home))
        assertEquals(HomeSwipe.DRAWER, resolveHomeSwipe(SwipeDirection.UP, home))
    }

    @Test fun aSwipeDown_fromTheRightHalf_runsTheRightHalfsGesture_fromTheMiddleOn() {
        // L18: the halves meet at the middle; the middle itself is the right half's.
        assertEquals(HomeGesture.SWIPE_DOWN, swipeDownGesture(startX = 0f, width = 1080f))
        assertEquals(HomeGesture.SWIPE_DOWN, swipeDownGesture(startX = 539.9f, width = 1080f))
        assertEquals(HomeGesture.SWIPE_DOWN_RIGHT, swipeDownGesture(startX = 540f, width = 1080f))
        assertEquals(HomeGesture.SWIPE_DOWN_RIGHT, swipeDownGesture(startX = 1079f, width = 1080f))
        // Home not measured yet: the whole width's gesture, as before L18.
        assertEquals(HomeGesture.SWIPE_DOWN, swipeDownGesture(startX = 10f, width = 0f))
    }

    @Test fun nothingIsClaimed_whileALayerIsOpen_orADragOwnsTheStream() {
        val icon = SwipeContext(panelAvailable = true, icon = IconSwipes(GestureAction.Search, GestureAction.Flashlight))
        SwipeDirection.entries.forEach { direction ->
            assertEquals(HomeSwipe.NONE, resolveHomeSwipe(direction, icon.copy(layerOpen = true)))
            assertEquals(HomeSwipe.NONE, resolveHomeSwipe(direction, icon.copy(dragging = true)))
        }
    }

    @Test fun swipeRight_opensThePanel_onTheFirstPage_orFromTheLeftEdge() {
        assertEquals(HomeSwipe.PANEL, resolveHomeSwipe(SwipeDirection.RIGHT, home.copy(onFirstPage = true)))
        assertEquals(HomeSwipe.PANEL, resolveHomeSwipe(SwipeDirection.RIGHT, home.copy(fromLeftEdge = true)))
        // Mid-pager the pager pages back; sideways left always pages.
        assertEquals(HomeSwipe.NONE, resolveHomeSwipe(SwipeDirection.RIGHT, home))
        assertEquals(HomeSwipe.NONE, resolveHomeSwipe(SwipeDirection.LEFT, home.copy(onFirstPage = true, fromLeftEdge = true)))
        // A build without the panel leaves the swipe to the pager.
        assertEquals(HomeSwipe.NONE, resolveHomeSwipe(SwipeDirection.RIGHT, SwipeContext(onFirstPage = true, fromLeftEdge = true)))
    }

    @Test fun anIconsOwnSwipeAction_winsThatWay_only() {
        val upOnly = home.copy(onFirstPage = true, icon = IconSwipes(up = GestureAction.Search))
        assertEquals(HomeSwipe.ICON, resolveHomeSwipe(SwipeDirection.UP, upOnly))
        // Without one down, the icon swipes down as home does; sideways always pages or opens the panel.
        assertEquals(HomeSwipe.SWIPE_DOWN, resolveHomeSwipe(SwipeDirection.DOWN, upOnly))
        assertEquals(HomeSwipe.PANEL, resolveHomeSwipe(SwipeDirection.RIGHT, upOnly))
        assertEquals(HomeSwipe.NONE, resolveHomeSwipe(SwipeDirection.LEFT, upOnly))
        val downOnly = home.copy(icon = IconSwipes(down = GestureAction.QuickSettings))
        assertEquals(HomeSwipe.ICON, resolveHomeSwipe(SwipeDirection.DOWN, downOnly))
        assertEquals(HomeSwipe.DRAWER, resolveHomeSwipe(SwipeDirection.UP, downOnly))
    }

    @Test fun theLeftEdgeSwipeRight_isAlwaysThePanels_evenOverAWidget() {
        assertFalse(widgetMayKeepSwipe(SwipeDirection.RIGHT, fromLeftEdge = true, panelAvailable = true))
        // Away from the edge, or any other way, a widget that scrolls keeps the swipe (D's rule).
        assertTrue(widgetMayKeepSwipe(SwipeDirection.RIGHT, fromLeftEdge = false, panelAvailable = true))
        assertTrue(widgetMayKeepSwipe(SwipeDirection.LEFT, fromLeftEdge = true, panelAvailable = true))
        assertTrue(widgetMayKeepSwipe(SwipeDirection.UP, fromLeftEdge = true, panelAvailable = true))
        assertTrue(widgetMayKeepSwipe(SwipeDirection.DOWN, fromLeftEdge = true, panelAvailable = true))
        // Without a panel the edge is nothing special.
        assertTrue(widgetMayKeepSwipe(SwipeDirection.RIGHT, fromLeftEdge = true, panelAvailable = false))
    }

    @Test fun theOpenPanel_closesWithASwipeLeft_only() {
        assertTrue(panelCloseSwipe(SwipeDirection.LEFT))
        listOf(SwipeDirection.RIGHT, SwipeDirection.UP, SwipeDirection.DOWN).forEach { assertFalse(panelCloseSwipe(it)) }
    }

    @Test fun aClaimedSwipeDown_firesAfterThreeSlops() {
        assertFalse(downSwipeFires(20f, touchSlop = 8f))
        assertTrue(downSwipeFires(24f, touchSlop = 8f))
        assertFalse("upwards never fires", downSwipeFires(-30f, touchSlop = 8f))
    }

    @Test fun anIconsSwipe_firesAfterThreeSlops_itsOwnWay() {
        assertFalse(iconSwipeFires(SwipeDirection.UP, -20f, touchSlop = 8f))
        assertTrue(iconSwipeFires(SwipeDirection.UP, -24f, touchSlop = 8f))
        assertFalse(iconSwipeFires(SwipeDirection.UP, 30f, touchSlop = 8f))
        assertTrue(iconSwipeFires(SwipeDirection.DOWN, 24f, touchSlop = 8f))
        assertFalse(iconSwipeFires(SwipeDirection.DOWN, -30f, touchSlop = 8f))
    }

    @Test fun notifications_tryThePlatform_thenTheService_thenHintOnce_thenAMessage() {
        assertEquals(SystemRoute.PLATFORM, notificationsRoute(platformUsable = true, serviceOn = false, hintShown = false))
        assertEquals(SystemRoute.SERVICE, notificationsRoute(platformUsable = false, serviceOn = true, hintShown = true))
        assertEquals(SystemRoute.HINT, notificationsRoute(platformUsable = false, serviceOn = false, hintShown = false))
        assertEquals(SystemRoute.MESSAGE, notificationsRoute(platformUsable = false, serviceOn = false, hintShown = true))
    }

    @Test fun locking_needsTheService() {
        assertEquals(SystemRoute.SERVICE, lockRoute(serviceOn = true, hintShown = false))
        assertEquals(SystemRoute.HINT, lockRoute(serviceOn = false, hintShown = false))
        assertEquals(SystemRoute.MESSAGE, lockRoute(serviceOn = false, hintShown = true))
    }

    @Test fun doubleTap_runsOnlyWhenSet_andWithNothingOpen() {
        assertTrue(doubleTapRuns(GestureAction.LockScreen, layerOpen = false))
        assertTrue(doubleTapRuns(GestureAction.EditHome, layerOpen = false))
        assertFalse(doubleTapRuns(GestureAction.LockScreen, layerOpen = true))
        assertFalse(doubleTapRuns(GestureAction.None, layerOpen = false))
    }

    @Test fun typing_startsSearchWithPrintableCharactersOnly() {
        assertEquals("a", typedSearchText('a'.code, ctrl = false, meta = false, repeatCount = 0))
        assertEquals("Ω", typedSearchText('Ω'.code, ctrl = false, meta = false, repeatCount = 0))
        assertEquals("7", typedSearchText('7'.code, ctrl = false, meta = false, repeatCount = 0))
        assertEquals("€", typedSearchText('€'.code, ctrl = false, meta = false, repeatCount = 0))
        assertEquals("😀", typedSearchText(0x1F600, ctrl = false, meta = false, repeatCount = 0))
        assertNull("no character", typedSearchText(0, ctrl = false, meta = false, repeatCount = 0))
        assertNull("a dead key's accent", typedSearchText(0x80000000.toInt() or 0x301, ctrl = false, meta = false, repeatCount = 0))
        assertNull("space", typedSearchText(' '.code, ctrl = false, meta = false, repeatCount = 0))
        assertNull("enter", typedSearchText('\n'.code, ctrl = false, meta = false, repeatCount = 0))
        assertNull("tab", typedSearchText('\t'.code, ctrl = false, meta = false, repeatCount = 0))
        assertNull("ctrl+a", typedSearchText('a'.code, ctrl = true, meta = false, repeatCount = 0))
        assertNull("meta+a", typedSearchText('a'.code, ctrl = false, meta = true, repeatCount = 0))
        assertNull("a held key repeating", typedSearchText('a'.code, ctrl = false, meta = false, repeatCount = 1))
    }

    @Test fun typing_aCodePointBeyondUnicode_isNotAKey() {
        assertNull(typedSearchText(0x110000, ctrl = false, meta = false, repeatCount = 0))
        assertNull(typedSearchText(Int.MAX_VALUE, ctrl = false, meta = false, repeatCount = 0))
    }

    @Test fun typing_unassignedAndPrivateUseCharacters_arentTyped() {
        assertNull("unassigned", typedSearchText(0x0378, ctrl = false, meta = false, repeatCount = 0))
        assertNull("private use", typedSearchText(0xE000, ctrl = false, meta = false, repeatCount = 0))
        assertNull("the last code point, a noncharacter", typedSearchText(0x10FFFF, ctrl = false, meta = false, repeatCount = 0))
        assertNull("plane 15 private use", typedSearchText(0xF0000, ctrl = false, meta = false, repeatCount = 0))
    }

    @Test fun typing_otherControlAndWhitespaceCharacters_arentTyped() {
        assertNull("delete", typedSearchText(0x7F, ctrl = false, meta = false, repeatCount = 0))
        assertNull("a C1 control", typedSearchText(0x85, ctrl = false, meta = false, repeatCount = 0))
        assertNull("escape", typedSearchText(0x1B, ctrl = false, meta = false, repeatCount = 0))
        assertNull("an em space", typedSearchText(0x2003, ctrl = false, meta = false, repeatCount = 0))
        assertNull("the ideographic space", typedSearchText(0x3000, ctrl = false, meta = false, repeatCount = 0))
        assertEquals("the character just past the controls", "!", typedSearchText('!'.code, ctrl = false, meta = false, repeatCount = 0))
    }

    @Test fun typing_aModifierWithARepeat_isStillNothing() {
        assertNull(typedSearchText('a'.code, ctrl = true, meta = true, repeatCount = 3))
        assertEquals("the first press has a repeat count of 0", "a", typedSearchText('a'.code, ctrl = false, meta = false, repeatCount = 0))
        assertNull("a negative key code", typedSearchText(-1, ctrl = false, meta = false, repeatCount = 0))
    }

    @Test fun anIconsSwipe_doesNotFireBeforeItHasMoved_andFiresAtExactlyThreeSlops() {
        assertFalse(iconSwipeFires(SwipeDirection.UP, 0f, touchSlop = 8f))
        assertFalse(iconSwipeFires(SwipeDirection.DOWN, 0f, touchSlop = 8f))
        assertTrue("exactly three slops", iconSwipeFires(SwipeDirection.UP, -24f, touchSlop = 8f))
        assertFalse("just short", iconSwipeFires(SwipeDirection.UP, -23.9f, touchSlop = 8f))
    }

    @Test fun sidewaysSwipes_neverTakeAnIconsAction() {
        // Even an icon with both swipes set leaves the sideways ones to the panel and the pager.
        val icon = SwipeContext(panelAvailable = true, onFirstPage = true, icon = IconSwipes(GestureAction.Search, GestureAction.Search))
        assertEquals(HomeSwipe.PANEL, resolveHomeSwipe(SwipeDirection.RIGHT, icon))
        assertEquals(HomeSwipe.NONE, resolveHomeSwipe(SwipeDirection.LEFT, icon))
    }

    @Test fun swipeRight_needsThePanel_whateverElseIsTrue() {
        val noPanel = SwipeContext(panelAvailable = false, onFirstPage = true, fromLeftEdge = true)
        assertEquals(HomeSwipe.NONE, resolveHomeSwipe(SwipeDirection.RIGHT, noPanel))
        assertEquals(HomeSwipe.DRAWER, resolveHomeSwipe(SwipeDirection.UP, noPanel))
        assertEquals(HomeSwipe.SWIPE_DOWN, resolveHomeSwipe(SwipeDirection.DOWN, noPanel))
    }
}
