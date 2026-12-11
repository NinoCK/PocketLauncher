package io.github.ninock.pocketlauncher.core.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDiscoverTest {
    @Test fun overlayUri_carriesThePackageUidAndProtocolVersions() {
        assertEquals("app://a.b:10123?v=7&cv=9", overlayUri("a.b", 10123))
    }

    @Test fun check_withoutGooglesService_isNoGoogleApp_whateverElse() {
        for (debuggable in listOf(true, false)) for (found in listOf(true, false)) for (signed in listOf(true, false)) {
            assertEquals(
                GoogleCheck(GoogleFeedStatus.NO_GOOGLE_APP, null),
                googleCheck(selfDebuggable = debuggable, googleServiceFound = false, bridgeFound = found, bridgeSigned = signed),
            )
        }
    }

    @Test fun check_aDebuggableLauncher_reachesGoogleDirectly() {
        assertEquals(
            GoogleCheck(GoogleFeedStatus.AVAILABLE, GoogleRoute.DIRECT),
            googleCheck(selfDebuggable = true, googleServiceFound = true, bridgeFound = false, bridgeSigned = false),
        )
    }

    @Test fun check_aReleaseLauncher_needsASignedBridge() {
        assertEquals(
            GoogleCheck(GoogleFeedStatus.AVAILABLE, GoogleRoute.BRIDGE),
            googleCheck(selfDebuggable = false, googleServiceFound = true, bridgeFound = true, bridgeSigned = true),
        )
        assertEquals(
            "a bridge signed by someone else is never used",
            GoogleCheck(GoogleFeedStatus.NO_BRIDGE, null),
            googleCheck(selfDebuggable = false, googleServiceFound = true, bridgeFound = true, bridgeSigned = false),
        )
        assertEquals(
            GoogleCheck(GoogleFeedStatus.NO_BRIDGE, null),
            googleCheck(selfDebuggable = false, googleServiceFound = true, bridgeFound = false, bridgeSigned = false),
        )
    }

    @Test fun apiVersions_pickTheCalls() {
        assertFalse(usesWindowAttached2(2))
        assertTrue(usesWindowAttached2(3))
        assertFalse(usesActivityState(3))
        assertTrue(usesActivityState(4))
        assertTrue(usesActivityState(9))
    }

    @Test fun activityState_bits() {
        assertEquals(0, overlayActivityState(started = false, resumed = false))
        assertEquals(1, overlayActivityState(started = true, resumed = false))
        assertEquals(2, overlayActivityState(started = false, resumed = true))
        assertEquals(3, overlayActivityState(started = true, resumed = true))
    }

    @Test fun ready_needsConnectionAndBit0() {
        assertTrue(overlayReady(connected = true, status = 1))
        assertTrue(overlayReady(connected = true, status = 1 or 8))
        assertFalse(overlayReady(connected = true, status = 2))
        assertFalse(overlayReady(connected = true, status = 0))
        assertFalse(overlayReady(connected = false, status = 1))
    }

    @Test fun scroll_isClampedToOpenAndClosed() {
        assertEquals(0f, overlayScroll(-0.2f))
        assertEquals(0.4f, overlayScroll(0.4f))
        assertEquals(1f, overlayScroll(1.7f))
    }

    @Test fun dragTarget_aNewSwipe_goesToTheExternalPanel_unlessOursIsOpen() {
        assertEquals(PanelDragTarget.EXTERNAL, panelDragTarget(externalPresent = true, externalSwipeRunning = false, ourProgress = 0f))
        assertEquals(PanelDragTarget.OURS, panelDragTarget(externalPresent = true, externalSwipeRunning = false, ourProgress = 0.4f))
        assertEquals(PanelDragTarget.OURS, panelDragTarget(externalPresent = false, externalSwipeRunning = false, ourProgress = 0f))
    }

    @Test fun dragTarget_aSwipeStaysWithTheExternalPanel_andIsDroppedIfItGoes() {
        assertEquals(PanelDragTarget.EXTERNAL, panelDragTarget(externalPresent = true, externalSwipeRunning = true, ourProgress = 0f))
        // Google's panel went mid-swipe: the rest of that swipe moves nothing, so our panel is never left half open.
        assertEquals(PanelDragTarget.DROP, panelDragTarget(externalPresent = false, externalSwipeRunning = true, ourProgress = 0f))
    }

    @Test fun clientOptions_areFeedAndTheThreeOthers() {
        assertEquals(15, GoogleOverlayContract.CLIENT_OPTIONS)
    }
}
