package io.github.ninock.pocketlauncher.core.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** The generated themed icon's maths (spec §5.6, "All apps"): the glyph mask, its fallback duotone, and its place. */
class ThemedGlyphTest {
    private val size = 64

    private fun artwork(paint: (x: Int, y: Int) -> Int) = IntArray(size * size) { paint(it % size, it / size) }

    private fun ThemedArtwork.glyph(): ThemedArtwork.Glyph {
        assertTrue("a glyph, not $this", this is ThemedArtwork.Glyph)
        return this as ThemedArtwork.Glyph
    }

    private fun ThemedArtwork.Glyph.at(x: Int, y: Int) = alpha[y * width + x]

    private fun ThemedArtwork.Glyph.bounds() = listOf(left, top, right, bottom)

    private fun inDisc(x: Int, y: Int, cx: Float, cy: Float, r: Float) = hypot(x + 0.5f - cx, y + 0.5f - cy) <= r

    private fun inPlus(x: Int, y: Int) = (x in 28 until 36 && y in 14 until 50) || (y in 28 until 36 && x in 14 until 50)

    @Test fun aWhiteLogoOnAColour_isTheLogo() {
        val pixels = artwork { x, y -> if (inPlus(x, y)) WHITE else BLUE }
        val glyph = themedGlyph(pixels, size, size).glyph()
        assertEquals("the plus, and only the plus", listOf(14, 14, 50, 50), glyph.bounds())
        assertEquals("ink on the logo", 255, glyph.at(32, 32))
        assertEquals("ink on the logo", 255, glyph.at(15, 30))
        assertEquals("none on the colour behind it", 0, glyph.at(16, 16))
        assertEquals("none at the edge", 0, glyph.at(0, 0))
    }

    @Test fun aColourLogoOnWhite_isTheLogo() {
        val pixels = artwork { x, y -> if (inDisc(x, y, 32f, 32f, 18f)) BLUE else WHITE }
        val glyph = themedGlyph(pixels, size, size).glyph()
        assertEquals(listOf(14, 14, 50, 50), glyph.bounds())
        assertEquals(255, glyph.at(32, 32))
        assertEquals("the white around it is the background", 0, glyph.at(2, 32))
        assertEquals(0, glyph.at(63, 63))
    }

    @Test fun aLogoLargerThanItsBackground_isStillTheLogo_notItsFrame() {
        // The logo covers most of the layer; the background is what runs along its edge, not the most common colour.
        val pixels = artwork { x, y -> if (x in 6 until 58 && y in 6 until 58) BLUE else WHITE }
        val glyph = themedGlyph(pixels, size, size).glyph()
        assertEquals(listOf(6, 6, 58, 58), glyph.bounds())
        assertEquals(255, glyph.at(32, 32))
        assertEquals(0, glyph.at(2, 2))
    }

    @Test fun aColourAsBrightAsItsBackground_stillStandsOut() {
        // Red and this green have the same luminance; their colours still tell them apart.
        val green = 0xFF004C00.toInt()
        assertTrue(kotlin.math.abs(luma(RED) - luma(green)) < 0.01f)
        val pixels = artwork { x, y -> if (inPlus(x, y)) RED else green }
        val glyph = themedGlyph(pixels, size, size).glyph()
        assertEquals(listOf(14, 14, 50, 50), glyph.bounds())
        assertEquals(255, glyph.at(32, 32))
    }

    @Test fun aShapeOnTransparency_isItsSilhouette_withoutItsShadow() {
        // An L in two colours, on transparency, with a faint shadow beside it: the usual adaptive foreground.
        val shadow = 0x30000000
        val pixels = artwork { x, y ->
            when {
                x in 10 until 20 && y in 10 until 54 -> RED
                x in 10 until 54 && y in 44 until 54 -> GREEN
                x in 20 until 24 && y in 10 until 44 -> shadow
                else -> 0
            }
        }
        val glyph = themedGlyph(pixels, size, size).glyph()
        assertEquals(listOf(10, 10, 54, 54), glyph.bounds())
        assertEquals("both colours are ink", 255, glyph.at(12, 20))
        assertEquals(255, glyph.at(40, 50))
        assertEquals("the shadow isn't", 0, glyph.at(22, 20))
        assertEquals("nor the transparency", 0, glyph.at(40, 20))
    }

    @Test fun aLegacyPlateWithAGlyph_isTheGlyph_notThePlate() {
        // A legacy icon: an orange disc with a white mark, a faint drop shadow below, transparent corners.
        val pixels = artwork { x, y ->
            when {
                x in 26 until 38 && y in 22 until 42 -> WHITE
                inDisc(x, y, 32f, 32f, 28f) -> ORANGE
                inDisc(x, y, 32f, 35f, 29f) -> 0x40000000
                else -> 0
            }
        }
        val glyph = themedGlyph(pixels, size, size).glyph()
        assertEquals("the mark alone", listOf(26, 22, 38, 42), glyph.bounds())
        assertEquals(0, glyph.at(32, 8))
        assertEquals(0, glyph.at(32, 62))
    }

