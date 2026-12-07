package io.github.ninock.pocketlauncher.core.icons

import java.io.DataInput
import java.io.DataOutput
import java.io.IOException
import java.util.zip.CRC32
import kotlin.math.max

/**
 * The outline every app icon is drawn in (spec §5.6): the device's own adaptive-icon mask, three geometric shapes, or
 * one of four Material shapes. Stored by name; an unknown name reads as [SYSTEM].
 */
enum class IconShape { SYSTEM, CIRCLE, SQUIRCLE, ROUNDED_SQUARE, COOKIE_4, COOKIE_9, CLOVER, SUNNY }

/**
 * Everything a rendered icon's pixels depend on, besides the app itself: the shape, which apps themed icons cover
 * (Android 13+), the size in pixels and the screen density it was rendered for, whether the theme is dark, and the
 * theme colours used (the plate behind legacy icons; the background and tint of themed ones). Colours are ARGB.
 * [maskFingerprint] is the device's adaptive-icon mask ([pathFingerprint] of it), which the [IconShape.SYSTEM] shape
 * draws in: a system icon-shape overlay changes it without any other setting changing.
 *
 * L4: [pack] is the icon pack apps are drawn from (its exact version), null for the apps' own icons; with
 * [styleUnthemed], the apps the pack has no icon for are styled with its plate, mask and overlay.
 */
data class IconStyle(
    val shape: IconShape,
    val themed: ThemedIconMode,
    val sizePx: Int,
    val densityDpi: Int,
    val night: Boolean,
    val plateColor: Int,
    val themedBackground: Int,
    val themedForeground: Int,
    val maskFingerprint: Int = 0,
    val pack: IconPackStamp? = null,
    val styleUnthemed: Boolean = false,
) {
    /**
     * The name of the disk cache folder for icons rendered in this style: one folder per signature, so a change of
     * any setting renders into a new folder instead of overwriting the old one. Only what the pixels depend on is in
     * it: the themed colours only while themed icons are on (and whether they cover every app), the device's mask only
     * for the System shape, the icon pack's version (and whether it styles the apps it has no icon for) only while one
     * is chosen, so a style without a pack keeps the folder name it always had. Safe as a file name.
     */
    val signature: String
        get() = buildString {
            append(FORMAT)
            append('_').append(shape.name.lowercase())
            if (shape == IconShape.SYSTEM) append("_m").append(hex(maskFingerprint))
            append("_s").append(sizePx)
            append("_d").append(densityDpi)
            append(if (night) "_n" else "_l")
            append("_p").append(hex(plateColor))
            // Apps that support it keep the folder name themed icons always had; All apps adds its own mark.
            if (themed != ThemedIconMode.OFF) append("_t").append(hex(themedBackground)).append(hex(themedForeground))
            if (themed == ThemedIconMode.ALL) append("_all")
            if (pack != null) {
                append("_k").append(pack.token)
                if (styleUnthemed) append("_u")
            }
        }

    private fun hex(color: Int) = "%08x".format(color)

    companion object {
        /** Bumped whenever the rendering or the entry format changes, so old folders are never read. */
        const val FORMAT = "v2"
    }
}

/**
 * A checksum of an outline given as numbers ([points]: what `Path.approximate` gives, or plain x, y pairs), each
 * rounded to a hundredth so float noise never changes it: two masks of the same shape have the same fingerprint, two
 * different shapes (almost certainly) not.
 */
fun pathFingerprint(points: FloatArray): Int {
    val crc = CRC32()
    for (value in points) {
        val rounded = Math.round(value * 100.0)
        for (shift in 0 until 64 step 8) crc.update((rounded shr shift).toInt() and 0xFF)
    }
    return crc.value.toInt()
}

/**
 * What a cached icon was rendered from: the app's APK path and the time its package was last updated. A cache entry
 * is used only when both still match, so an updated app (a new APK path, or a new update time) is rendered again.
 */
data class IconStamp(val apkPath: String, val lastUpdateTime: Long)

/** What a disk cache entry's header says: the [stamp] the icon was rendered from, and the image's length in bytes. */
data class IconEntry(val stamp: IconStamp, val imageLength: Int)

/**
 * The header of a disk cache entry, before the image: a magic number, a version, the [IconStamp], then the image's
 * length, so an entry cut short (a power loss while it was written) is rejected instead of decoding half an icon.
 */
object IconEntryHeader {
    private const val MAGIC = 0x504C4943 // "PLIC"
    private const val VERSION = 2

    /** No icon image is ever this large; a length beyond it means the header is garbage. */
    const val MAX_IMAGE_BYTES = 8 * 1024 * 1024

