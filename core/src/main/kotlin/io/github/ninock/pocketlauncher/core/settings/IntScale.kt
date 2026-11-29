package io.github.ninock.pocketlauncher.core.settings

import kotlin.math.roundToInt

/**
 * Maps an integer setting onto the stops of a slider. Values run over [range] in [step]s. With [auto] set, the first
 * stop (position 0) means "Auto" and stores that sentinel; the range then starts at position 1.
 *
 * For example `IntScale(4..8, auto = 0)` has 6 stops: Auto, 4, 5, 6, 7, 8.
 *
 * A settings row doesn't draw that Auto stop on its slider: an Auto at the left end reads as the smallest value (the
 * owner took "Auto (5)" there for the minimum). The row's slider runs over [range] alone ([withoutAuto]), smallest on
 * the left, with the thumb where Auto resolves to now ([shownValue]), and Auto is a toggle of its own.
 */
class IntScale(val range: IntRange, val step: Int = 1, val auto: Int? = null) {
    init {
        require(step > 0) { "step must be positive" }
        require(!range.isEmpty()) { "range must not be empty" }
        require((range.last - range.first) % step == 0) { "range must be a whole number of steps" }
        require(auto == null || auto !in range) { "the auto value must lie outside the range" }
    }

    private val offset = if (auto != null) 1 else 0

    /** How many stops the slider has. */
    val positions: Int = (range.last - range.first) / step + 1 + offset

    /** The last stop; the slider runs from 0 to this. */
    val lastPosition: Int get() = positions - 1

    /** The stops between the two ends, as a Material slider's `steps` counts them. */
    val steps: Int get() = (positions - 2).coerceAtLeast(0)

    fun isAuto(value: Int): Boolean = auto != null && value == auto

    /** The value at [position], rounded to the nearest stop and clamped to the ends. */
    fun valueAt(position: Float): Int {
        val stop = if (position.isNaN()) 0 else position.roundToInt().coerceIn(0, lastPosition)
        if (auto != null && stop == 0) return auto
        return range.first + (stop - offset) * step
    }

    /** The stop showing [value]: 0 for Auto, otherwise the nearest stop, with values outside the range clamped. */
    fun positionOf(value: Int): Int {
        if (isAuto(value)) return 0
        val clamped = value.coerceIn(range)
        return offset + (clamped - range.first + step / 2) / step
    }

    /** [value] as the scale would store it: Auto stays Auto, anything else snaps to the nearest stop. */
    fun snap(value: Int): Int = valueAt(positionOf(value).toFloat())

    /** The scale's values without the Auto stop: [range] alone, the smallest at position 0. Itself when it has no Auto. */
    fun withoutAuto(): IntScale = if (auto == null) this else IntScale(range, step)

    /**
     * Where a slider over [withoutAuto] shows [value]: Auto at [resolved] (what Auto stands for now; the first value
     * while that isn't known yet), anything else at its own stop, clamped and snapped.
     */
    fun shownValue(value: Int, resolved: Int?): Int = withoutAuto().snap(if (isAuto(value)) resolved ?: range.first else value)
}
