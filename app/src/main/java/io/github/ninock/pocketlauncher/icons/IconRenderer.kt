package io.github.ninock.pocketlauncher.icons

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.WorkerThread
import androidx.core.graphics.createBitmap
import io.github.ninock.pocketlauncher.core.icons.GLYPH_FRACTION
import io.github.ninock.pocketlauncher.core.icons.IconShape
import io.github.ninock.pocketlauncher.core.icons.IconStyle
import io.github.ninock.pocketlauncher.core.icons.ThemedArtwork
import io.github.ninock.pocketlauncher.core.icons.ThemedIconMode
import io.github.ninock.pocketlauncher.core.icons.duotone
import io.github.ninock.pocketlauncher.core.icons.legacyBounds
import io.github.ninock.pocketlauncher.core.icons.legacyContentRect
import io.github.ninock.pocketlauncher.core.icons.opaqueBounds
import io.github.ninock.pocketlauncher.core.icons.themedGlyph
import io.github.ninock.pocketlauncher.core.icons.tinted

/**
 * Draws an icon in an [IconStyle] (spec §5.6): a square bitmap [IconStyle.sizePx] wide with the shape baked in.
 * - An adaptive icon is reshaped from its own layers: background and foreground are drawn with their bleed (the
 *   layers are half as large again as the icon, as the platform draws them), then cut to the shape with antialiased
 *   edges. The drawable the platform already masked is never clipped again.
 * - With themed icons on (Android 13+), an adaptive icon with a monochrome layer is drawn as that layer, tinted with
 *   the theme's on-primary-container colour on its primary container. With Apps that support it, every other icon
 *   keeps its own colours.
 * - With All apps, an icon without a monochrome layer gets a generated one that sits next to the real ones: a glyph
 *   from its own artwork (the adaptive foreground, or the legacy drawable; core [themedGlyph]) in on-primary-container
 *   on a primary-container plate, its longer side two thirds of the icon ([GLYPH_FRACTION]), like a real monochrome
 *   layer's artwork. Artwork with no usable contrast is drawn as a [duotone] in the same two colours instead.
 * - A legacy icon (not adaptive) is otherwise scaled onto a plate of the shape in the theme's surface-container-highest
 *   colour: its visible part fills [LEGACY_FRACTION] of the plate, centred.
 * - L4: an icon pack's icons are drawn as the pack drew them ([renderPackIcon]), and the apps a pack has no icon for
 *   may be styled with its plate, mask and overlay ([renderStyled]); neither is ever themed.
 *
 * Not thread-safe; the icon cache calls it on its one icon dispatcher only.
 */
