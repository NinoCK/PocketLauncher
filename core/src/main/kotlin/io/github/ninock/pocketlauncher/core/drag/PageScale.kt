package io.github.ninock.pocketlauncher.core.drag

import kotlin.math.max
import kotlin.math.min

/** Edit mode shrinks the pages to this… */
const val EDIT_PAGE_SCALE = 0.85f

/** …about this point of their height (0 is the top, 1 the bottom). */
const val EDIT_PAGE_PIVOT_Y = 0.3f

/** A drag never shrinks the pages by more than this fraction of their height. */
private const val MAX_DRAG_SHRINK = 0.3f

/** How far past 1 edit mode's progress may carry the pages' shrink, while its spring bounces. */
private const val MAX_EDIT_OVERSHOOT = 1.2f

/** How the pages are drawn: scaled by [scale] about the point [pivotY] of their height (0 top, 1 bottom). */
data class PageScale(val scale: Float, val pivotY: Float) {
    /** How far the pages' top edge moves down, for pages [height] tall. */
    fun topShift(height: Float): Float = (1f - scale) * pivotY * height

    /** How far their bottom edge moves up. */
    fun bottomShift(height: Float): Float = (1f - scale) * (1f - pivotY) * height
}

/**
 * The pages' transform, [height] px tall, for edit mode ([edit] from 0 to 1: [EDIT_PAGE_SCALE] about
 * [EDIT_PAGE_PIVOT_Y]) and a drag in progress ([drag] from 0 to 1). While dragging, the pages' top edge moves down
 * by at least [clearance] px (as far as they must to clear the Remove and Uninstall targets at the top) and, when
 * not also in edit mode, their bottom edge stays put: Launcher3's "spring-loaded" shrink. So the first row never
 * lies under the targets, and drops aimed at it reach the page.
 *
 * Edit mode's spring may carry [edit] a little past 1, and the pages a little past their edit size with it (its
 * bounce); never below 0, so they never grow past full size.
 */
fun pageScale(height: Float, edit: Float, drag: Float, clearance: Float): PageScale {
    val editScale = 1f - (1f - EDIT_PAGE_SCALE) * edit.coerceIn(0f, MAX_EDIT_OVERSHOOT)
    if (height <= 0f) return PageScale(editScale, EDIT_PAGE_PIVOT_Y)
    val shift = (clearance * drag.coerceIn(0f, 1f)).coerceIn(0f, height * MAX_DRAG_SHRINK)
    val scale = min(editScale, 1f - shift / height)
    if (scale >= 1f) return PageScale(1f, EDIT_PAGE_PIVOT_Y)
    // The pivot that moves the top down by exactly the shift (or edit mode's own, if that moves it further).
    val pivot = max(EDIT_PAGE_PIVOT_Y, shift / ((1f - scale) * height)).coerceIn(0f, 1f)
    return PageScale(scale, pivot)
}
