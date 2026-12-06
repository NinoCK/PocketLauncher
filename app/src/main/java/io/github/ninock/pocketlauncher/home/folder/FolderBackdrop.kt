package io.github.ninock.pocketlauncher.home.folder

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.core.home.FOLDER_TINT_OPACITY_RANGE
import io.github.ninock.pocketlauncher.core.home.FolderBackground
import io.github.ninock.pocketlauncher.core.home.FolderBackgroundChoice
import io.github.ninock.pocketlauncher.core.home.FolderTint
import io.github.ninock.pocketlauncher.core.home.folderTextDark
import io.github.ninock.pocketlauncher.home.HomeState
import java.util.function.Consumer

/**
 * What lies under the full-screen folder, as Settings › Home › Full-screen folder background chooses
 * ([FolderBackgroundChoice]): the wallpaper alone, blurred and a little dimmed (the default), as it is, or under a
 * colour. Home itself (its pages, dock, bar and widgets) always fades out as the folder opens ([homeAlphaUnderFolder]).
 * The wallpaper is behind the window, so only the window's blur behind can reach it ([WallpaperBlur]), and only where
 * the system allows cross-window blur; elsewhere Blur dims it more instead.
 */
@Immutable
internal data class FolderBackdrop(
    /** Whether the window blurs the wallpaper behind it while the folder is open. */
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
 * ([WallpaperBlur.available]), [wallpaperDarkText] the wallpaper's text hint, [scheme] the theme's colours (for the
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

/** How heavily the wallpaper is blurred under it (the window's blur behind). */
val FolderWallpaperBlur = 48.dp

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

/**
 * The home window's blur of what is behind it, the wallpaper (Android 12+, `FLAG_BLUR_BEHIND`), for the full-screen
 * folder. The system draws it under the window and fades it in and out itself; it is switched once as the folder
 * opens and once as it starts to close (each a window update), never per frame. [available] follows the system's
 * cross-window blur (off in battery saver, on some devices always), which the activity watches between [attach] and
 * [detach]; while it is off the blur isn't asked for and the folder dims the wallpaper more instead. Below Android 12
 * it is never available and does nothing.
 */
class WallpaperBlur(private val window: Window, private val radiusPx: Int) {
    private val listener = Consumer<Boolean> { available = it }
    private var on = false

    /** Whether the system blurs across windows now. Snapshot state. */
    var available: Boolean by mutableStateOf(false)
        private set

    /** Starts following the system's cross-window blur; the system tells the current state at once. */
    fun attach() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) windows().addCrossWindowBlurEnabledListener(window.context.mainExecutor, listener)
    }

    /** Stops following it, and takes the blur off. */
    fun detach() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        windows().removeCrossWindowBlurEnabledListener(listener)
        blurBehind(false)
    }

    /** Blurs the wallpaper behind the window, or stops; nothing happens when it is already so. */
    fun blurBehind(blur: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || blur == on) return
        on = blur
        setBlurBehind(window, if (blur) radiusPx else 0)
    }

    private fun windows(): WindowManager = window.context.getSystemService(WindowManager::class.java)
}

@RequiresApi(Build.VERSION_CODES.S)
private fun setBlurBehind(window: Window, radiusPx: Int) {
    val attributes = window.attributes
    attributes.flags = if (radiusPx > 0) {
        attributes.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
    } else {
        attributes.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
    }
    attributes.blurBehindRadius = radiusPx
    window.attributes = attributes
}
