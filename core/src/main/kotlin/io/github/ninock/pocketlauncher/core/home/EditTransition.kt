package io.github.ninock.pocketlauncher.core.home

import io.github.ninock.pocketlauncher.core.drag.PageScale

/*
 * Edit mode's transition, all of it read from one progress value: 0 = home, 1 = edit mode, a little past 1 while the
 * entering spring bounces. Leaving runs the same values backwards. Spatial things (the pages' size, the bar's rise,
 * the lift) follow the raw value, bounce included; fades and the dimming follow [editFade].
 */

/** How dark the wallpaper gets at full edit mode: slightly. */
const val EDIT_DIM = 0.2f

/** How much later in the progress each edit-bar button starts than the one before; see [staggered]. */
const val EDIT_BAR_STAGGER = 0.25f

/** A point on the pages, as fractions of their size: 0 is the left (top) edge, 1 the right (bottom). */
data class PagePoint(val x: Float, val y: Float)

/** [progress] as a fade or a dimming: from 0 to 1, never past either end. */
fun editFade(progress: Float): Float = progress.coerceIn(0f, 1f)

/**
 * Where the pages scale about, for [scale] (from `pageScale`) at edit progress [edit] and drag progress [drag].
 *
 * Edit mode grows out of the long press that started it ([pressed]; null when there was none): at first the origin is
 * the pressed point, so what lies under the finger stays put while the rest gathers round it, and it slides to
 * [scale]'s own origin (the middle of the width, its pivot of the height) as [edit] reaches 1. So edit mode always
 * settles in the same place, and leaving it runs the same path back. A drag, in edit mode or not, uses [scale]'s own
 * origin, so its clearance under the drop targets is kept.
 */
fun pageOrigin(scale: PageScale, edit: Float, drag: Float, pressed: PagePoint?): PagePoint {
    val settled = PagePoint(0.5f, scale.pivotY)
    if (pressed == null) return settled
    val weight = (1f - edit.coerceIn(0f, 1f)) * (1f - drag.coerceIn(0f, 1f))
    return PagePoint(
        settled.x + (pressed.x.coerceIn(0f, 1f) - settled.x) * weight,
        settled.y + (pressed.y.coerceIn(0f, 1f) - settled.y) * weight,
    )
}

/**
 * How far up the pages move, [height] px tall and drawn at [scale] about [origin], so that what is lifted [lift] px
 * under them (the page indicator and the dock, over an edit bar taller than the search pill's slot) never reaches
 * their bottom edge. Zero while their own shrink leaves room enough, as it does on most phones.
 */
fun pagesRaise(scale: Float, origin: PagePoint, height: Float, lift: Float): Float {
    val bottomShift = (1f - scale) * (1f - origin.y.coerceIn(0f, 1f)) * height
    return (lift - bottomShift).coerceAtLeast(0f)
}

/**
 * The progress of the edit bar's button [index] (0 for the first): each starts [stagger] of the progress after the one
 * before, and all arrive together. On the entering spring that is about 30 to 50 ms apart; leaving, they go in
 * reverse order, the last first. 0 before its turn, past 1 with the spring's bounce.
 */
fun staggered(progress: Float, index: Int, stagger: Float = EDIT_BAR_STAGGER): Float {
    val start = (index * stagger).coerceIn(0f, MAX_STAGGER_START)
    return ((progress - start) / (1f - start)).coerceAtLeast(0f)
}

/** The latest any button may start, so even a long bar's last button still has room to rise. */
private const val MAX_STAGGER_START = 0.75f
