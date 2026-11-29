package io.github.ninock.pocketlauncher.home.folder

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.home.HomeState
import java.util.function.Consumer

/**
 * What lies under the full-screen folder (the owner's reference: the wallpaper heavily blurred and a little dimmed, no
 * surface or card). Home itself (its pages, dock, bar and widgets) is drawn in this window, so it is blurred here, in
 * its own layer ([folderBackdropEffect]); the wallpaper is behind the window, so only the window's blur behind can reach
 * it ([WallpaperBlur]), and only where the system allows cross-window blur.
 */
internal enum class FolderBackdrop(
    /** How dark the dim over it is, fully open (black at this alpha). */
    val dim: Float,
    /** Whether the wallpaper's own text hint holds through it (else the folder's text is light). */
    val followsWallpaper: Boolean,
) {
    /** Android 12+ with cross-window blur: the wallpaper and home blurred, and a soft dim. */
    BLURRED(0.2f, followsWallpaper = true),

    /** Android 12+ without it (battery saver, or a device that turns it off): home blurred, the wallpaper dimmed more. */
    HOME_BLURRED(0.4f, followsWallpaper = false),

    /** Below Android 12, where nothing in a window can be blurred: a translucent scrim. */
    SCRIM(0.6f, followsWallpaper = false),
}

/** The backdrop this device gives: [wallpaperBlurs] is [LocalWallpaperBlur]'s. */
internal fun folderBackdrop(wallpaperBlurs: Boolean): FolderBackdrop = when {
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> FolderBackdrop.SCRIM
    wallpaperBlurs -> FolderBackdrop.BLURRED
    else -> FolderBackdrop.HOME_BLURRED
}

/**
 * True while the home window can blur the wallpaper behind it ([WallpaperBlur.available]); false below Android 12.
 * Provided by HomeActivity, which owns the window.
 */
val LocalWallpaperBlur = compositionLocalOf { false }

/** How heavily home's own content is blurred under the full-screen folder, fully open. */
val FolderHomeBlur = 24.dp

/** How heavily the wallpaper is blurred under it (the window's blur behind). */
val FolderWallpaperBlur = 48.dp

/** Below this many pixels a blur is left off: it would show nothing. */
private const val MIN_BLUR_PX = 0.5f

/**
 * Home's content under the full-screen folder (Android 12+): blurred by up to [maxRadiusPx], as far as the folder is
 * open, so it follows the open, the close and a pull frame by frame; null when no full-screen folder shows. For home's
 * content layer's `graphicsLayer` block: the folder's progress is read there, while drawing, so nothing recomposes.
 */
fun HomeState.folderBackdropEffect(maxRadiusPx: Float): RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    if (folderShown?.fullScreen != true) return null
    val radius = maxRadiusPx * folderProgress.coerceIn(0f, 1f)
    return if (radius < MIN_BLUR_PX) null else BlurEffect(radius, radius, TileMode.Clamp)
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
