package io.github.ninock.pocketlauncher.core.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentColorTest {
    private val swatches = AccentColor.entries.filter { it != AccentColor.WALLPAPER }

    @Test fun everySwatch_hasAnOpaqueSeed_andNoTwoShareOne() {
        swatches.forEach {
            assertNotNull("$it", it.seed)
            assertEquals("$it", 0xFF, (it.seed!! ushr 24) and 0xFF)
        }
        assertEquals(swatches.size, swatches.map { it.seed }.toSet().size)
    }

    @Test fun onlyTheWallpaper_hasNoSeed() {
        assertNull(AccentColor.WALLPAPER.seed)
        assertEquals(listOf(AccentColor.WALLPAPER), AccentColor.entries.filter { it.seed == null })
    }

    @Test fun withoutTheWallpaper_everyChoiceIsASwatch_andASwatchKeepsItself() {
        AccentColor.entries.forEach { assertTrue("$it", it.withoutWallpaper() != AccentColor.WALLPAPER) }
        swatches.forEach { assertEquals(it, it.withoutWallpaper()) }
        assertEquals(AccentColor.INDIGO, AccentColor.FALLBACK)
        assertEquals(AccentColor.FALLBACK, AccentColor.WALLPAPER.withoutWallpaper())
    }
}
