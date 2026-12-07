package io.github.ninock.pocketlauncher.core.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTransitionTest {
    private val effects = PageTransition.entries

    @Test fun slide_isNeverTouched() {
        listOf(-1.5f, -1f, -0.4f, 0f, 0.3f, 1f, 2f).forEach {
            assertEquals(PageTransform.IDENTITY, pageTransform(PageTransition.SLIDE, it, rtl = false))
        }
    }

    @Test fun aPageAtRestIsUntouched_underEveryEffect() {
        effects.forEach { assertEquals("$it", PageTransform.IDENTITY, pageTransform(it, 0f, rtl = false)) }
    }

    @Test fun aPageAWholePageAwayIsUntouched_soItStaysOffScreenAndOutOfTheWay() {
        effects.forEach { effect ->
            listOf(-3f, -1f, 1f, 2f).forEach { offset ->
                assertEquals("$effect at $offset", PageTransform.IDENTITY, pageTransform(effect, offset, rtl = false))
            }
        }
    }

    @Test fun fade_holdsPagesInPlace_andFadesThemWithTheirDistance() {
        val next = pageTransform(PageTransition.FADE, 0.25f, rtl = false)
        assertEquals(0.75f, next.alpha, 1e-6f)
        // The pager has moved the page 0.25 of its width right; the layer moves it back.
        assertEquals(-0.25f, next.translationFraction, 1e-6f)
        val previous = pageTransform(PageTransition.FADE, -0.6f, rtl = false)
        assertEquals(0.4f, previous.alpha, 1e-6f)
        assertEquals(0.6f, previous.translationFraction, 1e-6f)
        // The two pages of a drag add up to a whole page of opacity.
        assertEquals(1f, pageTransform(PageTransition.FADE, 0.3f, false).alpha + pageTransform(PageTransition.FADE, -0.7f, false).alpha, 1e-6f)
    }

    @Test fun rightToLeft_mirrorsTheTranslation_butNotTheFade() {
        val ltr = pageTransform(PageTransition.FADE, 0.25f, rtl = false)
        val rtl = pageTransform(PageTransition.FADE, 0.25f, rtl = true)
        assertEquals(ltr.alpha, rtl.alpha, 0f)
        assertEquals(-ltr.translationFraction, rtl.translationFraction, 1e-6f)
    }

    @Test fun depth_putsTheIncomingPageBehind_smallerAndFainter() {
        val incoming = pageTransform(PageTransition.DEPTH, 0.5f, rtl = false)
        assertEquals(0.5f, incoming.alpha, 1e-6f)
        assertEquals(0.875f, incoming.scale, 1e-6f)
        assertEquals(-0.5f, incoming.translationFraction, 1e-6f)
        assertTrue(incoming.layer < 0)
        // The page leaving to the left just slides.
        assertEquals(PageTransform.IDENTITY, pageTransform(PageTransition.DEPTH, -0.5f, rtl = false))
        // Just coming into reach it is invisible and at its smallest.
        val far = pageTransform(PageTransition.DEPTH, 0.999f, rtl = false)
        assertEquals(0f, far.alpha, 0.01f)
        assertEquals(0.75f, far.scale, 0.01f)
    }

    @Test fun stack_putsThePageBeforeBeneath_shrinkingAsItIsCovered() {
        val beneath = pageTransform(PageTransition.STACK, -0.5f, rtl = false)
        assertEquals(0.5f, beneath.alpha, 1e-6f)
        assertEquals(0.94f, beneath.scale, 1e-6f)
        assertEquals(0.5f, beneath.translationFraction, 1e-6f)
        assertTrue(beneath.layer < 0)
        assertEquals(PageTransform.IDENTITY, pageTransform(PageTransition.STACK, 0.5f, rtl = false))
    }

    @Test fun cube_turnsEachPageOnTheEdgeItSharesWithTheCentre() {
        val next = pageTransform(PageTransition.CUBE, 0.5f, rtl = false)
        assertEquals(45f, next.rotationYDegrees, 1e-4f)
        assertEquals(0f, next.pivotX, 0f)
        val previous = pageTransform(PageTransition.CUBE, -0.5f, rtl = false)
        assertEquals(-45f, previous.rotationYDegrees, 1e-4f)
        assertEquals(1f, previous.pivotX, 0f)
        // Nothing but turning: the pager's own slide places the pages.
        assertEquals(1f, next.alpha, 0f)
        assertEquals(0f, next.translationFraction, 0f)
        // In a right-to-left pager the next page is on the left: its shared edge is its right one.
        val mirrored = pageTransform(PageTransition.CUBE, 0.5f, rtl = true)
        assertEquals(1f, mirrored.pivotX, 0f)
        assertEquals(-45f, mirrored.rotationYDegrees, 1e-4f)
    }

    @Test fun everyEffect_isContinuousAtTheEdgeOfItsReach() {
        // Just inside a whole page the page is invisible (or edge-on), so jumping to the identity there can't be seen.
        listOf(PageTransition.FADE, PageTransition.DEPTH, PageTransition.STACK).forEach { effect ->
            listOf(-0.9999f, 0.9999f).forEach { offset ->
                val t = pageTransform(effect, offset, rtl = false)
                assertTrue("$effect at $offset", t.alpha < 0.01f || t == PageTransform.IDENTITY)
            }
        }
        assertEquals(90f, pageTransform(PageTransition.CUBE, 0.9999f, false).rotationYDegrees, 0.01f)
    }

    @Test fun effectsRunOnlyWithAnimationsOn_andNotWhilePagesAreRearranged() {
        PageTransition.entries.forEach { effect ->
            assertEquals(effect, effectiveTransition(effect, animationsOn = true, rearranging = false))
            assertEquals(PageTransition.SLIDE, effectiveTransition(effect, animationsOn = false, rearranging = false))
            assertEquals(PageTransition.SLIDE, effectiveTransition(effect, animationsOn = true, rearranging = true))
        }
    }

    @Test fun anOffsetOfNegativeZero_isAPageAtRest() {
        effects.forEach { assertEquals("$it", PageTransform.IDENTITY, pageTransform(it, -0f, rtl = false)) }
    }

    @Test fun depth_rightToLeft_mirrorsOnlyTheTranslation() {
        val ltr = pageTransform(PageTransition.DEPTH, 0.5f, rtl = false)
        val rtl = pageTransform(PageTransition.DEPTH, 0.5f, rtl = true)
        assertEquals(0.5f, rtl.translationFraction, 1e-6f)
        assertEquals(ltr.copy(translationFraction = 0.5f), rtl)
        // The page leaving stays untouched in either direction.
        assertEquals(PageTransform.IDENTITY, pageTransform(PageTransition.DEPTH, -0.5f, rtl = true))
    }

    @Test fun stack_rightToLeft_mirrorsOnlyTheTranslation() {
        val ltr = pageTransform(PageTransition.STACK, -0.5f, rtl = false)
        val rtl = pageTransform(PageTransition.STACK, -0.5f, rtl = true)
        assertEquals(-0.5f, rtl.translationFraction, 1e-6f)
        assertEquals(ltr.copy(translationFraction = -0.5f), rtl)
        assertEquals(PageTransform.IDENTITY, pageTransform(PageTransition.STACK, 0.5f, rtl = true))
    }

    @Test fun fade_ofThePageBefore_rightToLeft_isMirrored() {
        val rtl = pageTransform(PageTransition.FADE, -0.6f, rtl = true)
        assertEquals(0.4f, rtl.alpha, 1e-6f)
        assertEquals(-0.6f, rtl.translationFraction, 1e-6f)
    }

    @Test fun cube_ofThePageBefore_turnsTheOtherWay_andRightToLeftSwapsTheEdgeAgain() {
        val rtl = pageTransform(PageTransition.CUBE, -0.5f, rtl = true)
        assertEquals(45f, rtl.rotationYDegrees, 1e-4f)
        assertEquals(0f, rtl.pivotX, 0f)
        // Mirrored, the page before is the right-hand one of the pair, so the shared edge is its left.
        val ltr = pageTransform(PageTransition.CUBE, -0.5f, rtl = false)
        assertEquals(-rtl.rotationYDegrees, ltr.rotationYDegrees, 1e-4f)
        assertEquals(1f - rtl.pivotX, ltr.pivotX, 0f)
    }

    @Test fun depthAndStack_takeNoPartInTheCube_andTheirSmallestScalesDiffer() {
        // Just inside a whole page away, a waiting page has shrunk to its smallest.
        assertEquals(0.75f, pageTransform(PageTransition.DEPTH, 0.999f, rtl = false).scale, 0.001f)
        assertEquals(0.88f, pageTransform(PageTransition.STACK, -0.999f, rtl = false).scale, 0.001f)
    }

    @Test fun aPageJustOffRest_isNearlyAtRest_underEveryMovingEffect() {
        listOf(PageTransition.FADE, PageTransition.DEPTH, PageTransition.STACK, PageTransition.CUBE).forEach { effect ->
            listOf(-0.001f, 0.001f).forEach { offset ->
                val t = pageTransform(effect, offset, rtl = false)
                assertEquals("$effect at $offset alpha", 1f, t.alpha, 0.01f)
                assertEquals("$effect at $offset scale", 1f, t.scale, 0.01f)
                assertEquals("$effect at $offset turn", 0f, t.rotationYDegrees, 0.1f)
            }
        }
    }
}
