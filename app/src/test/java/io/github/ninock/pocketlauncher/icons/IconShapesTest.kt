package io.github.ninock.pocketlauncher.icons

import io.github.ninock.pocketlauncher.core.icons.IconShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The outlines icons are cut to (graphics-shapes and Material shapes), generated on the JVM. */
class IconShapesTest {
    private val drawn = IconShape.entries - IconShape.SYSTEM

    @Test fun theSystemShape_isTheDevicesMask_notAPolygon() {
        assertNull(IconShapes.polygon(IconShape.SYSTEM))
        assertTrue(IconShapes.outline(IconShape.SYSTEM, 100).isEmpty())
    }

    @Test fun everyShape_fillsTheUnitSquare() {
        for (shape in drawn) {
            val polygon = IconShapes.polygon(shape)!!
            assertTrue("$shape has an outline", polygon.cubics.isNotEmpty())
            val (left, top, right, bottom) = polygon.calculateBounds().toList()
            val slack = 0.01f
            assertTrue("$shape inside 0..1: $left $top $right $bottom", left >= -slack && top >= -slack && right <= 1 + slack && bottom <= 1 + slack)
            // Square shapes: they span the whole box both ways, so the icon is as large as the icon size allows.
            assertEquals("$shape width", 1f, right - left, 0.03f)
            assertEquals("$shape height", 1f, bottom - top, 0.03f)
            assertEquals("$shape centred across", 0.5f, (left + right) / 2f, 0.02f)
            assertEquals("$shape centred down", 0.5f, (top + bottom) / 2f, 0.02f)
        }
    }

    @Test fun outlines_areClosedLoopsInsideTheIcon_atAnySize() {
        for (size in listOf(48, 147, 300)) {
            for (shape in drawn) {
                val segments = IconShapes.outline(shape, size)
                assertTrue("$shape at $size", segments.isNotEmpty())
                segments.forEach { segment ->
                    assertEquals(8, segment.size)
                    segment.forEach { v -> assertTrue("$shape at $size: $v", v >= -0.5f && v <= size + 0.5f) }
                }
                // Each segment starts where the one before ended, and the last ends where the first began.
                (segments + segments.first()).zipWithNext { a, b ->
                    assertTrue("$shape is continuous", abs(a[6] - b[0]) < 0.01f && abs(a[7] - b[1]) < 0.01f)
                }
            }
        }
    }

    @Test fun shapes_areDistinct() {
        val outlines = drawn.map { shape -> IconShapes.outline(shape, 100).map { it.toList() } }
        assertEquals(outlines.size, outlines.toSet().size)
    }
}
