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
        assertEquals(7, columns.positions) // Auto, 3..8
        assertEquals(5, columns.steps)
        assertEquals(AUTO, columns.valueAt(0f))
        assertEquals(3, columns.valueAt(1f))
        assertEquals(8, columns.valueAt(6f))
        assertEquals(0, columns.positionOf(AUTO))
        assertEquals(1, columns.positionOf(3))
        assertEquals(6, columns.positionOf(8))
        assertTrue(columns.isAuto(AUTO))
        assertFalse(columns.isAuto(3))
    }

    @Test fun autoAndValues_roundTrip() {
        val values = listOf(AUTO) + GridLimits.COLUMNS.toList()
        values.forEach { assertEquals(it, columns.valueAt(columns.positionOf(it).toFloat())) }
        val rows = IntScale(GridLimits.ROWS, auto = AUTO)
        (listOf(AUTO) + GridLimits.ROWS.toList()).forEach { assertEquals(it, rows.valueAt(rows.positionOf(it).toFloat())) }
    }

    @Test fun positions_roundToTheNearestStop_andClampAtTheEnds() {
        assertEquals(AUTO, columns.valueAt(0.4f))
        assertEquals(3, columns.valueAt(0.6f))
        assertEquals(8, columns.valueAt(42f))
        assertEquals(AUTO, columns.valueAt(-3f))
        assertEquals(AUTO, columns.valueAt(Float.NaN))
    }

    @Test fun valuesOutsideTheRange_clampButNeverBecomeAuto() {
        // 1 and 2 are below the range, not the sentinel: they show (and store) as 3.
        assertEquals(1, columns.positionOf(1))
        assertEquals(1, columns.positionOf(2))
        assertEquals(6, columns.positionOf(99))
        assertEquals(3, columns.snap(-5))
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
