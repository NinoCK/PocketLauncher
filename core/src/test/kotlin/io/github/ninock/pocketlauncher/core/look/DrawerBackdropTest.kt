package io.github.ninock.pocketlauncher.core.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerBackdropTest {
    private fun DrawerBackdropSpec.alpha() = washArgb ushr 24

    @Test fun theme_isTheDrawerAsItWas() {
        listOf(false, true).forEach { blurs ->
            listOf(false, true).forEach { hint ->
                val spec = drawerBackdropSpec(DrawerBackground.THEME, blurs, hint)
                assertTrue(spec.themed)
                assertFalse(spec.blurs)
            }
        }
    }

    @Test fun blur_blursWhereTheSystemCan_andFollowsTheWallpapersTextHint() {
        val onLight = drawerBackdropSpec(DrawerBackground.BLUR, wallpaperBlurs = true, wallpaperDarkText = true)
        assertTrue(onLight.blurs && onLight.darkText && !onLight.themed)
        // A white wash under dark text.
        assertEquals(0xFFFFFF, onLight.washArgb and 0xFFFFFF)
        val onDark = drawerBackdropSpec(DrawerBackground.BLUR, wallpaperBlurs = true, wallpaperDarkText = false)
        assertTrue(onDark.blurs && !onDark.darkText)
        assertEquals(0, onDark.washArgb and 0xFFFFFF)
    }

    @Test fun blurWithoutTheSystemsBlur_isAHeavierDarkDim() {
        val blurred = drawerBackdropSpec(DrawerBackground.BLUR, true, wallpaperDarkText = true)
        // The wallpaper's hint is no use under a sharp, darkened wallpaper: light text, whatever the hint.
        val fallback = drawerBackdropSpec(DrawerBackground.BLUR, false, wallpaperDarkText = true)
        assertFalse(fallback.blurs)
        assertFalse(fallback.darkText)
        assertEquals(0, fallback.washArgb and 0xFFFFFF)
        assertTrue(fallback.alpha() > blurred.alpha())
    }

    @Test fun dim_isAlwaysDark_withLightText() {
        listOf(false, true).forEach { hint ->
            val spec = drawerBackdropSpec(DrawerBackground.DIM, wallpaperBlurs = true, wallpaperDarkText = hint)
            assertFalse(spec.blurs)
            assertFalse(spec.darkText)
            assertEquals(0, spec.washArgb and 0xFFFFFF)
            assertTrue(spec.alpha() >= 0x80)
        }
    }

    @Test fun transparent_isAFaintWashInTheOppositeColourOfItsText() {
        val light = drawerBackdropSpec(DrawerBackground.TRANSPARENT, true, wallpaperDarkText = false)
        assertFalse(light.blurs)
        assertFalse(light.darkText)
        assertEquals(0, light.washArgb and 0xFFFFFF)
        val dark = drawerBackdropSpec(DrawerBackground.TRANSPARENT, true, wallpaperDarkText = true)
        assertTrue(dark.darkText)
        assertEquals(0xFFFFFF, dark.washArgb and 0xFFFFFF)
        assertTrue(dark.alpha() in 1..0x40)
    }
}
