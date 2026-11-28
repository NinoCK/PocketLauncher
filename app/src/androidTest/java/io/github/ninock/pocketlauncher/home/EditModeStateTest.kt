package io.github.ninock.pocketlauncher.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.Layer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * Edit mode's one progress value (H2): the EDIT layer is in the stack exactly while it is above 0, leaving turns around
 * smoothly from wherever it is, and the long press it grew out of is kept until it has gone. Driven on the test's own
 * clock, frame by frame.
 */
class EditModeStateTest {
    @get:Rule val rule = createComposeRule()

    private lateinit var s: HomeState

    private fun start() {
        rule.mainClock.autoAdvance = false
        rule.setContent { s = rememberHomeState() }
        rule.waitForIdle()
    }

    @Test fun enteringAndLeaving_theLayerStaysUntilItHasGone() {
        start()
        rule.runOnIdle { s.enterEditMode(Offset(40f, 80f)) }
        rule.runOnIdle {
            assertTrue(s.editMode)
            assertEquals(Layer.EDIT, s.layers.top)
            assertEquals(Offset(40f, 80f), s.editPressedAt)
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle {
            assertEquals(1f, s.editProgress, 0.005f)
            s.onBack()
        }
        rule.mainClock.advanceTimeBy(48)
        rule.runOnIdle {
            assertFalse("leaving: no longer edit mode", s.editMode)
            assertTrue("on its way out: ${s.editProgress}", s.editProgress > 0f && s.editProgress < 1f)
            assertEquals("still in the stack while above 0", Layer.EDIT, s.layers.top)
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle {
            assertEquals(0f, s.editProgress)
            assertNull(s.layers.top)
            assertNull(s.editPressedAt)
        }
    }

    @Test fun aQuickLeaveWhileComingIn_turnsAroundFromWhereItIs() {
        start()
        rule.runOnIdle { s.enterEditMode(Offset(10f, 10f)) }
        rule.mainClock.advanceTimeBy(48)
        var before = 0f
        rule.runOnIdle {
            before = s.editProgress
            assertTrue("part of the way in: $before", before in 0.05f..0.95f)
            s.exitEditMode()
        }
        rule.mainClock.advanceTimeBy(16)
        rule.runOnIdle {
            // No jump to either end: it carries on from where it was, then turns back.
            assertTrue("jumped from $before to ${s.editProgress}", abs(s.editProgress - before) < 0.2f)
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle {
            assertEquals(0f, s.editProgress)
            assertNull(s.layers.top)
        }
    }

    @Test fun comingBackWhileLeaving_keepsTheLayerAndThePressedPoint() {
        start()
        rule.runOnIdle { s.enterEditMode(Offset(10f, 20f)) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { s.exitEditMode() }
        rule.mainClock.advanceTimeBy(32)
        rule.runOnIdle { s.enterEditMode(Offset(300f, 300f)) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle {
            assertTrue(s.editMode)
            assertEquals(1f, s.editProgress, 0.005f)
            assertEquals(listOf(Layer.EDIT), s.layers.layers)
            // Turned around, it still grows out of where it first came from.
            assertEquals(Offset(10f, 20f), s.editPressedAt)
        }
    }

    @Test fun aReturnToHome_putsEditModeAwayAtOnce() {
        start()
        rule.runOnIdle { s.enterEditMode() }
        rule.mainClock.advanceTimeBy(100)
        rule.runOnIdle { s.onHome(HomeEvent.RETURNED_TO_HOME) }
        rule.mainClock.advanceTimeBy(16)
        rule.runOnIdle {
            assertEquals(0f, s.editProgress)
            assertFalse(s.editMode)
            assertNull(s.layers.top)
        }
    }

    @Test fun homePressed_leavesEditMode_theWayItCame() {
        start()
        rule.runOnIdle { s.enterEditMode() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.mainClock.advanceTimeBy(16)
        rule.runOnIdle {
            assertFalse(s.editMode)
            assertTrue("animated, not snapped", s.editProgress > 0f)
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { assertNull(s.layers.top) }
    }
}
