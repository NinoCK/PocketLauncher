package io.github.ninock.pocketlauncher.core.home

import io.github.ninock.pocketlauncher.core.layout.FolderStyle

/**
 * Whether a folder of [style] opens full screen: a large folder (Large · 4 or Large · 9) opens over the whole screen,
 * growing out of its card; a small one keeps its pop-up card, growing out of its icon.
 */
fun opensFullScreen(style: FolderStyle): Boolean = style.isLarge

/**
 * How much of the screen's height a pull down from the top of the full-screen folder's grid takes to bring the folder
 * all the way back into its card: the folder follows the finger, a pull of this fraction of the height at full speed.
 */
const val FOLDER_PULL_RANGE = 0.6f

/** How far a pull must take the folder back (its progress below 1 minus this) for letting go to close it. */
const val FOLDER_PULL_CLOSE = 0.25f

/** How fast a fling (progress per second) decides on its own, whatever the distance. */
const val FOLDER_PULL_FLING = 1f

/**
 * After a pull on the full-screen folder lets go at [progress] (1 = open) with [velocity] (progress per second, opening
 * positive): true when the folder closes. A fling down closes it and a fling up keeps it; otherwise it closes once
 * pulled past [FOLDER_PULL_CLOSE].
 */
fun folderPullCloses(progress: Float, velocity: Float): Boolean = when {
    velocity < -FOLDER_PULL_FLING -> true
    velocity > FOLDER_PULL_FLING -> false
    else -> progress < 1f - FOLDER_PULL_CLOSE
}

/** The full-screen folder standing back: [scale] about its centre, then moved down by [offsetY] pixels. */
data class StandBack(val scale: Float, val offsetY: Float) {
    companion object {
        val NONE = StandBack(1f, 0f)
    }
}

/** The least the full-screen folder shrinks to while it stands back. */
const val MIN_STAND_BACK = 0.6f

/**
 * How the full-screen folder ([width] × [height] pixels, the whole screen) stands back while one of its apps is
 * dragged: it shrinks about its centre to fit between [top] (below the drag's Remove and Uninstall targets) and
 * [bottom], at least [margin] in from each side, so home shows around it and a drag can leave it there, as it leaves
 * the small folder's card. Never below [MIN_STAND_BACK].
 */
fun folderStandBack(width: Float, height: Float, top: Float, bottom: Float, margin: Float): StandBack {
    if (width <= 0f || height <= 0f) return StandBack.NONE
    val room = (bottom - top).coerceAtLeast(0f)
    val scale = minOf((width - 2f * margin) / width, room / height).coerceIn(MIN_STAND_BACK, 1f)
    return StandBack(scale, (top + bottom) / 2f - height / 2f)
}