class IconRenderer {
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val platePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val partPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** The outline every icon of a style shares, and what it was made for (shape, size, the device's mask). */
    private var outlineKey: Triple<IconShape, Int, Int>? = null
    private var outlinePath: Path? = null

    @WorkerThread
    fun render(drawable: Drawable, style: IconStyle): Bitmap {
        val size = style.sizePx
        val outline = outlineOf(style)
        val out = createBitmap(size, size)
        val canvas = Canvas(out)
        val monochrome = if (style.themed != ThemedIconMode.OFF && drawable is AdaptiveIconDrawable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            drawable.monochrome
        } else {
            null
        }
        when {
            drawable is AdaptiveIconDrawable -> {
                val layers = when {
                    monochrome != null -> drawMonochrome(monochrome, style)
                    style.themed == ThemedIconMode.ALL -> generatedFromLayers(drawable, style)
                    else -> drawLayers(drawable, size)
                }
                drawShaped(canvas, outline, layers)
            }
            style.themed == ThemedIconMode.ALL -> drawGeneratedLegacy(canvas, outline, drawable, style)
            else -> {
                platePaint.color = style.plateColor
                canvas.drawPath(outline, platePaint)
                val content = legacyContent(drawable, size)
                drawTrimmed(canvas, content, content.pixels(), size)
                content.recycle()
            }
        }
        return out
    }

    /**
     * L4: an icon pack's drawable (a covered app's, or a custom icon), as the pack drew it: an adaptive one in the
     * style's shape, any other fitted into the square at its own aspect, with no plate and nothing trimmed. Never
     * themed: a pack's icons are its own look.
     */
    @WorkerThread
    fun renderPackIcon(drawable: Drawable, style: IconStyle): Bitmap {
        if (drawable is AdaptiveIconDrawable) return render(drawable, style.copy(themed = ThemedIconMode.OFF))
        val size = style.sizePx
        val out = createBitmap(size, size)
        val (left, top, right, bottom) = legacyBounds(drawable.intrinsicWidth, drawable.intrinsicHeight, size)
        drawable.setBounds(left, top, right, bottom)
        drawable.draw(Canvas(out))
        return out
    }

    /**
     * L4: an app the pack has no icon for, styled with the pack's parts (core `PackStyle`), as ADW and Nova draw it: the
     * app's own [icon] (in the style's shape, never themed) [scale] times the icon's size, centred; then [mask]'s
     * opaque pixels cut away from it, [back] drawn behind it and [upon] over everything, each over the whole square.
     */
    @WorkerThread
    fun renderStyled(icon: Drawable, back: Drawable?, mask: Drawable?, upon: Drawable?, scale: Float, style: IconStyle): Bitmap {
        val size = style.sizePx
        val own = render(icon, style.copy(themed = ThemedIconMode.OFF))
        val out = createBitmap(size, size)
        val canvas = Canvas(out)
        val inset = size * (1f - scale) / 2f
        canvas.drawBitmap(own, null, RectF(inset, inset, size - inset, size - inset), bitmapPaint)
        own.recycle()
        mask?.let { drawPart(canvas, it, size, PorterDuff.Mode.DST_OUT) }
        back?.let { drawPart(canvas, it, size, PorterDuff.Mode.DST_OVER) }
        upon?.let { drawPart(canvas, it, size, null) }
        return out
    }

    /** One of a pack's parts over the whole square, composited with [mode] (plain drawing for null). */
    private fun drawPart(canvas: Canvas, part: Drawable, size: Int, mode: PorterDuff.Mode?) {
        val layer = createBitmap(size, size)
        part.setBounds(0, 0, size, size)
        part.draw(Canvas(layer))
        partPaint.xfermode = mode?.let(::PorterDuffXfermode)
        canvas.drawBitmap(layer, 0f, 0f, partPaint)
        partPaint.xfermode = null
        layer.recycle()
    }

    /** [layers] (a square the icon's size) drawn through the shape's [outline], antialiased; [layers] is recycled. */
    private fun drawShaped(canvas: Canvas, outline: Path, layers: Bitmap) {
        shapePaint.shader = BitmapShader(layers, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        canvas.drawPath(outline, shapePaint)
        shapePaint.shader = null
        layers.recycle()
    }

    /** The adaptive icon's layers, unmasked, with their bleed: each layer's bounds reach a quarter beyond each side. */
    private fun drawLayers(icon: AdaptiveIconDrawable, size: Int): Bitmap {
        val layers = createBitmap(size, size)
        val canvas = Canvas(layers)
        icon.background?.let { drawWithBleed(it, canvas, size) }
        icon.foreground?.let { drawWithBleed(it, canvas, size) }
        return layers
    }

    /** The monochrome layer, with its bleed, tinted on-primary-container on the primary container. */
    private fun drawMonochrome(monochrome: Drawable, style: IconStyle): Bitmap {
        val size = style.sizePx
        val layers = createBitmap(size, size)
        val canvas = Canvas(layers)
        canvas.drawColor(style.themedBackground)
        monochrome.mutate()
        monochrome.colorFilter = PorterDuffColorFilter(style.themedForeground, PorterDuff.Mode.SRC_IN)
        drawWithBleed(monochrome, canvas, size)
        return layers
    }

    /** [layer] drawn as an adaptive icon draws its layers: half as large again as the icon, centred. */
    private fun drawWithBleed(layer: Drawable, canvas: Canvas, size: Int) {
        val bleed = size / 4
        layer.setBounds(-bleed, -bleed, size + bleed, size + bleed)
        layer.draw(canvas)
    }

    /**
     * A generated themed icon for an adaptive icon without a monochrome layer: a glyph from its foreground on the
     * primary container, or, with no usable contrast there, the whole icon as a duotone.
     */
    private fun generatedFromLayers(icon: AdaptiveIconDrawable, style: IconStyle): Bitmap {
        val size = style.sizePx
        val foreground = createBitmap(size, size)
        icon.foreground?.let { drawWithBleed(it, Canvas(foreground), size) }
        val artwork = themedGlyph(foreground.pixels(), size, size)
        foreground.recycle()
        if (artwork is ThemedArtwork.Glyph) return glyphOnPlate(artwork, style)
        val layers = drawLayers(icon, size)
        val pixels = duotone(layers.pixels(), style.themedBackground, style.themedForeground)
        layers.setPixels(pixels, 0, size, 0, 0, size, size)
        val plate = createBitmap(size, size)
        Canvas(plate).apply {
            drawColor(style.themedBackground)
            drawBitmap(layers, 0f, 0f, bitmapPaint)
        }
        layers.recycle()
        return plate
    }

    /**
     * A generated themed icon for a legacy drawable: the glyph from its artwork (its transparent margins left out) on a
     * primary-container plate of the shape, or, with no usable contrast, the drawable as a duotone on that plate.
     */
    private fun drawGeneratedLegacy(canvas: Canvas, outline: Path, drawable: Drawable, style: IconStyle) {
        val size = style.sizePx
        val content = legacyContent(drawable, size)
        val pixels = content.pixels()
        when (val artwork = themedGlyph(pixels, size, size)) {
            is ThemedArtwork.Glyph -> drawShaped(canvas, outline, glyphOnPlate(artwork, style))
            ThemedArtwork.Duotone -> {
                platePaint.color = style.themedBackground
                canvas.drawPath(outline, platePaint)
                content.setPixels(duotone(pixels, style.themedBackground, style.themedForeground), 0, size, 0, 0, size, size)
                drawTrimmed(canvas, content, pixels, size)
            }
        }
        content.recycle()
    }

    /** [glyph] tinted on-primary-container, its inked part scaled into the safe zone, on a primary-container square. */
    private fun glyphOnPlate(glyph: ThemedArtwork.Glyph, style: IconStyle): Bitmap {
        val size = style.sizePx
        val plate = createBitmap(size, size)
        val canvas = Canvas(plate)
        canvas.drawColor(style.themedBackground)
        val ink = createBitmap(glyph.width, glyph.height)
        ink.setPixels(glyph.tinted(style.themedForeground), 0, glyph.width, 0, 0, glyph.width, glyph.height)
        legacyContentRect(glyph.left, glyph.top, glyph.right, glyph.bottom, size, GLYPH_FRACTION)?.let { target ->
            canvas.drawBitmap(ink, Rect(glyph.left, glyph.top, glyph.right, glyph.bottom), RectF(target[0], target[1], target[2], target[3]), bitmapPaint)
        }
        ink.recycle()
        return plate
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
     * A legacy [drawable] drawn into a square [size] wide; one that isn't square is drawn at its own aspect, fitted
     * into the square, so it is never stretched.
     */
    private fun legacyContent(drawable: Drawable, size: Int): Bitmap {
        val content = createBitmap(size, size)
        val (left, top, right, bottom) = legacyBounds(drawable.intrinsicWidth, drawable.intrinsicHeight, size)
        drawable.setBounds(left, top, right, bottom)
        drawable.draw(Canvas(content))
        return content
    }

    /**
     * Draws [content]'s visible part (its transparent margins trimmed, as [pixels], the pixels it was drawn with, show
     * them) centred on the plate, its longer side [LEGACY_FRACTION] of it.
     */
    private fun drawTrimmed(canvas: Canvas, content: Bitmap, pixels: IntArray, size: Int) {
        val box = opaqueBounds(pixels, size, size)
        val target = box?.let { legacyContentRect(it[0], it[1], it[2], it[3], size, LEGACY_FRACTION) }
        if (box != null && target != null) {
            canvas.drawBitmap(content, Rect(box[0], box[1], box[2], box[3]), RectF(target[0], target[1], target[2], target[3]), bitmapPaint)
        }
    }

    private fun Bitmap.pixels(): IntArray = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    companion object {
        /** How much of the plate a legacy icon's visible part spans, on its longer side (Launcher3 uses about 70 %). */
        const val LEGACY_FRACTION = 0.7f
    }
}
