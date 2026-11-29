package io.github.ninock.pocketlauncher.core.home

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

    @Test fun standingBack_fitsBetweenTheTargetsAndTheBottom_centred_withTheSidesShowingHome() {
        // A 400 × 800 screen; room from 100 (below the Remove and Uninstall pills) to 760.
        val back = folderStandBack(width = 400f, height = 800f, top = 100f, bottom = 760f, margin = 16f)
        assertEquals(660f / 800f, back.scale, 1e-4f)
        val scaledTop = 400f - 400f * back.scale + back.offsetY
        val scaledBottom = 400f + 400f * back.scale + back.offsetY
        assertEquals("its top just below the pills", 100f, scaledTop, 0.5f)
        assertEquals("its bottom at the room's", 760f, scaledBottom, 0.5f)
        assertTrue("home shows at the sides", 400f * (1f - back.scale) / 2f >= 16f)
    }

    @Test fun standingBack_keepsTheSideMargins_onAWideScreen_andNeverShrinksTooFar() {
        // Plenty of height: the side margins decide.
        val wide = folderStandBack(width = 400f, height = 500f, top = 10f, bottom = 495f, margin = 40f)
        assertEquals(320f / 400f, wide.scale, 1e-4f)
        // Almost no room: it stops at the least scale.
        assertEquals(MIN_STAND_BACK, folderStandBack(400f, 800f, top = 300f, bottom = 400f, margin = 16f).scale, 1e-6f)
        // Nothing measured yet: it doesn't move.
        assertEquals(StandBack.NONE, folderStandBack(0f, 0f, 0f, 0f, 16f))
    }
}
