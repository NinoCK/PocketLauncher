package io.github.ninock.pocketlauncher.home

import android.os.Build
import android.util.Log
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import java.util.function.Consumer

/** How heavily the wallpaper is blurred under the full-screen folder and the app drawer (the window's blur behind). */
val WallpaperBlurRadius = 48.dp

/**
 * The home window's blur of what is behind it, the wallpaper (Android 12+, `FLAG_BLUR_BEHIND`), for what is shown over
 * the wallpaper alone: the full-screen folder (decisions K2 to K5) and the app drawer's Blur background (L17). The
 * system draws it under the window and fades it in and out itself; it is switched as that opens and as it starts to
 * close (each a window update), never per frame. One want at a time: the caller says whether any of them wants it.
 *
 * [available] follows the system's cross-window blur (off in battery saver, on some devices always), which the
 * activity watches between [attach] and [detach], and reads again whenever home comes back ([refresh]): the system's
 * word on it can come seconds late after the screen comes on (HyperOS), so it only picks the dim, never whether the
 * blur is asked for. The blur is asked for whenever it is wanted; where the system can't blur, it draws nothing for it.
 *
 * The system also ignores the first ask after the screen comes on (HyperOS: no blur is drawn for it), while it draws a
 * second ask at once, and on later opens the first, within a couple of frames. So the blur is asked again on the next
 * frame and twice more soon after ([REASK_AFTER_MS]), and as home regains focus or the system's blur comes back while
 * it is wanted: each time with the radius a pixel off the last, so the system really applies it again.
 * Below Android 12 it is never available and does nothing.
 */
class WallpaperBlur(private val window: Window, private val radiusPx: Int) {
    private val listener = Consumer<Boolean> { enabled ->
        Log.d(TAG, "cross-window blur enabled=$enabled")
        val cameBack = enabled && !available
        available = enabled
        if (cameBack) reask()
    }
    private val reaskers = REASK_AFTER_MS.map { delay -> delay to Runnable { reask() } }

    /** Whether the blur is wanted now. */
    private var wanted = false

    /** The radius last set on the window: [radiusPx] or a pixel less (a re-ask), or 0 (off). */
    private var applied = 0

    /** Whether the system blurs across windows now. Snapshot state. */
    var available: Boolean by mutableStateOf(false)
        private set

    /** Starts following the system's cross-window blur, from its state now. */
    fun attach() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val windows = windows()
        available = windows.isCrossWindowBlurEnabled
        windows.addCrossWindowBlurEnabledListener(window.context.mainExecutor, listener)
    }

    /** Stops following it, and takes the blur off. */
    fun detach() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        windows().removeCrossWindowBlurEnabledListener(listener)
        blurBehind(false)
    }

    /**
     * Home is back in front (resumed, or focused again): reads the system's blur afresh, and asks for the blur again
     * if it is wanted.
     */
    fun refresh() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        available = windows().isCrossWindowBlurEnabled
        reask()
    }

    /** Blurs the wallpaper behind the window, or stops; nothing happens when it is already so. */
    fun blurBehind(blur: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || blur == wanted) return
        Log.d(TAG, "blur behind=$blur available=$available")
        wanted = blur
        val decor = window.decorView
        reaskers.forEach { (_, reasker) -> decor.removeCallbacks(reasker) }
        apply(if (blur) radiusPx else 0)
        if (blur) reaskers.forEach { (delay, reasker) -> decor.postDelayed(reasker, delay) }
    }

    /** Sets the blur on the window again while it is wanted, a pixel off the last radius. */
    private fun reask() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !wanted) return
        apply(if (applied == radiusPx) radiusPx - 1 else radiusPx)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun apply(radius: Int) {
        applied = radius
        setBlurBehind(window, radius)
    }

    private fun windows(): WindowManager = window.context.getSystemService(WindowManager::class.java)

    private companion object {
        const val TAG = "WallpaperBlur"

        /**
         * When the blur is asked again after it is first wanted, in ms: the next frame (each ask is its own
         * window update, so a frame apart), then in case the window is still settling.
         */
        val REASK_AFTER_MS = listOf(16L, 120L, 600L)
    }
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
