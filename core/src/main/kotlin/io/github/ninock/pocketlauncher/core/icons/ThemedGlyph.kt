package io.github.ninock.pocketlauncher.core.icons

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Which apps themed icons cover (Android 13+, spec §5.6): none; only apps that ship a monochrome layer (the others keep
 * their own icon); or every app, with a generated themed icon ([themedGlyph]) for those without one.
 */
enum class ThemedIconMode { OFF, SUPPORTED, ALL }

/** What a generated themed icon draws for an app that has no monochrome layer of its own. */
sealed interface ThemedArtwork {
    /**
     * A single-tone glyph: [alpha] (0–255, one per pixel of the [width] × [height] artwork, row by row) is how much of
     * the theme's ink each pixel takes. [left], [top], [right] and [bottom] (exclusive) bound its inked part, which the
     * renderer scales into the icon's safe zone ([GLYPH_FRACTION]).
     */
    class Glyph(
        val alpha: IntArray,
        val width: Int,
        val height: Int,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) : ThemedArtwork {
        /** The share of the glyph's own box its ink covers, 0–1. */
        val coverage: Float
            get() {
                var sum = 0L
                for (y in top until bottom) for (x in left until right) sum += alpha[y * width + x]
                return sum / (255f * (right - left) * (bottom - top))
            }
    }

    /** No usable contrast (a picture, a gradient, a flat colour): the artwork is drawn as a [duotone] instead. */
    data object Duotone : ThemedArtwork
}

/**
 * How much of the icon a generated glyph's longer side spans: the safe zone a real monochrome layer's artwork keeps
 * to (about two thirds of the icon), so generated and real themed icons line up.
 */
const val GLYPH_FRACTION = 2f / 3f

/**
 * Turns an app's own artwork into a themed glyph (spec §5.6, "All apps"). [pixels] are ARGB, not premultiplied,
 * [width] × [height]: the adaptive foreground layer drawn as the icon shows it, or a legacy icon drawn at the icon size
 * (its transparent margins are left out by the bounds worked out here).
 *
 * The glyph is an alpha mask taken against the artwork's own dominant background:
 * - **A body with a background** (the visible part fills most of its box: a full-bleed layer, or a plate on
 *   transparency, as most legacy icons are). The background is the colour around the body's edge, and each pixel's ink
 *   is how far its tone stands from it ([toneDistance]: luminance first, colour second), so a white logo on a colour
 *   and a colour logo on white both come out as the logo. An edge of no one colour (a picture, a gradient) gives no
 *   background, and the artwork is a [ThemedArtwork.Duotone].
 * - **A shape on transparency** (a logo layer, the usual adaptive foreground): the shape itself, by its alpha, with
 *   faint shadows left out.
 *
 * A mask that comes out empty, nearly full, or soft (mostly half tones, as a gradient gives) has no usable contrast and
 * is a [ThemedArtwork.Duotone] too, as is an artwork with nothing visible. Pure, so it is tested on the JVM.
 */
