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
 * Everything a rendered icon's pixels depend on, besides the app itself: the shape, themed icons (Android 13+), the
 * size in pixels and the screen density it was rendered for, whether the theme is dark, and the theme colours used
 * (the plate behind legacy icons; the background and tint of themed ones). Colours are ARGB.
 */
data class IconStyle(
    val shape: IconShape,
    val themed: Boolean,
    val sizePx: Int,
    val densityDpi: Int,
    val night: Boolean,
    val plateColor: Int,
    val themedBackground: Int,
    val themedForeground: Int,
) {
    /**
     * The name of the disk cache folder for icons rendered in this style: one folder per signature, so a change of
     * any setting renders into a new folder instead of overwriting the old one. Only what the pixels depend on is in
     * it: the themed colours only while themed icons are on. Safe as a file name.
     */
    val signature: String
        get() = buildString {
            append(FORMAT)
            append('_').append(shape.name.lowercase())
            append("_s").append(sizePx)
            append("_d").append(densityDpi)
            append(if (night) "_n" else "_l")
            append("_p").append(hex(plateColor))
            if (themed) append("_t").append(hex(themedBackground)).append(hex(themedForeground))
        }

    private fun hex(color: Int) = "%08x".format(color)

    companion object {
        /** Bumped whenever the rendering or the entry format changes, so old folders are never read. */
        const val FORMAT = "v1"
    }
}

/**
 * What a cached icon was rendered from: the app's APK path and the time its package was last updated. A cache entry
 * is used only when both still match, so an updated app (a new APK path, or a new update time) is rendered again.
 */
data class IconStamp(val apkPath: String, val lastUpdateTime: Long)

/** The header of a disk cache entry, before the image: a magic number, a version, then the [IconStamp]. */
object IconEntryHeader {
    private const val MAGIC = 0x504C4943 // "PLIC"
    private const val VERSION = 1

    fun write(out: DataOutput, stamp: IconStamp) {
        out.writeInt(MAGIC)
        out.writeByte(VERSION)
        out.writeUTF(stamp.apkPath)
        out.writeLong(stamp.lastUpdateTime)
    }

    /** The stamp of an entry; null when the bytes aren't an entry of this version (truncated, foreign, older). */
    fun read(input: DataInput): IconStamp? = try {
        if (input.readInt() != MAGIC || input.readUnsignedByte() != VERSION) {
            null
        } else {
            IconStamp(input.readUTF(), input.readLong())
        }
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
