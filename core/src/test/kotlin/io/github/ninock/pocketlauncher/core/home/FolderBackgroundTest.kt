package io.github.ninock.pocketlauncher.core.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderBackgroundTest {
    @Test fun aFaintColour_leavesTheWallpapersHintInCharge() {
        assertTrue(folderTextDark(wallpaperDarkText = true, tintLuminance = 0f, opacity = 0.1f))
        assertFalse(folderTextDark(wallpaperDarkText = false, tintLuminance = 1f, opacity = 0.1f))
    }

    @Test fun aStrongColour_decidesByItself() {
        assertFalse("black over a light wallpaper", folderTextDark(wallpaperDarkText = true, tintLuminance = 0f, opacity = 0.7f))
        assertTrue("white over a dark wallpaper", folderTextDark(wallpaperDarkText = false, tintLuminance = 1f, opacity = 0.7f))
    }

    @Test fun noColour_isTheWallpapersHint() {
        assertTrue(folderTextDark(wallpaperDarkText = true, tintLuminance = 0f, opacity = 0f))
        assertFalse(folderTextDark(wallpaperDarkText = false, tintLuminance = 1f, opacity = 0f))
    }

    @Test fun theDefaultOpacity_isOneOfTheSteps() {
        assertTrue(FOLDER_TINT_OPACITY_DEFAULT in FOLDER_TINT_OPACITY_RANGE)
        assertTrue((FOLDER_TINT_OPACITY_DEFAULT - FOLDER_TINT_OPACITY_RANGE.first) % FOLDER_TINT_OPACITY_STEP == 0)
        assertTrue((FOLDER_TINT_OPACITY_RANGE.last - FOLDER_TINT_OPACITY_RANGE.first) % FOLDER_TINT_OPACITY_STEP == 0)
    }
}
