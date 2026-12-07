package io.github.ninock.pocketlauncher.home.widget

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StackSwipesTest {
    private class FakeStack(override val z: Int, private var area: Rect?) : StackSwipes.Target {
        val drags = ArrayList<Float>()
        val releases = ArrayList<Float>()

        override fun bounds(): Rect? = area

        override fun drag(dy: Float) {
            drags += dy
        }

        override fun release(velocity: Float) {
            releases += velocity
        }
    }

    private val inside = Offset(50f, 50f)
    private val swipes = StackSwipes()

    private fun stack(z: Int = 0, area: Rect? = Rect(0f, 0f, 100f, 100f)) = FakeStack(z, area)

    @Test fun aVerticalSwipeThatStartsOnAStack_isTheStacks_andItFollowsIt() {
        val target = stack()
        swipes.register("s", target)
        assertTrue(swipes.claim(SwipeDirection.UP, inside))
        assertTrue(swipes.claimed)
        swipes.drag(-12f)
        swipes.drag(-3f)
        swipes.release(-900f)
        assertEquals(listOf(-12f, -3f), target.drags)
        assertEquals(listOf(-900f), target.releases)
        assertFalse("the swipe is over", swipes.claimed)
        swipes.drag(5f)
        swipes.release(1f)
        assertEquals("nothing reaches the stack after its release", 2, target.drags.size)
        assertEquals(1, target.releases.size)
    }

    @Test fun aDownSwipeIsClaimedToo_butSidewaysOnesNeverAre() {
        swipes.register("s", stack())
        assertTrue(swipes.claim(SwipeDirection.DOWN, inside))
        assertFalse(swipes.claim(SwipeDirection.LEFT, inside))
        assertFalse(swipes.claimed)
        assertFalse(swipes.claim(SwipeDirection.RIGHT, inside))
    }

    @Test fun aSwipeThatStartsOffEveryStack_isHomes() {
        val target = stack(area = Rect(0f, 0f, 100f, 100f))
        swipes.register("s", target)
        assertFalse(swipes.claim(SwipeDirection.UP, Offset(150f, 50f)))
        swipes.drag(4f)
        swipes.release(10f)
        assertTrue(target.drags.isEmpty())
        assertTrue(target.releases.isEmpty())
    }

    @Test fun aStackNotPlacedYet_cannotBeClaimed() {
        swipes.register("s", stack(area = null))
        assertFalse(swipes.claim(SwipeDirection.UP, inside))
    }

    @Test fun whereStacksOverlap_theOneDrawnOnTopTakesTheSwipe() {
        val below = stack(z = 1)
        val above = stack(z = 3)
        val between = stack(z = 2)
        swipes.register("a", below)
        swipes.register("b", above)
        swipes.register("c", between)
        assertTrue(swipes.claim(SwipeDirection.DOWN, inside))
        swipes.drag(7f)
        assertEquals(listOf(7f), above.drags)
        assertTrue(below.drags.isEmpty() && between.drags.isEmpty())
    }

    @Test fun aNewClaim_forgetsTheOldOne() {
        val target = stack()
        swipes.register("s", target)
        assertTrue(swipes.claim(SwipeDirection.UP, inside))
        // The next gesture starts before the last one released (it was cancelled): a refused claim leaves nothing active.
        assertFalse(swipes.claim(SwipeDirection.UP, Offset(500f, 500f)))
        assertFalse(swipes.claimed)
        swipes.drag(1f)
        assertTrue(target.drags.isEmpty())
    }

    @Test fun aStackThatLeavesTheScreen_isNoLongerClaimed_andEndsTheSwipeItWasFollowing() {
        val target = stack()
        swipes.register("s", target)
        assertTrue(swipes.claim(SwipeDirection.UP, inside))
        swipes.unregister("s", target)
        assertFalse(swipes.claimed)
        assertFalse(swipes.claim(SwipeDirection.UP, inside))
    }

    @Test fun unregisteringAReplacedTarget_keepsTheNewOne() {
        val old = stack()
        val replacement = stack()
        swipes.register("s", old)
        swipes.register("s", replacement)
        // The old tile's disposal runs after the new one registered: it must not remove the replacement.
        swipes.unregister("s", old)
        assertTrue(swipes.claim(SwipeDirection.UP, inside))
        swipes.drag(2f)
        assertEquals(listOf(2f), replacement.drags)
        assertTrue(old.drags.isEmpty())
    }

    @Test fun unregisteringAnotherStacksTarget_doesNotEndTheSwipeUnderWay() {
        val following = stack()
        val other = stack(area = Rect(200f, 200f, 300f, 300f))
        swipes.register("a", following)
        swipes.register("b", other)
        assertTrue(swipes.claim(SwipeDirection.UP, inside))
        swipes.unregister("b", other)
        assertTrue(swipes.claimed)
        swipes.drag(3f)
        assertEquals(listOf(3f), following.drags)
    }

    @Test fun anIdleSwipes_ignoresDragsAndReleases() {
        swipes.drag(1f)
        swipes.release(1f)
        assertFalse(swipes.claimed)
    }
}
