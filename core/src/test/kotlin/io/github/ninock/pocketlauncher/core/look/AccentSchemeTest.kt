package io.github.ninock.pocketlauncher.core.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class AccentSchemeTest {
    /** WCAG contrast ratio of two opaque ARGB colours. */
    private fun contrast(a: Int, b: Int): Double {
        fun luminance(argb: Int): Double {
            fun channel(shift: Int): Double {
                val v = ((argb shr shift) and 0xFF) / 255.0
                return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
        }
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private val seeds = AccentColor.entries.mapNotNull { it.seed }

    @Test fun everyColourIsOpaque_andTheSchemeIsDeterministic() {
        seeds.forEach { seed ->
            listOf(false, true).forEach { dark ->
                val scheme = accentScheme(seed, dark)
                assertEquals(scheme, accentScheme(seed, dark))
                assertEquals(0xFF, scheme.primary ushr 24)
                assertEquals(0xFF, scheme.surfaceContainer ushr 24)
            }
        }
    }

    @Test fun primaryKeepsTheSeedsHue_andThemesDifferBySeed() {
        val distinct = seeds.map { accentScheme(it, false).primary }.toSet()
        assertEquals(seeds.size, distinct.size)
        assertNotEquals(accentScheme(AccentColor.BLUE.seed!!, false).primary, accentScheme(AccentColor.BLUE.seed!!, true).primary)
    }

    @Test fun everyRoleReadsAgainstItsOnColour_withAtLeastTheContrastMaterialPromises() {
        seeds.forEach { seed ->
            listOf(false, true).forEach { dark ->
                val s = accentScheme(seed, dark)
                val pairs = listOf(
                    "primary" to (s.primary to s.onPrimary),
                    "primaryContainer" to (s.primaryContainer to s.onPrimaryContainer),
                    "secondary" to (s.secondary to s.onSecondary),
                    "secondaryContainer" to (s.secondaryContainer to s.onSecondaryContainer),
                    "tertiary" to (s.tertiary to s.onTertiary),
                    "tertiaryContainer" to (s.tertiaryContainer to s.onTertiaryContainer),
                    "error" to (s.error to s.onError),
                    "surface" to (s.surface to s.onSurface),
                    "surfaceContainerHighest" to (s.surfaceContainerHighest to s.onSurface),
                    "surfaceVariant" to (s.surfaceVariant to s.onSurfaceVariant),
                    "inverseSurface" to (s.inverseSurface to s.inverseOnSurface),
                )
                pairs.forEach { (name, colours) ->
                    val ratio = contrast(colours.first, colours.second)
                    assertTrue("$name of ${Integer.toHexString(seed)} dark=$dark is $ratio:1", ratio >= 4.5)
                }
            }
        }
    }

    @Test fun lightSchemesAreLight_andDarkOnesDark() {
        seeds.forEach { seed ->
            assertTrue(contrast(accentScheme(seed, false).surface, 0xFFFFFFFF.toInt()) < 1.2)
            assertTrue(contrast(accentScheme(seed, true).surface, 0xFF000000.toInt()) < 1.4)
        }
    }

    @Test fun surfaceContainersStepFromLowestToHighest() {
        seeds.forEach { seed ->
            val light = accentScheme(seed, false)
            val dark = accentScheme(seed, true)
            fun l(argb: Int) = contrast(argb, 0xFF000000.toInt())
            val lightSteps = listOf(light.surfaceContainerLowest, light.surfaceContainerLow, light.surfaceContainer, light.surfaceContainerHigh, light.surfaceContainerHighest).map(::l)
            assertEquals(lightSteps.sortedDescending(), lightSteps)
            val darkSteps = listOf(dark.surfaceContainerLowest, dark.surfaceContainerLow, dark.surfaceContainer, dark.surfaceContainerHigh, dark.surfaceContainerHighest).map(::l)
            assertEquals(darkSteps.sorted(), darkSteps)
        }
    }

    @Test fun wallpaperHasNoSeed_andFallsBackToTheBrandColour() {
        assertEquals(null, AccentColor.WALLPAPER.seed)
        assertEquals(AccentColor.INDIGO, AccentColor.WALLPAPER.withoutWallpaper())
        assertEquals(AccentColor.TEAL, AccentColor.TEAL.withoutWallpaper())
    }
}
