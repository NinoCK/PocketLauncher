package io.github.ninock.pocketlauncher.core.gestures

import io.github.ninock.pocketlauncher.core.drag.Point
import kotlin.math.abs
import kotlin.math.hypot

/** What two fingers on home did, once [classifyTwoFingers] can tell (L6), and the [gesture] whose action that runs. */
enum class TwoFingerMove(val gesture: HomeGesture?) {
    /** Both fingers up together. */
    SWIPE_UP(HomeGesture.TWO_FINGER_SWIPE_UP),

    /** Both fingers down together. */
    SWIPE_DOWN(HomeGesture.TWO_FINGER_SWIPE_DOWN),

    /** The fingers closed. */
    PINCH_IN(HomeGesture.PINCH_IN),

    /** The fingers opened. */
    PINCH_OUT(HomeGesture.PINCH_OUT),

    /** Anything else (sideways, or the fingers going different ways): nothing runs. */
    OTHER(null),
}

/** The two fingers' middle must travel this many touch slops before they count as a swipe. */
const val TWO_FINGER_SWIPE_SLOPS = 3f

/** The distance between the fingers must change by this many touch slops before they count as a pinch. */
const val PINCH_SLOPS = 3f

/**
 * What fingers A and B did from [startA] and [startB] (where they were when the second one went down) to [nowA] and
 * [nowB], or null while it can't be told yet. A pinch is the gap between them changing by [PINCH_SLOPS] slops, more
 * than their middle moved. A swipe is their middle travelling [TWO_FINGER_SWIPE_SLOPS] slops, at least as far as the
 * gap changed, more up or down than sideways, with neither finger going the other way by more than a slop; any other
 * move that far is [TwoFingerMove.OTHER].
 */
fun classifyTwoFingers(startA: Point, startB: Point, nowA: Point, nowB: Point, touchSlop: Float): TwoFingerMove? {
    val gapChange = distance(nowA, nowB) - distance(startA, startB)
    val dyA = nowA.y - startA.y
    val dyB = nowB.y - startB.y
    val middleDx = (nowA.x - startA.x + nowB.x - startB.x) / 2f
    val middleDy = (dyA + dyB) / 2f
    val travel = hypot(middleDx, middleDy)
    if (abs(gapChange) >= PINCH_SLOPS * touchSlop && abs(gapChange) > travel) {
        return if (gapChange < 0f) TwoFingerMove.PINCH_IN else TwoFingerMove.PINCH_OUT
    }
    if (travel < TWO_FINGER_SWIPE_SLOPS * touchSlop || travel < abs(gapChange)) return null
    if (abs(middleDy) <= abs(middleDx)) return TwoFingerMove.OTHER
    val way = if (middleDy < 0f) -1f else 1f
    if (dyA * way < -touchSlop || dyB * way < -touchSlop) return TwoFingerMove.OTHER
    return if (way < 0f) TwoFingerMove.SWIPE_UP else TwoFingerMove.SWIPE_DOWN
}

private fun distance(a: Point, b: Point): Float = hypot(a.x - b.x, a.y - b.y)
