package io.github.ninock.pocketlauncher.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material3.MotionScheme

/**
 * PocketLauncher's motion, in one place: calm, with no visible overshoot, and as quick as 1.0's Expressive springs
 * (the owner's "calmer, but equally fast").
 *
 * - **The scheme** is Material's standard one ([MotionScheme.standard]), the theme's (so every Material component and
 *   every `MaterialTheme.motionScheme` reader follows it). Its spatial springs (where things are, how big, their
 *   shape) are damped 0.9, an overshoot of about 0.1 % that nobody sees, where Expressive's bounced (0.8, and 0.6 for
 *   the fast one: about 9 %). They are stiffer to match, so each reaches its target about as soon as the Expressive
 *   spring it replaces did, and settles sooner. Its effects springs (fades, colours) are critically damped and short.
 * - **The app's own motion** takes its springs from the roles below, so any one of them can be tuned here later. Each
 *   is a spring of the scheme, or critically damped; `MotionTest` checks that none overshoots visibly and each is as
 *   quick as the 1.0 spring it replaced.
 * - **The animator duration scale**: everything animates in a composition's coroutine scope, whose
 *   `MotionDurationScale` follows the system's animator duration scale ("Remove animations" lands at once).
 */
object Motion {
    /** The theme's motion scheme. */
    val scheme: MotionScheme = MotionScheme.standard()

    // The scheme's springs.

    /** Spatial, the usual speed: damping 0.9. */
    fun <T> spatial(): FiniteAnimationSpec<T> = scheme.defaultSpatialSpec()

    /** Spatial, for small or quick moves (a press, a resize). */
    fun <T> fastSpatial(): FiniteAnimationSpec<T> = scheme.fastSpatialSpec()

    /** Spatial, for large or deliberate moves. */
    fun <T> slowSpatial(): FiniteAnimationSpec<T> = scheme.slowSpatialSpec()

    /** Effects (fades, colours): critically damped and short. */
    fun <T> effects(): FiniteAnimationSpec<T> = scheme.defaultEffectsSpec()

    fun <T> fastEffects(): FiniteAnimationSpec<T> = scheme.fastEffectsSpec()

    // The app's roles.

    /**
     * The drawer, the left panel, the widget picker, built-in search and the first-run flow, settling after a swipe or
     * opening and closing.
     */
    fun <T> sheet(): FiniteAnimationSpec<T> = spatial()

    /** Edit mode coming in: the pages shrink about the press, the bar's buttons rise. */
    fun <T> editEnter(): FiniteAnimationSpec<T> = spatial()

    /**
     * Edit mode leaving, the same path back. It never bounced (critically damped), so it keeps 1.0's spring exactly:
     * the stiffness H2 gave it, 1.6 times Expressive's 380.
     */
    fun <T> editLeave(): FiniteAnimationSpec<T> = spring(Spring.DampingRatioNoBouncy, EDIT_LEAVE_STIFFNESS)

    /**
     * A folder opening: the card out of its icon; a large folder's apps flying out of its card to the full-screen grid,
     * and home fading out behind them.
     */
    fun <T> folderOpen(): FiniteAnimationSpec<T> = spatial()

    /** A folder closing back into its icon, or its apps flying back into its card, a little quicker than it opened. */
    fun <T> folderClose(): FiniteAnimationSpec<T> = fastSpatial()

    /** A long-press menu growing out of its anchor (its shape morph and scale). */
    fun <T> menuOpen(): FiniteAnimationSpec<T> = spatial()

    /** A menu changing size (Edit turning into the rename field). */
    fun <T> menuResize(): FiniteAnimationSpec<T> = fastSpatial()

    /** A dragged picture flying to where it landed or back, and items moving aside for it. */
    fun <T> dragFlight(): FiniteAnimationSpec<T> = spatial()

    /** A dragged picture lifting off and settling to its landing size. */
    fun <T> dragLift(): FiniteAnimationSpec<T> = fastSpatial()

    /** The icon or folder a drop would merge into growing a little. It never bounced, so it keeps 1.0's spring. */
    fun <T> dragHighlight(): FiniteAnimationSpec<T> = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)

    /** A dragged picture fading away where it was dropped. */
    fun <T> dragVanish(): FiniteAnimationSpec<T> = effects()

    /** A pressed tile, button or plate shrinking a little, and growing back. */
    fun <T> press(): FiniteAnimationSpec<T> = fastSpatial()

    /** A widget stack settling on its next, previous or same widget after a swipe (L7). */
    fun <T> stackSettle(): FiniteAnimationSpec<T> = spatial()

    /** Edit mode's leave: H2's 1.6 times Expressive's default stiffness (380), as in 1.0. */
    const val EDIT_LEAVE_STIFFNESS = 608f
}
