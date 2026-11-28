package io.github.ninock.pocketlauncher.icons

import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import androidx.compose.material3.MaterialShapes
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.rectangle
import io.github.ninock.pocketlauncher.core.icons.IconShape
import io.github.ninock.pocketlauncher.core.icons.pathFingerprint
import java.util.concurrent.ConcurrentHashMap

/**
 * The outlines icons are drawn in (spec §5.6), from `androidx.graphics:graphics-shapes`: a circle, a squircle and a
 * rounded square made here, and four of Material 3 Expressive's [MaterialShapes]. [IconShape.SYSTEM] has no polygon:
 * it is the device's own adaptive-icon mask ([systemMask]).
 */
object IconShapes {
    private val polygons = ConcurrentHashMap<IconShape, RoundedPolygon>()

    /** [shape]'s outline fitted into the unit square (0..1 on both axes, centred); null for [IconShape.SYSTEM]. */
    fun polygon(shape: IconShape): RoundedPolygon? {
        if (shape == IconShape.SYSTEM) return null
        return polygons.getOrPut(shape) { build(shape).normalized() }
    }

    private fun build(shape: IconShape): RoundedPolygon = when (shape) {
        IconShape.CIRCLE -> RoundedPolygon.circle(numVertices = 8)
        // A continuous-curvature corner over the whole edge: the superellipse look.
        IconShape.SQUIRCLE -> RoundedPolygon.rectangle(width = 2f, height = 2f, rounding = CornerRounding(radius = 0.5f, smoothing = 1f))
        IconShape.ROUNDED_SQUARE -> RoundedPolygon.rectangle(width = 2f, height = 2f, rounding = CornerRounding(radius = 0.36f))
        IconShape.COOKIE_4 -> MaterialShapes.Cookie4Sided
        IconShape.COOKIE_9 -> MaterialShapes.Cookie9Sided
        IconShape.CLOVER -> MaterialShapes.Clover4Leaf
        IconShape.SUNNY -> MaterialShapes.Sunny
        IconShape.SYSTEM -> error("The system shape has no polygon")
    }

    /**
     * [shape]'s outline at [sizePx] × [sizePx] as cubic Bézier segments, each `x0, y0, c0x, c0y, c1x, c1y, x1, y1` in
     * pixels, one closed loop; empty for [IconShape.SYSTEM].
     */
    fun outline(shape: IconShape, sizePx: Int): List<FloatArray> {
        val polygon = polygon(shape) ?: return emptyList()
        val s = sizePx.toFloat()
        return polygon.cubics.map { c ->
            floatArrayOf(
                c.anchor0X * s, c.anchor0Y * s,
                c.control0X * s, c.control0Y * s,
                c.control1X * s, c.control1Y * s,
                c.anchor1X * s, c.anchor1Y * s,
            )
        }
    }

    /**
     * The outline icons are drawn in at [sizePx], as an Android path: [shape]'s, or for [IconShape.SYSTEM] the
     * device's adaptive-icon mask at that size.
     */
    fun path(shape: IconShape, sizePx: Int): Path {
        val segments = outline(shape, sizePx)
        if (segments.isEmpty()) return systemMask(sizePx)
        return Path().apply {
            moveTo(segments[0][0], segments[0][1])
            for (c in segments) cubicTo(c[2], c[3], c[4], c[5], c[6], c[7])
            close()
        }
    }

    /** The device's adaptive-icon mask (the shape its own launcher uses) at [sizePx] × [sizePx]. */
    fun systemMask(sizePx: Int): Path {
        val probe = AdaptiveIconDrawable(ColorDrawable(), ColorDrawable())
        probe.setBounds(0, 0, sizePx, sizePx)
        return Path(probe.iconMask)
    }

    /**
     * A fingerprint of the device's adaptive-icon mask as it is now (core pathFingerprint of its outline at a fixed
     * size): a system icon-shape overlay changes it, so the System shape's icons are rendered again.
     */
    fun systemMaskFingerprint(): Int = pathFingerprint(systemMask(MASK_PROBE_PX).approximate(MASK_ERROR_PX))

    /** The size the mask is fingerprinted at, and how closely its outline is followed there, in pixels. */
    private const val MASK_PROBE_PX = 100
    private const val MASK_ERROR_PX = 0.5f
}