fun themedGlyph(pixels: IntArray, width: Int, height: Int): ThemedArtwork {
    require(width > 0 && height > 0 && pixels.size >= width * height) { "A $width × $height artwork of ${pixels.size} pixels" }
    val box = visibleBox(pixels, width, height) ?: return ThemedArtwork.Duotone
    val (boxLeft, boxTop, boxRight, boxBottom) = box
    val boxArea = (boxRight - boxLeft) * (boxBottom - boxTop)
    var visible = 0
    for (y in boxTop until boxBottom) for (x in boxLeft until boxRight) if (pixels[y * width + x] ushr 24 >= VISIBLE_ALPHA) visible++
    val alpha = IntArray(width * height)
    if (visible.toFloat() / boxArea >= BODY_FILL) {
        val background = edgeColor(pixels, width, box) ?: return ThemedArtwork.Duotone
        var near = 0
        for (y in boxTop until boxBottom) {
            for (x in boxLeft until boxRight) {
                val pixel = pixels[y * width + x]
                val a = pixel ushr 24
                // The body's fringe (its anti-aliased edge, a drop shadow) is never ink.
                if (a < VISIBLE_ALPHA) continue
                val distance = toneDistance(pixel, background)
                if (distance < CONTRAST_LOW) near++
                alpha[y * width + x] = Math.round(a * smoothstep(CONTRAST_LOW, CONTRAST_HIGH, distance))
            }
        }
        // Too little of the body is that colour for it to be the background the rest stands on.
        if (near.toFloat() / visible < BACKGROUND_SHARE) return ThemedArtwork.Duotone
    } else {
        for (y in boxTop until boxBottom) {
            for (x in boxLeft until boxRight) {
                val a = pixels[y * width + x] ushr 24
                alpha[y * width + x] = Math.round(255 * smoothstep(SHADOW_LOW, SHADOW_HIGH, a / 255f))
            }
        }
    }
    val inked = alphaBounds(alpha, width, height) ?: return ThemedArtwork.Duotone
    val glyph = ThemedArtwork.Glyph(alpha, width, height, inked[0], inked[1], inked[2], inked[3])
    val inkedArea = (inked[2] - inked[0]) * (inked[3] - inked[1])
    val coverage = glyph.coverage
    val strayPixels = inkedArea < boxArea * MIN_GLYPH_AREA || coverage < MIN_COVERAGE
    val solidBlock = coverage > MAX_COVERAGE && inkedArea >= boxArea * FULL_AREA
    return if (strayPixels || solidBlock || solidShare(alpha) < SOLID_SHARE) ThemedArtwork.Duotone else glyph
}

/**
 * The glyph's pixels in [ink] (ARGB): the ink's colour with each pixel's alpha scaled by the mask, not premultiplied,
 * ready to be set into a bitmap.
 */
fun ThemedArtwork.Glyph.tinted(ink: Int): IntArray {
    val inkAlpha = ink ushr 24
    val rgb = ink and 0xFFFFFF
    return IntArray(alpha.size) { i -> ((alpha[i] * inkAlpha + 127) / 255 shl 24) or rgb }
}

/**
 * The duotone a generated themed icon falls back to (spec §5.6): [pixels] (ARGB, not premultiplied) with each visible
 * pixel's luminance mapped between [plate] (the theme's primary container) and [ink] (on-primary-container), alpha
 * kept. The artwork's own tonal range is stretched over the two (its 2nd to 98th percentile, so a few stray pixels
 * don't flatten it), and its most common tone goes to [plate], so it sits on the plate like a real themed icon's
 * background. A flat artwork, with no range to stretch, is drawn wholly in [ink]: never an empty plate.
 */
fun duotone(pixels: IntArray, plate: Int, ink: Int): IntArray {
    val bins = IntArray(TONE_BINS)
    var visible = 0
    for (pixel in pixels) {
        if (pixel ushr 24 < VISIBLE_ALPHA) continue
        bins[toneBin(luma(pixel))]++
        visible++
    }
    val low = percentileTone(bins, visible, 0.02f)
    val high = percentileTone(bins, visible, 0.98f)
    val common = (bins.indices.maxBy { bins[it] } + 0.5f) / TONE_BINS
    val span = high - low
    // Whichever end of the range the common tone is nearer becomes the plate's end.
    val plateAtLow = common - low <= high - common
    return IntArray(pixels.size) { i ->
        val pixel = pixels[i]
        val a = pixel ushr 24
        if (a == 0) {
            0
        } else {
            val t = if (visible == 0 || span < MIN_TONE_SPAN) {
                1f
            } else {
                val along = ((luma(pixel) - low) / span).coerceIn(0f, 1f)
                if (plateAtLow) along else 1f - along
            }
            (a shl 24) or (lerpColor(plate, ink, t) and 0xFFFFFF)
        }
    }
}

