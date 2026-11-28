package io.github.ninock.pocketlauncher.core.home

/**
 * Whether the drawer, [progress] of the way up a window [windowHeight] tall, covers the status bar ([statusBarHeight]
 * tall at the top) enough for the bar's icons to follow the drawer's surface: once its top edge has passed the
 * middle of the bar. Before that the icons still sit on the wallpaper. With no status bar, past halfway.
 */
fun drawerCoversStatusBar(progress: Float, windowHeight: Float, statusBarHeight: Float): Boolean {
    if (windowHeight <= 0f) return false
    if (statusBarHeight <= 0f) return progress > 0.5f
    val topEdge = (1f - progress) * windowHeight
    return topEdge < statusBarHeight / 2f
}
