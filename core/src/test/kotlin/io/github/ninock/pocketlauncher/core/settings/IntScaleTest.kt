package io.github.ninock.pocketlauncher.core.settings

import io.github.ninock.pocketlauncher.core.layout.AUTO
import io.github.ninock.pocketlauncher.core.layout.GridLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntScaleTest {
    private val columns = IntScale(GridLimits.COLUMNS, auto = AUTO)
    private val iconSize = IntScale(70..130, step = 5)

    @Test fun autoScale_hasAutoAtZero_thenTheRange() {
        assertEquals(6, columns.positions) // Auto, 4..8
        assertEquals(4, columns.steps)
        assertEquals(AUTO, columns.valueAt(0f))
        assertEquals(4, columns.valueAt(1f))
        assertEquals(8, columns.valueAt(5f))
        assertEquals(0, columns.positionOf(AUTO))
        assertEquals(1, columns.positionOf(4))
        assertEquals(5, columns.positionOf(8))
        assertTrue(columns.isAuto(AUTO))
        assertFalse(columns.isAuto(4))
    }

    @Test fun theRowsSlider_runsOverTheValuesAlone_smallestOnTheLeft() {
        // I4: no Auto stop on the slider, so the left end is the minimum, 4, and every step right is one more.
        val slider = columns.withoutAuto()
        assertEquals(null, slider.auto)
        assertEquals(5, slider.positions)
        assertEquals((4..8).toList(), (0 until slider.positions).map { slider.valueAt(it.toFloat()) })
        assertEquals(0, slider.positionOf(4))
        assertTrue((0 until slider.positions - 1).all { slider.valueAt(it.toFloat()) < slider.valueAt(it + 1f) })
        val plain = IntScale(3..7)
        assertTrue(plain.withoutAuto() === plain)
    }

    @Test fun autoShowsWhereItResolvesTo_otherValuesAtTheirOwnStop() {
        // Auto on a 393 dp phone stands for 5 columns: the thumb sits on 5, not at the left end.
        assertEquals(5, columns.shownValue(AUTO, resolved = 5))
        assertEquals(4, columns.shownValue(AUTO, resolved = 4))
        assertEquals(4, columns.shownValue(AUTO, resolved = null))
        assertEquals(6, columns.shownValue(6, resolved = 5))
        // A stored 3 from before the minimum was 4 shows (and stores) as 4.
        assertEquals(4, columns.shownValue(3, resolved = 5))
        assertEquals(8, columns.shownValue(AUTO, resolved = 11))
    }

    @Test fun autoAndValues_roundTrip() {
        val values = listOf(AUTO) + GridLimits.COLUMNS.toList()
        values.forEach { assertEquals(it, columns.valueAt(columns.positionOf(it).toFloat())) }
        val rows = IntScale(GridLimits.ROWS, auto = AUTO)
        (listOf(AUTO) + GridLimits.ROWS.toList()).forEach { assertEquals(it, rows.valueAt(rows.positionOf(it).toFloat())) }
    }

    @Test fun positions_roundToTheNearestStop_andClampAtTheEnds() {
        assertEquals(AUTO, columns.valueAt(0.4f))
        assertEquals(4, columns.valueAt(0.6f))
        assertEquals(8, columns.valueAt(42f))
        assertEquals(AUTO, columns.valueAt(-3f))
        assertEquals(AUTO, columns.valueAt(Float.NaN))
    }

    @Test fun valuesOutsideTheRange_clampButNeverBecomeAuto() {
        // 1 to 3 are below the range, not the sentinel: they show (and store) as 4.
        assertEquals(1, columns.positionOf(1))
        assertEquals(1, columns.positionOf(3))
        assertEquals(5, columns.positionOf(99))
        assertEquals(4, columns.snap(-5))
        assertEquals(AUTO, columns.snap(AUTO))
    }

    @Test fun steppedScale_snapsToTheNearestStep() {
        assertEquals(13, iconSize.positions)
        assertEquals(11, iconSize.steps)
        assertEquals(70, iconSize.valueAt(0f))
        assertEquals(100, iconSize.valueAt(6f))
        assertEquals(130, iconSize.valueAt(12f))
        assertEquals(6, iconSize.positionOf(100))
        assertEquals(70, iconSize.snap(72))
        assertEquals(75, iconSize.snap(73))
        assertEquals(130, iconSize.snap(500))
        assertEquals(70, iconSize.snap(0))
    }

    @Test fun scaleWithoutAuto_startsAtTheRange() {
        val drawer = IntScale(3..7)
        assertEquals(5, drawer.positions)
        assertEquals(3, drawer.valueAt(0f))
        assertEquals(0, drawer.positionOf(3))
        assertFalse(drawer.isAuto(0))
        assertEquals(3, drawer.snap(0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun autoInsideTheRange_isRejected() {
        IntScale(0..5, auto = 0)
    }
}
