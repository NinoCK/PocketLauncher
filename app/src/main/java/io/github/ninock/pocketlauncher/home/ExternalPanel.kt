package io.github.ninock.pocketlauncher.home

/**
 * A left panel another app draws over home (L19: Google's Discover overlay). While [HomeState.externalPanel] is set,
 * the panel's swipe, *Open panel* and HOME go to it instead of our own panel.
 */
interface ExternalPanel {
    /** How far it is open: 0 closed, 1 open. Snapshot state, read while drawing. */
    val progress: Float

    /** A swipe that opens it began. */
    fun startScroll()

    /** The swipe is at [progress] (0–1) of the way open. */
    fun scroll(progress: Float)

    /** The swipe ended; the panel settles open or closed by itself. */
    fun endScroll()

    /** Opens it, animated. */
    fun open()

    /** Closes it, animated. */
    fun close()
}
