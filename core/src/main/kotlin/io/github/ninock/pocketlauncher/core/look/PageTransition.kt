package io.github.ninock.pocketlauncher.core.look

import kotlin.math.abs
import kotlin.math.min

/** How home's pages move as the pager is dragged or settles (Settings › Home › Page transition). */
enum class PageTransition {
    /** Pages slide with the finger, as the pager does by itself. */
    SLIDE,

    /** Pages stay where they are and fade into one another. */
    FADE,

    /** The page coming in grows out from behind the one sliding away, fading in. */
    DEPTH,

    /** Pages turn on their shared edge, like the faces of a cube. */
    CUBE,

    /** The page sliding in covers the one before it, which shrinks and fades beneath. */
    STACK,
}

/**
 * What to do to one page's layer: all of it is the identity ([IDENTITY]) when the page sits at rest, so a page that
 * isn't moving is never touched. [translationFraction] is a share of the page's width, to the right on screen; the
 * pivot is a share of the width, from the left edge.
 */
data class PageTransform(
    val alpha: Float = 1f,
    val scale: Float = 1f,
    val rotationYDegrees: Float = 0f,
    val translationFraction: Float = 0f,
    val pivotX: Float = 0.5f,
    /** Higher draws above lower: the page that slides over another is above it. */
    val layer: Int = 0,
) {
    companion object {
        val IDENTITY = PageTransform()
    }
}

/**
 * The transform of the page [offset] pages away from the centre of the pager (0 centred, +1 one page further on, −1
 * one page back, in reading order; a fraction while pages are in motion) under [effect]. [rtl] is a right-to-left
 * pager, whose next page lies to the left on screen: the effects keep their meaning (the page further on is the
 * incoming one) and the result is mirrored for the screen.
 *
 * Every effect is a function of the offset alone, so a drag stays exactly under the finger and a settle follows the
 * pager's own spring. A page a whole page or more away is always [PageTransform.IDENTITY], at its natural place
 * outside the screen, so a page that has gone never lies over the one in view (nor takes its touches).
 */
fun pageTransform(effect: PageTransition, offset: Float, rtl: Boolean): PageTransform {
    val distance = abs(offset)
    if (effect == PageTransition.SLIDE || distance == 0f || distance >= 1f) return PageTransform.IDENTITY
    val seen = 1f - distance
    val screen = if (rtl) -1f else 1f
    return when (effect) {
        PageTransition.SLIDE -> PageTransform.IDENTITY
        // Held in place against the pager's slide, fading as it goes.
        PageTransition.FADE -> PageTransform(alpha = seen, translationFraction = -offset * screen)
        // The page further on waits behind, smaller and fainter, and grows as the one in front slides away.
        PageTransition.DEPTH ->
            if (offset <= 0f) {
                PageTransform()
            } else {
                PageTransform(
                    alpha = seen,
                    scale = DEPTH_MIN_SCALE + (1f - DEPTH_MIN_SCALE) * seen,
                    translationFraction = -offset * screen,
                    layer = -1,
                )
            }
        // The page before waits beneath the one sliding in over it: shrinking and fading as it is covered.
        PageTransition.STACK ->
            if (offset >= 0f) {
                PageTransform()
            } else {
                PageTransform(
                    alpha = seen,
                    scale = STACK_MIN_SCALE + (1f - STACK_MIN_SCALE) * seen,
                    translationFraction = -offset * screen,
                    layer = -1,
                )
            }
        // Each page turns on the edge it shares with the centre page, its far side going away from the viewer.
        PageTransition.CUBE -> PageTransform(
            rotationYDegrees = CUBE_DEGREES * min(distance, 1f) * (if (offset > 0f) 1f else -1f) * screen,
            pivotX = if ((offset > 0f) != rtl) 0f else 1f,
        )
    }
}

/** How small the page waiting behind grows from, under [PageTransition.DEPTH] and [PageTransition.STACK]. */
private const val DEPTH_MIN_SCALE = 0.75f
private const val STACK_MIN_SCALE = 0.88f

/** A page lying a whole page away has turned this far under [PageTransition.CUBE]. */
private const val CUBE_DEGREES = 90f

/**
 * The effect in force: [PageTransition.SLIDE] whenever the system's animations are off (the animator duration scale
 * is 0), whatever was chosen; it is also the effect while pages are being rearranged or edited, where [rearranging]
 * says so (pages shrunken in edit mode, or a drag across pages need to stay where they are drawn).
 */
fun effectiveTransition(chosen: PageTransition, animationsOn: Boolean, rearranging: Boolean): PageTransition =
    if (animationsOn && !rearranging) chosen else PageTransition.SLIDE
