package io.github.ninock.pocketlauncher.core.gestures

import io.github.ninock.pocketlauncher.core.drag.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TwoFingersTest {
    private val slop = 10f

    // Two fingers side by side, 200 px apart.
    private val a = Point(400f, 1000f)
    private val b = Point(600f, 1000f)

    private fun move(dxA: Float, dyA: Float, dxB: Float, dyB: Float): TwoFingerMove? =
        classifyTwoFingers(a, b, Point(a.x + dxA, a.y + dyA), Point(b.x + dxB, b.y + dyB), slop)

    @Test fun bothUp_orBothDown_isASwipe_afterThreeSlops() {
        assertNull(move(0f, -29f, 0f, -29f))
        assertEquals(TwoFingerMove.SWIPE_UP, move(0f, -30f, 0f, -30f))
        assertEquals(TwoFingerMove.SWIPE_DOWN, move(0f, 30f, 0f, 30f))
        // One finger lagging still counts, as long as the middle went far enough.
        assertEquals(TwoFingerMove.SWIPE_DOWN, move(2f, 55f, -1f, 5f))
    }

    @Test fun closingOrOpening_isAPinch_afterThreeSlops() {
        assertNull(move(14f, 0f, -14f, 0f))
        assertEquals(TwoFingerMove.PINCH_IN, move(15f, 0f, -15f, 0f))
        assertEquals(TwoFingerMove.PINCH_OUT, move(-15f, 0f, 15f, 0f))
        // A pinch along a slant: one finger above the other.
        assertEquals(
            TwoFingerMove.PINCH_IN,
            classifyTwoFingers(Point(500f, 800f), Point(500f, 1200f), Point(500f, 840f), Point(500f, 1160f), slop),
        )
    }

    @Test fun aPinch_beats_theMiddleMovingLess() {
        // Both fingers drift down a little while closing a lot.
        assertEquals(TwoFingerMove.PINCH_IN, move(40f, 10f, -40f, 10f))
        // The middle moving more than the gap changes is a swipe.
        assertEquals(TwoFingerMove.SWIPE_UP, move(10f, -60f, -10f, -60f))
    }

    @Test fun sideways_orFingersGoingDifferentWays_isOther() {
        assertEquals(TwoFingerMove.OTHER, move(40f, 0f, 40f, 0f))
        assertEquals(TwoFingerMove.OTHER, move(-40f, 10f, -40f, 10f))
        // One finger going up a lot, the other down past a slop: the middle went up further than the gap opened.
        assertEquals(
            TwoFingerMove.OTHER,
            classifyTwoFingers(Point(400f, 1000f), Point(600f, 1000f), Point(400f, 900f), Point(600f, 1015f), slop),
        )
    }

    @Test fun eachMove_runsItsOwnGesture() {
        assertEquals(HomeGesture.TWO_FINGER_SWIPE_UP, TwoFingerMove.SWIPE_UP.gesture)
        assertEquals(HomeGesture.TWO_FINGER_SWIPE_DOWN, TwoFingerMove.SWIPE_DOWN.gesture)
        assertEquals(HomeGesture.PINCH_IN, TwoFingerMove.PINCH_IN.gesture)
        assertEquals(HomeGesture.PINCH_OUT, TwoFingerMove.PINCH_OUT.gesture)
        assertNull(TwoFingerMove.OTHER.gesture)
    }

    @Test fun aFingerGoingTheOtherWayByMoreThanASlop_makesTheSwipeOther_whicheverFingerItIs() {
        // Mirror of the case where the second finger lags: here the first one goes back down while the second climbs.
        assertEquals(TwoFingerMove.OTHER, move(0f, 15f, 0f, -100f))
        assertEquals(TwoFingerMove.OTHER, move(0f, -100f, 0f, 15f))
        assertEquals(TwoFingerMove.OTHER, move(0f, -15f, 0f, 100f))
        assertEquals(TwoFingerMove.OTHER, move(0f, 100f, 0f, -15f))
    }

    @Test fun aFingerGoingTheOtherWayByExactlyASlop_stillMakesASwipe() {
        assertEquals(TwoFingerMove.SWIPE_UP, move(0f, 10f, 0f, -100f))
        assertEquals(TwoFingerMove.SWIPE_UP, move(0f, -100f, 0f, 10f))
        assertEquals(TwoFingerMove.SWIPE_DOWN, move(0f, -10f, 0f, 100f))
        assertEquals(TwoFingerMove.SWIPE_DOWN, move(0f, 100f, 0f, -10f))
    }

    @Test fun aSwipeIsStillASwipe_whenTheFingersAlsoDriftSideways_untilSidewaysWins() {
        assertEquals(TwoFingerMove.SWIPE_UP, move(20f, -60f, 20f, -60f))
        assertEquals("equal travel each way is sideways", TwoFingerMove.OTHER, move(60f, -60f, 60f, -60f))
        assertEquals(TwoFingerMove.SWIPE_UP, move(59f, -60f, 59f, -60f))
    }

    @Test fun anythingBelowThreeSlops_isUndecided_whicheverWay() {
        assertNull(move(0f, 0f, 0f, 0f))
        assertNull(move(29f, 0f, 29f, 0f))
        assertNull(move(0f, 29f, 0f, 29f))
        assertNull("a pinch of 29", move(14.5f, 0f, -14.5f, 0f))
    }

    @Test fun fingersGoingOppositeWaysVertically_withTheMiddleStill_areUndecided() {
        // One finger up 40, the other down 40: the middle stays and the gap grows by about 15, short of three slops: nothing yet.
        assertNull(move(0f, -40f, 0f, 40f))
    }
}