/**
 * How far apart two colours' tones are, 0–1: their luminance difference, or, for two colours of about the same
 * luminance (red on green, say), a share of their colour difference, whichever is larger. Alpha is ignored.
 */
fun toneDistance(a: Int, b: Int): Float {
    val luminance = abs(luma(a) - luma(b))
    val dr = (a shr 16 and 0xFF) - (b shr 16 and 0xFF)
    val dg = (a shr 8 and 0xFF) - (b shr 8 and 0xFF)
    val db = (a and 0xFF) - (b and 0xFF)
    val colour = sqrt((dr * dr + dg * dg + db * db).toFloat()) / MAX_RGB_DISTANCE
    return max(luminance, CHROMA_WEIGHT * colour)
}

/** The luma of [color] (Rec. 709 weights on its encoded channels), 0–1. */
fun luma(color: Int): Float =
    (0.2126f * (color shr 16 and 0xFF) + 0.7152f * (color shr 8 and 0xFF) + 0.0722f * (color and 0xFF)) / 255f

/** The box of the pixels at least half opaque: left, top, right, bottom (exclusive); null when there are none. */
private fun visibleBox(pixels: IntArray, width: Int, height: Int): IntArray? =
    boundsWhere(width, height) { pixels[it] ushr 24 >= VISIBLE_ALPHA }

/** The box of a mask's inked pixels (above [INK_THRESHOLD], fainter ones being anti-aliasing); null when none are. */
private fun alphaBounds(alpha: IntArray, width: Int, height: Int): IntArray? =
    boundsWhere(width, height) { alpha[it] > INK_THRESHOLD }

private inline fun boundsWhere(width: Int, height: Int, inside: (Int) -> Boolean): IntArray? {
    var left = width
    var top = height
    var right = -1
    var bottom = -1
    for (y in 0 until height) {
        for (x in 0 until width) {
            if (inside(y * width + x)) {
                left = min(left, x)
                right = max(right, x)
                if (top > y) top = y
                bottom = y
            }
        }
    }
    return if (right < 0) null else intArrayOf(left, top, right + 1, bottom + 1)
}

/**
 * The background of a body: the most common colour (4 bits a channel, then the mean of its bucket) among the visible
 * pixels of the ring along [box]'s edge, a twelfth of its side wide. Null when the ring isn't mostly that one colour
 * (a picture or a gradient reaches the edge), or nothing in it is visible.
 */
private fun edgeColor(pixels: IntArray, width: Int, box: IntArray): Int? {
    val (left, top, right, bottom) = box
    val ring = max(1, min(right - left, bottom - top) / RING_PARTS)
    val counts = IntArray(BUCKETS)
    val reds = LongArray(BUCKETS)
    val greens = LongArray(BUCKETS)
    val blues = LongArray(BUCKETS)
    var ringPixels = 0
    for (y in top until bottom) {
        for (x in left until right) {
            val onEdge = x < left + ring || x >= right - ring || y < top + ring || y >= bottom - ring
            val pixel = pixels[y * width + x]
            if (!onEdge || pixel ushr 24 < VISIBLE_ALPHA) continue
            val r = pixel shr 16 and 0xFF
            val g = pixel shr 8 and 0xFF
            val b = pixel and 0xFF
            val bucket = (r shr 4 shl 8) or (g shr 4 shl 4) or (b shr 4)
            counts[bucket]++
            reds[bucket] += r.toLong()
            greens[bucket] += g.toLong()
            blues[bucket] += b.toLong()
            ringPixels++
        }
    }
    if (ringPixels == 0) return null
    val most = counts.indices.maxBy { counts[it] }
    val n = counts[most]
    val color = (0xFF shl 24) or ((reds[most] / n).toInt() shl 16) or ((greens[most] / n).toInt() shl 8) or (blues[most] / n).toInt()
    // A second pass over the ring, on primitives: no list of boxed pixels.
    var alike = 0
    for (y in top until bottom) {
        for (x in left until right) {
            val onEdge = x < left + ring || x >= right - ring || y < top + ring || y >= bottom - ring
            val pixel = pixels[y * width + x]
            if (onEdge && pixel ushr 24 >= VISIBLE_ALPHA && toneDistance(pixel, color) < CONTRAST_LOW) alike++
        }
    }
    return color.takeIf { alike >= ringPixels * EDGE_SHARE }
}