    fun write(out: DataOutput, stamp: IconStamp, imageLength: Int) {
        require(imageLength in 1..MAX_IMAGE_BYTES) { "An icon image of $imageLength bytes" }
        out.writeInt(MAGIC)
        out.writeByte(VERSION)
        out.writeUTF(stamp.apkPath)
        out.writeLong(stamp.lastUpdateTime)
        out.writeInt(imageLength)
    }

    /** The header of an entry; null when the bytes aren't an entry of this version (truncated, foreign, older). */
    fun read(input: DataInput): IconEntry? = try {
        if (input.readInt() != MAGIC || input.readUnsignedByte() != VERSION) {
            null
        } else {
            val stamp = IconStamp(input.readUTF(), input.readLong())
            val length = input.readInt()
            if (length in 1..MAX_IMAGE_BYTES) IconEntry(stamp, length) else null
        }
    } catch (_: IOException) {
        null
    }

    /**
     * The image of an entry whose header [read] gave [entry]: exactly its length in bytes; null when the entry is
     * shorter (cut short while it was written).
     */
    fun readImage(input: DataInput, entry: IconEntry): ByteArray? = try {
        ByteArray(entry.imageLength).also { input.readFully(it) }
    } catch (_: IOException) {
        null
    }
}

/**
 * The file name of the disk entry for an app's icon, inside its package's folder: the activity name and the profile's
 * serial, with anything unsafe in a file name replaced, shortened, and made unique again with a checksum of the
 * original.
 */
fun iconEntryName(activityName: String, userSerial: Long): String {
    val original = "$activityName@$userSerial"
    val safe = original.map { if (it.isLetterOrDigit() && it.code < 128 || it == '.' || it == '-' || it == '@') it else '_' }
        .joinToString("")
        .takeLast(MAX_NAME)
    val crc = CRC32().apply { update(original.toByteArray(Charsets.UTF_8)) }.value
    return "$safe-${"%08x".format(crc)}.icon"
}

private const val MAX_NAME = 120

/**
 * Which signature folders to delete when [current] is the signature in use: every folder but [current] and the most
 * recently used other one (the previous style, kept so switching back is instant). [folders] are name to last-used
 * time.
 */
fun iconFoldersToPrune(folders: Map<String, Long>, current: String): List<String> {
    val previous = folders.filterKeys { it != current }.maxByOrNull { it.value }?.key
    return folders.keys.filter { it != current && it != previous }.sorted()
}

/**
 * The box of [pixels] (ARGB, [width] × [height], row by row) whose alpha is above [threshold]: left, top, right and
 * bottom, right and bottom exclusive. Null when nothing is that opaque.
 */
fun opaqueBounds(pixels: IntArray, width: Int, height: Int, threshold: Int = 8): IntArray? {
    var left = width
    var top = height
    var right = -1
    var bottom = -1
    for (y in 0 until height) {
        val row = y * width
        for (x in 0 until width) {
            if (pixels[row + x] ushr 24 > threshold) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                bottom = y
            }
        }
    }
    return if (right < 0) null else intArrayOf(left, top, right + 1, bottom + 1)
}

/**
 * Where a legacy drawable is drawn in a square [size] wide before its margins are trimmed: the whole square, or, for
 * a drawable whose intrinsic size ([width] × [height]) isn't square, the largest box of its own aspect, centred, so
 * it is never stretched. Returns left, top, right, bottom.
 */
fun legacyBounds(width: Int, height: Int, size: Int): IntArray {
    if (width <= 0 || height <= 0 || width == height) return intArrayOf(0, 0, size, size)
    val scale = size.toFloat() / max(width, height)
    val w = Math.round(width * scale).coerceIn(1, size)
    val h = Math.round(height * scale).coerceIn(1, size)
    val left = (size - w) / 2
    val top = (size - h) / 2
    return intArrayOf(left, top, left + w, top + h)
}

/**
 * Where a legacy icon's visible content goes on its plate: the content's box ([left], [top], [right], [bottom] in
 * pixels of a square [size] wide, its non-transparent pixels) scaled so its longer side is [fraction] of [size],
 * centred. Returns left, top, right, bottom; null when there is no visible content.
 */
fun legacyContentRect(left: Int, top: Int, right: Int, bottom: Int, size: Int, fraction: Float): FloatArray? {
    val width = right - left
    val height = bottom - top
    if (width <= 0 || height <= 0 || size <= 0) return null
    val scale = fraction * size / max(width, height)
    val w = width * scale
    val h = height * scale
    val x = (size - w) / 2f
    val y = (size - h) / 2f
    return floatArrayOf(x, y, x + w, y + h)
}
