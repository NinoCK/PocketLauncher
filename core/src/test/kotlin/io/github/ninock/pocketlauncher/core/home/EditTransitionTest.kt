package io.github.ninock.pocketlauncher.core.home

import io.github.ninock.pocketlauncher.core.drag.EDIT_PAGE_PIVOT_Y
import io.github.ninock.pocketlauncher.core.drag.EDIT_PAGE_SCALE
import io.github.ninock.pocketlauncher.core.drag.PageScale
import io.github.ninock.pocketlauncher.core.drag.pageScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EditTransitionTest {
    private val h = 600f
    private val w = 400f

    /** Where a point of the pages (fractions) is drawn, in px, at edit progress [edit] grown out of [pressed]. */
    private fun drawnAt(point: PagePoint, edit: Float, pressed: PagePoint?): Pair<Float, Float> {
        val scale = pageScale(h, edit, 0f, 52f)
        val origin = pageOrigin(scale, edit, 0f, pressed)
        val x = origin.x * w + (point.x - origin.x) * w * scale.scale
        val y = origin.y * h + (point.y - origin.y) * h * scale.scale
        return x to y
    }

    @Test fun withoutAPress_theOriginIsEditModesOwn() {
        val scale = pageScale(h, 0.5f, 0f, 52f)
        assertEquals(PagePoint(0.5f, scale.pivotY), pageOrigin(scale, 0.5f, 0f, pressed = null))
    }

    @Test fun editMode_growsOutOfTheLongPress_andSettlesInItsOwnPlace() {
        val pressed = PagePoint(0.1f, 0.2f)
        val start = pageOrigin(pageScale(h, 0f, 0f, 52f), 0f, 0f, pressed)
        assertEquals("at the start, the pressed point", pressed.x, start.x, 0.0001f)
        assertEquals(pressed.y, start.y, 0.0001f)
        val settled = pageOrigin(pageScale(h, 1f, 0f, 52f), 1f, 0f, pressed)
        assertEquals("once in, edit mode's own origin", PagePoint(0.5f, EDIT_PAGE_PIVOT_Y), settled)
        // Settled, a press anywhere gives the same pages.
        assertEquals(drawnAt(PagePoint(0f, 0f), 1f, null), drawnAt(PagePoint(0f, 0f), 1f, pressed))
        assertEquals(drawnAt(PagePoint(1f, 1f), 1f, PagePoint(0.9f, 0.9f)), drawnAt(PagePoint(1f, 1f), 1f, pressed))
        // Halfway in, the origin is halfway between.
        val half = pageOrigin(pageScale(h, 0.5f, 0f, 52f), 0.5f, 0f, pressed)
        assertEquals(0.3f, half.x, 0.0001f)
        assertEquals((0.2f + EDIT_PAGE_PIVOT_Y) / 2f, half.y, 0.0001f)
    }

    @Test fun whatIsUnderTheFinger_staysPutAtFirst() {
        val pressed = PagePoint(0.1f, 0.2f)
        val (x0, y0) = drawnAt(pressed, 0f, pressed)
        val (x1, y1) = drawnAt(pressed, 0.2f, pressed)
        // A fifth of the way in, the pressed point has moved a fraction of a pixel; the far corner has moved far more.
        assertTrue(abs(x1 - x0) < 1.5f && abs(y1 - y0) < 1.5f)
        val (cx0, cy0) = drawnAt(PagePoint(1f, 1f), 0f, pressed)
        val (cx1, cy1) = drawnAt(PagePoint(1f, 1f), 0.2f, pressed)
        assertTrue(abs(cx1 - cx0) > 5f && abs(cy1 - cy0) > 5f)
    }

    @Test fun aDrag_keepsItsOwnOrigin() {
        val pressed = PagePoint(0.1f, 0.9f)
        val drag = pageScale(h, 0f, 1f, 52f)
        assertEquals(PagePoint(0.5f, drag.pivotY), pageOrigin(drag, 0f, 1f, pressed))
        val both = pageScale(h, 1f, 1f, 52f)
        assertEquals(PagePoint(0.5f, both.pivotY), pageOrigin(both, 1f, 1f, pressed))
    }

    @Test fun aPressOutsideThePages_isKeptAtTheirEdge() {
        val origin = pageOrigin(pageScale(h, 0f, 0f, 52f), 0f, 0f, PagePoint(0.5f, 1.4f))
        assertEquals(1f, origin.y)
    }

    @Test fun theSpringsBounce_carriesThePagesALittlePastTheirEditSize_neverPastFullSize() {
        assertTrue(pageScale(h, 1.02f, 0f, 52f).scale < EDIT_PAGE_SCALE)
        assertEquals(1f, pageScale(h, -0.05f, 0f, 52f).scale)
        assertEquals(PageScale(EDIT_PAGE_SCALE, EDIT_PAGE_PIVOT_Y), pageScale(h, 1f, 0f, 52f))
    }

    @Test fun thePagesRise_onlyWhenTheLiftOutgrowsTheirShrink() {
        val origin = PagePoint(0.5f, EDIT_PAGE_PIVOT_Y)
        val bottomShift = (1f - EDIT_PAGE_SCALE) * (1f - EDIT_PAGE_PIVOT_Y) * h
        assertEquals(0f, pagesRaise(EDIT_PAGE_SCALE, origin, h, lift = bottomShift - 1f), 0.0001f)
        assertEquals(10f, pagesRaise(EDIT_PAGE_SCALE, origin, h, lift = bottomShift + 10f), 0.001f)
        assertEquals("no lift, no rise", 0f, pagesRaise(1f, origin, h, lift = 0f), 0.0001f)
    }

    @Test fun theBarsButtons_riseOneAfterTheOther_andArriveTogether() {
        // Before its turn, a button hasn't moved.
        assertEquals(0f, staggered(0.1f, index = 1), 0.0001f)
        assertEquals(0f, staggered(0.3f, index = 2), 0.0001f)
        // In order: at any point the first is furthest along.
        listOf(0.2f, 0.4f, 0.6f, 0.8f).forEach { p ->
            assertTrue(staggered(p, 0) >= staggered(p, 1))
            assertTrue(staggered(p, 1) >= staggered(p, 2))
        }
        listOf(0.6f, 0.8f).forEach { p ->
            assertTrue(staggered(p, 0) > staggered(p, 1))
            assertTrue(staggered(p, 1) > staggered(p, 2))
        }
        // Together at the end, and past it with the bounce.
        (0..2).forEach { assertEquals(1f, staggered(1f, it), 0.0001f) }
        (0..2).forEach { assertTrue(staggered(1.02f, it) > 1f) }
    }

    @Test fun leaving_theButtonsGoInReverseOrder() {
        // As the progress falls, the last button is gone first.
        val goneAt = (0..2).map { i -> (100 downTo 0).map { it / 100f }.first { staggered(it, i) == 0f } }
        assertTrue(goneAt[2] > goneAt[1] && goneAt[1] > goneAt[0])
    }

    @Test fun fades_stayBetweenNothingAndFull() {
        assertEquals(0f, editFade(-0.1f))
        assertEquals(1f, editFade(1.03f))
        assertEquals(0.4f, editFade(0.4f))
        assertTrue(EDIT_DIM in 0.05f..0.35f)
    }
}
