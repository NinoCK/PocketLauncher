package io.github.ninock.pocketlauncher.home.folder

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.home.HomeState
import java.util.function.Consumer

/**
 * What lies under the full-screen folder: the wallpaper alone, heavily blurred and a little dimmed, no surface or card
 * (the owner's reference). Home itself (its pages, dock, bar and widgets) fades out as the folder opens
 * ([homeAlphaUnderFolder]): the owner's call over J1's blurred home, whose per-frame blur of the whole workspace lagged
 * and looked broken. The wallpaper is behind the window, so only the window's blur behind can reach it
 * ([WallpaperBlur]), and only where the system allows cross-window blur; elsewhere it is dimmed more instead.
 */
internal enum class FolderBackdrop(
    /** How dark the dim over it is, fully open (black at this alpha). */
    val dim: Float,
    /** Whether the wallpaper's own text hint holds through it (else the folder's text is light). */
    val followsWallpaper: Boolean,
) {
    /** Android 12+ with cross-window blur: the wallpaper blurred, under a soft dim. */
    BLURRED(0.2f, followsWallpaper = true),

    /** Without it (below Android 12, battery saver, or a device that turns it off): the wallpaper dimmed. */
    DIMMED(0.45f, followsWallpaper = false),
}

/** The backdrop this device gives: [wallpaperBlurs] is [LocalWallpaperBlur]'s. */
internal fun folderBackdrop(wallpaperBlurs: Boolean): FolderBackdrop =
    if (wallpaperBlurs) FolderBackdrop.BLURRED else FolderBackdrop.DIMMED

/**
 * True while the home window can blur the wallpaper behind it ([WallpaperBlur.available]); false below Android 12.
 * Provided by HomeActivity, which owns the window.
 */
val LocalWallpaperBlur = compositionLocalOf { false }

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