/** Of a mask's inked pixels, the share that are solid ink: a clean glyph is mostly solid, a gradient mostly half tones. */
private fun solidShare(alpha: IntArray): Float {
    var inked = 0
    var solid = 0
    for (a in alpha) {
        if (a <= INK_THRESHOLD) continue
        inked++
        if (a >= SOLID_ALPHA) solid++
    }
    return if (inked == 0) 0f else solid.toFloat() / inked
}

private fun toneBin(tone: Float): Int = (tone * TONE_BINS).toInt().coerceIn(0, TONE_BINS - 1)

/** The tone below which [share] of the [total] pixels counted in [bins] fall, at its bin's middle. */
private fun percentileTone(bins: IntArray, total: Int, share: Float): Float {
    val wanted = share * total
    var seen = 0
    for (i in bins.indices) {
        seen += bins[i]
        if (seen >= wanted) return (i + 0.5f) / TONE_BINS
    }
    return 1f
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun lerpColor(from: Int, to: Int, t: Float): Int {
    fun channel(shift: Int): Int {
        val a = from shr shift and 0xFF
        val b = to shr shift and 0xFF
        return Math.round(a + (b - a) * t)
    }
    return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/** A pixel at least this opaque is part of the artwork when its shape and colours are measured. */
private const val VISIBLE_ALPHA = 128

/** A visible part filling at least this share of its box is a body with a background, not a shape on transparency. */
private const val BODY_FILL = 0.7f

/** The edge ring the background is read from is this many times narrower than the body's box. */
private const val RING_PARTS = 12

/** At least this share of the edge ring must be the background colour for the body to have one. */
private const val EDGE_SHARE = 0.6f

/** Below this tone distance a pixel is the background; from [CONTRAST_HIGH] on it is solid ink. */
private const val CONTRAST_LOW = 0.1f
private const val CONTRAST_HIGH = 0.28f

/** At least this share of a body's visible pixels must be its background colour. */
private const val BACKGROUND_SHARE = 0.25f

/** How much a colour difference counts next to a luminance difference. */
private const val CHROMA_WEIGHT = 0.6f

private val MAX_RGB_DISTANCE = sqrt(3f * 255f * 255f)

/** A shape's pixels fainter than this (a shadow) carry no ink; from [SHADOW_HIGH] on they are solid. */
private const val SHADOW_LOW = 0.25f
private const val SHADOW_HIGH = 0.75f

/** A mask pixel above this alpha is inked; fainter ones are anti-aliasing and noise. */
private const val INK_THRESHOLD = 24

/** A mask pixel at least this strong is solid ink. */
private const val SOLID_ALPHA = 200

/** At least this share of a glyph's inked pixels must be solid ink, or it is a soft shape (a gradient's). */
private const val SOLID_SHARE = 0.5f

/** A glyph's box smaller than this share of the artwork's box is a few stray pixels. */
private const val MIN_GLYPH_AREA = 0.01f

/** A glyph covering less than this share of its own box is empty. */
private const val MIN_COVERAGE = 0.04f

/** A glyph covering more than this share of its own box, a box nearly the artwork's ([FULL_AREA]), is a solid block. */
private const val MAX_COVERAGE = 0.9f
private const val FULL_AREA = 0.8f

private const val BUCKETS = 4096
private const val TONE_BINS = 64

/** A tonal range narrower than this is flat: there is nothing to stretch. */
private const val MIN_TONE_SPAN = 0.05f
