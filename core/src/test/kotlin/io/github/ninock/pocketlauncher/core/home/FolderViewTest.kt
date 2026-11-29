package io.github.ninock.pocketlauncher.core.home

import io.github.ninock.pocketlauncher.core.drag.Box
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderViewTest {
    @Test fun largeFoldersOpenFullScreen_smallOnesKeepTheirCard() {
        assertFalse(opensFullScreen(FolderStyle.SMALL))
        assertTrue(opensFullScreen(FolderStyle.LARGE_4))
        assertTrue(opensFullScreen(FolderStyle.LARGE_9))
    }

    @Test fun aPull_closesOncePastItsThreshold_orFlungDown_andAFlingUpKeepsItOpen() {
        // Barely pulled, let go still: it springs back open.
        assertFalse(folderPullCloses(0.95f, 0f))
        // Pulled past the threshold: closes.
        assertTrue(folderPullCloses(1f - FOLDER_PULL_CLOSE - 0.01f, 0f))
        // A quick flick down closes from any distance; a flick back up keeps it, however far it was pulled.
        assertTrue(folderPullCloses(0.98f, -(FOLDER_PULL_FLING + 0.5f)))
        assertFalse(folderPullCloses(0.3f, FOLDER_PULL_FLING + 0.5f))
        // A slow drift is decided by distance alone.
        assertFalse(folderPullCloses(0.9f, -0.5f))
        assertTrue(folderPullCloses(0.6f, 0.5f))
    }

    // The owner's phone in dp: 392 × 873, the name 60 tall and 16 above the grid, rows of 104, columns of 96. The
    // name may go up to 84 (status bar and the drag's pills), the grid down to 801 (navigation bar and a margin).
    private fun layout(rows: Int) = folderScreenLayout(
        width = 392f,
        height = 873f,
        top = 84f,
        bottom = 801f,
        rows = rows,
        columnWidth = 96f,
        rowHeight = 104f,
        titleHeight = 60f,
        titleGap = 16f,
    )

    @Test fun aFewRows_sitLowOnTheScreen_asInTheReference_withTheNameAboveThem_centred() {
        val three = layout(rows = 3)
        assertEquals("the grid starts at 40 % of the height", 873f * FOLDER_GRID_TOP, three.gridTop, 0.01f)
        assertEquals("the name a gap above it", three.gridTop - 16f - 60f, three.titleTop, 0.01f)
        assertTrue("the name at about a third of the height", three.titleTop / 873f in 0.28f..0.34f)
        assertEquals("every row shows", 312f, three.viewportHeight, 0.01f)
        assertFalse(three.scrolls)
        assertEquals("centred", (392f - 3 * 96f) / 2f, three.gridLeft, 0.01f)
        assertTrue("in the lower middle", three.gridBottom / 873f in 0.7f..0.8f)
        // One row starts at the same place: the grid is anchored at its top while it fits.
        assertEquals(three.gridTop, layout(rows = 1).gridTop, 0.01f)
        assertEquals(three.gridTop, layout(rows = 4).gridTop, 0.01f)
    }

    @Test fun moreRows_keepTheirBottomOnTheThumbZone_andGrowUpward() {
        val five = layout(rows = 5)
        assertEquals("its bottom on the lowest line", 801f, five.gridBottom, 0.01f)
        assertEquals(801f - 5 * 104f, five.gridTop, 0.01f)
        assertTrue("it grew upward", five.gridTop < layout(rows = 3).gridTop)
        assertEquals(five.gridTop - 76f, five.titleTop, 0.01f)
        assertFalse(five.scrolls)
        val six = layout(rows = 6)
        assertEquals(801f, six.gridBottom, 0.01f)
        assertTrue(six.gridTop < five.gridTop)
    }

    @Test fun tooManyRows_stopTheNameUnderTheStatusBar_andTheGridScrolls_betweenItAndTheBottom() {
        val many = layout(rows = 12)
        assertEquals("the name stops at the top line", 84f, many.titleTop, 0.01f)
        assertEquals(84f + 76f, many.gridTop, 0.01f)
        assertEquals("the grid reaches the lowest line", 801f, many.gridBottom, 0.01f)
        assertTrue(many.scrolls)
        assertEquals(12 * 104f - (801f - 160f), many.maxScroll, 0.01f)
        // Never fewer than one row's height, even on a window too short for it.
        val tiny = folderScreenLayout(392f, 200f, top = 84f, bottom = 180f, rows = 4, columnWidth = 96f, rowHeight = 104f, titleHeight = 60f, titleGap = 16f)
        assertEquals(104f, tiny.viewportHeight, 0.01f)
        assertEquals(84f, tiny.titleTop, 0.01f)
    }

    private val card = Box(100f, 200f, 300f, 400f)

    @Test fun anAppFliesFromItsSlotInTheCard() {
        // Large · 4, 200 px square: 10 px padding, slots of 90, icons of 72 (or the cap).
        val first = largeFolderIconBox(card, FolderStyle.LARGE_4, count = 4, index = 0, iconCap = 1000f, dp = 2f)
        assertEquals(Box(100f + 10f + 45f - 36f, 200f + 10f + 45f - 36f, 100f + 10f + 45f + 36f, 200f + 10f + 45f + 36f), first)
        val third = largeFolderIconBox(card, FolderStyle.LARGE_4, count = 4, index = 2, iconCap = 1000f, dp = 2f)
        assertEquals(100f + 10f + 45f, third.center.x, 0.01f)
        assertEquals(200f + 10f + 135f, third.center.y, 0.01f)
        // K1: the last slot is always the mini grid, so the fourth of four flies from its first tiny icon.
        val fourth = largeFolderIconBox(card, FolderStyle.LARGE_4, count = 4, index = 3, iconCap = 1000f, dp = 2f)
        assertTrue(fourth.width < 36f)
        assertEquals(100f + 10f + 135f - 36f + 72f * OVERFLOW_PADDING, fourth.left, 0.01f)
        assertEquals(200f + 10f + 135f - 36f + 72f * OVERFLOW_PADDING, fourth.top, 0.01f)
        // Capped at home's icon size, still centred in its slot.
        val capped = largeFolderIconBox(card, FolderStyle.LARGE_4, count = 4, index = 0, iconCap = 50f, dp = 2f)
        assertEquals(50f, capped.width, 0.01f)
        assertEquals(first.center, capped.center)
        // Large · 9: three across, slots of 60, icons of 48.
        val middle = largeFolderIconBox(card, FolderStyle.LARGE_9, count = 9, index = 4, iconCap = 1000f, dp = 2f)
        assertEquals(48f, middle.width, 0.01f)
        assertEquals(card.center, middle.center)
    }

    @Test fun anAppInTheOverflowSlot_fliesFromItsTinyIcon_andOnePastIt_fromTheSlotsMiddle() {
        // Large · 4 of 9: three apps, then the overflow slot (bottom right) holds six, drawn 2×2: four of them.
        val plateCenterX = 100f + 10f + 135f
        val plateCenterY = 200f + 10f + 135f
        val plateLeft = plateCenterX - 36f
        val plateTop = plateCenterY - 36f
        val inset = 72f * OVERFLOW_PADDING
        val gap = OVERFLOW_GAP_DP * 2f
        val tiny = (72f - 2f * inset - gap) / 2f
        val firstTiny = largeFolderIconBox(card, FolderStyle.LARGE_4, count = 9, index = 3, iconCap = 1000f, dp = 2f)
        assertEquals(plateLeft + inset, firstTiny.left, 0.01f)
        assertEquals(plateTop + inset, firstTiny.top, 0.01f)
        assertEquals(tiny, firstTiny.width, 0.01f)
        val fourthTiny = largeFolderIconBox(card, FolderStyle.LARGE_4, count = 9, index = 6, iconCap = 1000f, dp = 2f)
        assertEquals(plateLeft + inset + tiny + gap, fourthTiny.left, 0.01f)
        assertEquals(plateTop + inset + tiny + gap, fourthTiny.top, 0.01f)
        // Not drawn in the card at all: out of the overflow slot's middle, from nothing.
        val hidden = largeFolderIconBox(card, FolderStyle.LARGE_4, count = 9, index = 8, iconCap = 1000f, dp = 2f)
        assertEquals(0f, hidden.width, 0.01f)
        assertEquals(plateCenterX, hidden.center.x, 0.01f)
        assertEquals(plateCenterY, hidden.center.y, 0.01f)
        // The direct slots don't move when the folder overflows.
        assertEquals(
            largeFolderIconBox(card, FolderStyle.LARGE_4, count = 4, index = 2, iconCap = 1000f, dp = 2f),
            largeFolderIconBox(card, FolderStyle.LARGE_4, count = 9, index = 2, iconCap = 1000f, dp = 2f),
        )
    }
}