    @Test fun aFlatArtwork_fallsBackToTheDuotone() {
        assertSame(ThemedArtwork.Duotone, themedGlyph(artwork { _, _ -> BLUE }, size, size))
        // Nearly flat: noise a little either side of one colour is still no contrast.
        val noisy = artwork { x, y -> if ((x + y) % 2 == 0) 0xFF1A73E8.toInt() else 0xFF1C75EA.toInt() }
        assertSame(ThemedArtwork.Duotone, themedGlyph(noisy, size, size))
        // A plate with nothing on it, and nothing at all.
        assertSame(ThemedArtwork.Duotone, themedGlyph(artwork { x, y -> if (inDisc(x, y, 32f, 32f, 28f)) ORANGE else 0 }, size, size))
        assertSame(ThemedArtwork.Duotone, themedGlyph(IntArray(size * size), size, size))
    }

    @Test fun aPictureOrAGradient_fallsBackToTheDuotone() {
        val gradient = artwork { x, _ -> grey(x * 255 / (size - 1)) }
        assertSame(ThemedArtwork.Duotone, themedGlyph(gradient, size, size))
        // A few stray specks on a flat colour aren't a glyph either.
        val specks = artwork { x, y -> if (x == 5 && y == 9 || x == 50 && y == 40) WHITE else BLUE }
        assertSame(ThemedArtwork.Duotone, themedGlyph(specks, size, size))
    }

    @Test fun theDuotone_mapsTheRangeBetweenPlateAndInk_withTheCommonToneOnThePlate() {
        // Mostly dark, with a light mark: the dark goes to the plate, the light to the ink.
        val pixels = artwork { x, y -> if (inPlus(x, y)) grey(230) else grey(20) }
        val out = duotone(pixels, PLATE, INK)
        assertEquals(PLATE, out[0])
        assertEquals(INK, out[32 * size + 32])
        // Mostly light, with a dark mark: the same, the other way round.
        val inverse = duotone(artwork { x, y -> if (inPlus(x, y)) grey(20) else grey(230) }, PLATE, INK)
        assertEquals(PLATE, inverse[0])
        assertEquals(INK, inverse[32 * size + 32])
        // A tone between them lands between them.
        val mid = duotone(artwork { x, _ -> if (x < 40) grey(20) else if (x < 60) grey(125) else grey(230) }, PLATE, INK)[50]
        assertTrue(mid != PLATE && mid != INK)
    }

    @Test fun theDuotone_keepsAlpha_andNeverLeavesAnEmptyPlate() {
        // Flat: no range to stretch, so the artwork is drawn in the ink.
        val flat = duotone(artwork { x, y -> if (inDisc(x, y, 32f, 32f, 20f)) BLUE else 0 }, PLATE, INK)
        assertEquals(INK, flat[32 * size + 32])
        assertEquals("transparency stays", 0, flat[0])
        val halfSeen = duotone(intArrayOf(0x80FFFFFF.toInt(), 0xFF000000.toInt()), PLATE, INK)
        assertEquals(0x80, halfSeen[0] ushr 24)
    }

    @Test fun aGlyph_isTintedInTheInk_andPlacedInTheSafeZone() {
        val glyph = themedGlyph(artwork { x, y -> if (inPlus(x, y)) WHITE else BLUE }, size, size).glyph()
        val tinted = glyph.tinted(INK)
        assertEquals(INK, tinted[32 * size + 32])
        assertEquals(INK and 0xFFFFFF, tinted[0])
        assertEquals(0x80, ThemedArtwork.Glyph(intArrayOf(255), 1, 1, 0, 0, 1, 1).tinted(0x80123456.toInt())[0] ushr 24)
        // Its longer side spans two thirds of the icon, centred, like a real monochrome layer's artwork.
        val icon = 168
        val place = legacyContentRect(glyph.left, glyph.top, glyph.right, glyph.bottom, icon, GLYPH_FRACTION)!!
        assertEquals(112f, place[2] - place[0], 0.01f)
        assertEquals(28f, place[0], 0.01f)
        assertEquals(28f, place[1], 0.01f)
    }

    private fun grey(level: Int) = (0xFF shl 24) or (level shl 16) or (level shl 8) or level

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLUE = 0xFF1A73E8.toInt()
        const val RED = 0xFFFF0000.toInt()
        const val GREEN = 0xFF34A853.toInt()
        const val ORANGE = 0xFFF57C00.toInt()
        const val PLATE = 0xFFE0E0FF.toInt()
        const val INK = 0xFF000C8F.toInt()
    }
}
