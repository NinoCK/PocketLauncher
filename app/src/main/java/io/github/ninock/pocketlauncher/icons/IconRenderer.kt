package io.github.ninock.pocketlauncher.icons

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.WorkerThread
import androidx.core.graphics.createBitmap
import io.github.ninock.pocketlauncher.core.icons.IconShape
import io.github.ninock.pocketlauncher.core.icons.IconStyle
import io.github.ninock.pocketlauncher.core.icons.legacyBounds
import io.github.ninock.pocketlauncher.core.icons.legacyContentRect
import io.github.ninock.pocketlauncher.core.icons.opaqueBounds

/**
 * Draws an icon in an [IconStyle] (spec §5.6): a square bitmap [IconStyle.sizePx] wide with the shape baked in.
 * - An adaptive icon is reshaped from its own layers: background and foreground are drawn with their bleed (the
 *   layers are half as large again as the icon, as the platform draws them), then cut to the shape with antialiased
 *   edges. The drawable the platform already masked is never clipped again.
 * - With themed icons on (Android 13+), an adaptive icon with a monochrome layer is drawn as that layer, tinted with
 *   the theme's on-primary-container colour on its primary container. One without keeps its own colours; nothing is
 *   generated for it.
 * - A legacy icon (not adaptive) is scaled onto a plate of the shape in the theme's surface-container-highest
 *   colour: its visible part fills [LEGACY_FRACTION] of the plate, centred.
 *
 * Not thread-safe; the icon cache calls it on its one icon dispatcher only.
 */
class IconRenderer {
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** The outline every icon of a style shares, and what it was made for (shape, size, the device's mask). */
    private var outlineKey: Triple<IconShape, Int, Int>? = null
    private var outlinePath: Path? = null

    @WorkerThread
    fun render(drawable: Drawable, style: IconStyle): Bitmap {
        val size = style.sizePx
        val outline = outlineOf(style)
        val out = createBitmap(size, size)
        val canvas = Canvas(out)
        if (drawable is AdaptiveIconDrawable) {
            val layers = drawLayers(drawable, style)
            shapePaint.shader = BitmapShader(layers, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            canvas.drawPath(outline, shapePaint)
            shapePaint.shader = null
            layers.recycle()
        } else {
            platePaint.color = style.plateColor
            canvas.drawPath(outline, platePaint)
            drawLegacy(canvas, drawable, size)
        }
        return out
    }

    /** The adaptive icon's layers, unmasked, with their bleed: each layer's bounds reach a quarter beyond each side. */
    private fun drawLayers(icon: AdaptiveIconDrawable, style: IconStyle): Bitmap {
        val size = style.sizePx
        val bleed = size / 4
        val bounds = Rect(-bleed, -bleed, size + bleed, size + bleed)
        val layers = createBitmap(size, size)
        val canvas = Canvas(layers)
        val monochrome = if (style.themed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) icon.monochrome else null
        if (monochrome != null) {
            canvas.drawColor(style.themedBackground)
            monochrome.mutate()
            monochrome.bounds = bounds
            monochrome.colorFilter = PorterDuffColorFilter(style.themedForeground, PorterDuff.Mode.SRC_IN)
            monochrome.draw(canvas)
        } else {
            icon.background?.let {
                it.bounds = bounds
                it.draw(canvas)
            }
            icon.foreground?.let {
                it.bounds = bounds
                it.draw(canvas)
            }
        }
        return layers
    }

    /** The shape's outline at the style's size: made once per style, not once per icon. */
    private fun outlineOf(style: IconStyle): Path {
        val key = Triple(style.shape, style.sizePx, style.maskFingerprint)
        outlinePath?.takeIf { outlineKey == key }?.let { return it }
        return IconShapes.path(style.shape, style.sizePx).also {
            outlineKey = key
            outlinePath = it
        }
    }

    /**
     * Draws [drawable]'s visible part (its transparent margins trimmed) centred on the plate. A drawable that isn't
     * square is first drawn at its own aspect, fitted into the square, so it is never stretched.
     */
    private fun drawLegacy(canvas: Canvas, drawable: Drawable, size: Int) {
        val content = createBitmap(size, size)
        val (left, top, right, bottom) = legacyBounds(drawable.intrinsicWidth, drawable.intrinsicHeight, size)
        drawable.setBounds(left, top, right, bottom)
        drawable.draw(Canvas(content))
        val pixels = IntArray(size * size)
        content.getPixels(pixels, 0, size, 0, 0, size, size)
        val box = opaqueBounds(pixels, size, size)
        val target = box?.let { legacyContentRect(it[0], it[1], it[2], it[3], size, LEGACY_FRACTION) }
        if (box != null && target != null) {
            canvas.drawBitmap(content, Rect(box[0], box[1], box[2], box[3]), RectF(target[0], target[1], target[2], target[3]), bitmapPaint)
        }
        content.recycle()
    }

    companion object {
        /** How much of the plate a legacy icon's visible part spans, on its longer side (Launcher3 uses about 70 %). */
        const val LEGACY_FRACTION = 0.7f
    }
}
