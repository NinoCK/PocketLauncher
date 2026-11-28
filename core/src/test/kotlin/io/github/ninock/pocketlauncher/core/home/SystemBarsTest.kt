package io.github.ninock.pocketlauncher.core.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemBarsTest {
    private val height = 2400f
    private val bar = 100f

    @Test fun theIconsSwitch_onceTheDrawersTopEdgePassesTheBarsMiddle() {
        // Half open: the top edge is far below the bar, the icons are still on the wallpaper.
        assertFalse(drawerCoversStatusBar(0.5f, height, bar))
        // Top edge at 60 px: still below the bar's middle (50 px).
        assertFalse(drawerCoversStatusBar(1f - 60f / height, height, bar))
        // Top edge at 40 px: over the middle.
        assertTrue(drawerCoversStatusBar(1f - 40f / height, height, bar))
        assertTrue(drawerCoversStatusBar(1f, height, bar))
        assertFalse(drawerCoversStatusBar(0f, height, bar))
    }

    @Test fun withoutAStatusBar_halfwayDecides() {
        assertFalse(drawerCoversStatusBar(0.4f, height, 0f))
        assertTrue(drawerCoversStatusBar(0.6f, height, 0f))
        assertFalse("not measured yet", drawerCoversStatusBar(1f, 0f, bar))
    }
}
