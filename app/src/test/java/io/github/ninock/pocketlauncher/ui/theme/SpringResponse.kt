package io.github.ninock.pocketlauncher.ui.theme

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How a spring of [damping] ratio and [stiffness] (Compose's units: unit mass, so the natural frequency is the square
 * root of the stiffness) moves from rest at 0 to its target 1: the closed-form step response, for telling how quick a
 * spring is and how far it overshoots without running an animation.
 */
class SpringResponse(private val damping: Float, private val stiffness: Float) {
    private val omega = sqrt(stiffness.toDouble())
    private val zeta = damping.toDouble()

    /** Where the spring is [seconds] after it starts. */
    fun at(seconds: Double): Double {
        val t = seconds
        return when {
            zeta < 1.0 -> {
                val wd = omega * sqrt(1.0 - zeta * zeta)
                1.0 - exp(-zeta * omega * t) * (cos(wd * t) + zeta * omega / wd * sin(wd * t))
            }
            zeta == 1.0 -> 1.0 - exp(-omega * t) * (1.0 + omega * t)
            else -> {
                val root = sqrt(zeta * zeta - 1.0)
                val r1 = -omega * (zeta - root)
                val r2 = -omega * (zeta + root)
                1.0 + (r2 * exp(r1 * t) - r1 * exp(r2 * t)) / (r1 - r2)
            }
        }
    }

    /** Milliseconds until it first reaches [fraction] of the way. */
    fun msTo(fraction: Double): Double = samples().first { (_, x) -> x >= fraction }.first * 1000.0

    /** Milliseconds until it stays within [tolerance] of the target for good: how long it visibly moves. */
    fun settleMs(tolerance: Double = 0.02): Double = (samples().lastOrNull { (_, x) -> kotlin.math.abs(1.0 - x) > tolerance }?.first ?: 0.0) * 1000.0

    /** How far past the target it goes, as a fraction of the way (0 for none). */
    fun overshoot(): Double = (samples().maxOf { it.second } - 1.0).coerceAtLeast(0.0)

    private fun samples(): Sequence<Pair<Double, Double>> = generateSequence(0) { it + 1 }.take(STEPS).map { i ->
        val t = i * STEP
        t to at(t)
    }

    private companion object {
        const val STEP = 0.0001
        const val STEPS = 30_000
    }
}
