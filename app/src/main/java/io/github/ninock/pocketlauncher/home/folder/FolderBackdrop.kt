package io.github.ninock.pocketlauncher.home.folder

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.ninock.pocketlauncher.core.home.FOLDER_TINT_OPACITY_RANGE
import io.github.ninock.pocketlauncher.core.home.FolderBackground
import io.github.ninock.pocketlauncher.core.home.FolderBackgroundChoice
import io.github.ninock.pocketlauncher.core.home.FolderTint
import io.github.ninock.pocketlauncher.core.home.folderTextDark
import io.github.ninock.pocketlauncher.home.HomeState

/**
 * What lies under the full-screen folder, as Settings › Home › Full-screen folder background chooses
 * ([FolderBackgroundChoice]): the wallpaper alone, blurred and a little dimmed (the default), as it is, or under a
 * colour. Home itself (its pages, dock, bar and widgets) always fades out as the folder opens ([homeAlphaUnderFolder]).
 * The wallpaper is behind the window, so only the window's blur behind can reach it ([io.github.ninock.pocketlauncher.home.WallpaperBlur]), and only where
 * the system allows cross-window blur; elsewhere Blur dims it more instead.
 */
@Immutable
internal data class FolderBackdrop(
    /** Whether the wallpaper shows blurred under it (Blur, where the system blurs across windows now): picks the dim. */
    val blursWallpaper: Boolean,
    /** Drawn over the wallpaper, fully open (its alpha included): a dim, a colour, or nothing. */
    val scrim: Color,
    /** Whether the folder's name and labels (and the status bar's icons) are dark. */
    val darkText: Boolean,
    /** Whether that is the wallpaper's own hint, so the status bar's icons follow the wallpaper as on home. */
    val followsWallpaper: Boolean,
)

/** Blur's dim over the blurred wallpaper, and over the wallpaper left sharp where it can't be blurred. */
private const val BLURRED_DIM = 0.2f
private const val UNBLURRED_DIM = 0.45f

/**
 * The backdrop [choice] gives on this device: [wallpaperBlurs] is whether the window can blur the wallpaper now
 * ([io.github.ninock.pocketlauncher.home.WallpaperBlur.available]), [wallpaperDarkText] the wallpaper's text hint, [scheme] the theme's colours (for the
 * Theme and Accent colours).
 */
internal fun folderBackdrop(
    choice: FolderBackgroundChoice,
    wallpaperBlurs: Boolean,
    wallpaperDarkText: Boolean,
    scheme: ColorScheme,
): FolderBackdrop = when (choice.background) {
    FolderBackground.BLUR -> if (wallpaperBlurs) {
        FolderBackdrop(true, Color.Black.copy(alpha = BLURRED_DIM), wallpaperDarkText, followsWallpaper = true)
    } else {
        FolderBackdrop(false, Color.Black.copy(alpha = UNBLURRED_DIM), darkText = false, followsWallpaper = false)
    }
    FolderBackground.NONE -> FolderBackdrop(false, Color.Transparent, wallpaperDarkText, followsWallpaper = true)
    FolderBackground.COLOR -> {
        val color = folderTintColor(choice.tint, scheme)
        val opacity = choice.opacityPercent.coerceIn(FOLDER_TINT_OPACITY_RANGE) / 100f
        FolderBackdrop(
            blursWallpaper = false,
            scrim = color.copy(alpha = opacity),
            darkText = folderTextDark(wallpaperDarkText, color.luminance(), opacity),
            followsWallpaper = false,
        )
    }
}

/** The colour [tint] stands for in [scheme]. */
internal fun folderTintColor(tint: FolderTint, scheme: ColorScheme): Color = when (tint) {
    FolderTint.BLACK -> Color.Black
    FolderTint.WHITE -> Color.White
    FolderTint.THEME -> scheme.surface
    FolderTint.ACCENT -> scheme.primaryContainer
}

/**
 * The full-screen folder's backdrop, worked out by HomeActivity (which owns the window and its blur) from the setting,
 * the system's cross-window blur and the wallpaper. Outside it (a test), the wallpaper dimmed, with light text.
 */
internal val LocalFolderBackdrop = compositionLocalOf {
    FolderBackdrop(false, Color.Black.copy(alpha = UNBLURRED_DIM), darkText = false, followsWallpaper = false)
}

/** How far open the full-screen folder is when home has faded out under it altogether. */
private const val HOME_GONE_AT = 0.6f

/**
 * How much of home's own content shows under the full-screen folder: all of it while none is shown, none once the
 * folder is [HOME_GONE_AT] open, so only the wallpaper is left under it; it follows the open, the close and a pull frame
 * by frame. For home's content layer's `graphicsLayer` block: the folder's progress is read there, while drawing, so
 * nothing recomposes, and a layer at alpha 0 isn't drawn at all.
 */
fun HomeState.homeAlphaUnderFolder(): Float {
    if (folderShown?.fullScreen != true) return 1f
    return 1f - (folderProgress / HOME_GONE_AT).coerceIn(0f, 1f)
}
