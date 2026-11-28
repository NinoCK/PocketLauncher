package io.github.ninock.pocketlauncher.news

import android.content.Context
import android.graphics.ImageDecoder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import android.util.LruCache
import androidx.annotation.WorkerThread
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The News tab's thumbnails (spec §6.9): PocketNews serves each through `openFile` on `thumbnails/<id>` (it fetches the
 * image itself; the launcher has no network). A thumbnail made earlier comes back as a file; otherwise `openFile`
 * returns at once with a pipe PocketNews fills when the image is ready, so reading can take a while. Each read runs on
 * a background dispatcher (four at a time, as PocketNews makes at most four at once) with a deadline, polled, so a
 * stalled pipe never holds a thread for long; the bytes are decoded at the size they are shown, and kept in a memory
 * cache. A thumbnail that fails (`FileNotFoundException` from `openFile` for a known-missing or recently failed id, an
 * `IOException` while reading the pipe, the deadline) shows no image, and isn't asked for again for a while.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Thumbnails(context: Context) {
    private val app = context.applicationContext
    private val decoding = Dispatchers.IO.limitedParallelism(PARALLEL)

    private val cache = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    /** Ids whose thumbnail failed, with when: not asked for again until [RETRY_AFTER_MS] has passed. */
    private val failed = ConcurrentHashMap<String, Long>()

    /**
     * Whether thumbnails may be read now: only while the News tab is connected (shown, and home's window started).
     * [close] also ends every read in flight within a poll slice, and [generation] tells a load that started before a
     * close from one after the next [open].
     */
    @Volatile
    private var reading = false

    @Volatile
    private var generation = 0

    /** The News tab connected: thumbnails may be read. */
    fun open() {
        generation++
        reading = true
    }

    /** The News tab disconnected (hidden, or home's window stopped): no new read starts, and those in flight stop. */
    fun close() {
        reading = false
        generation++
    }

    private fun key(packageName: String, articleId: String) = "$packageName/$articleId"

    /** The thumbnail of [articleId] when it is in memory already. */
    fun cached(packageName: String, articleId: String): ImageBitmap? = cache[key(packageName, articleId)]

    /**
     * The thumbnail of [articleId] from the PocketNews build [packageName], decoded so its shorter side is about
     * [sidePx]; null when it has none, or it couldn't be had in time.
     */
    suspend fun load(packageName: String, articleId: String, sidePx: Int): ImageBitmap? {
        val key = key(packageName, articleId)
        cache[key]?.let { return it }
        if (!reading) return null
        val started = generation
        failed[key]?.let { at -> if (SystemClock.elapsedRealtime() - at < RETRY_AFTER_MS) return null else failed.remove(key) }
        return withContext(decoding) {
            cache[key]?.let { return@withContext it }
            val job = coroutineContext.job
            val given = { !job.isActive || !reading || generation != started }
            val bitmap = try {
                fetch(packageName, articleId, sidePx, given)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // FileNotFoundException (known missing, or failed lately on PocketNews's side), an IOException while
                // reading the pipe, a provider that went away: no image.
                Log.d(TAG, "No thumbnail for $articleId: ${e.message}")
                null
            }
            if (bitmap != null) {
                cache.put(key, bitmap)
            } else if (!given()) {
                // A load given up because the panel hid (or home stopped) isn't a failure: it is asked for again next time.
                failed[key] = SystemClock.elapsedRealtime()
            }
            bitmap
        }
    }

    @WorkerThread
    private fun fetch(packageName: String, articleId: String, sidePx: Int, cancelled: () -> Boolean): ImageBitmap? {
        if (cancelled()) return null
        val uri = PocketNews.thumbnailUri(packageName, articleId)
        // The descriptor outlives the (unstable) client, which is released at once.
        val pfd = PocketNews.withClient(app, packageName) { it.openFile(uri, "r") } ?: return null
        val bytes = pfd.use { readWithDeadline(it, SystemClock.uptimeMillis() + READ_DEADLINE_MS, cancelled) } ?: return null
        if (bytes.isEmpty()) return null
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val shorter = min(info.size.width, info.size.height)
            if (shorter > sidePx && sidePx > 0) {
                val scale = sidePx.toFloat() / shorter
                decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
            }
        }
        return bitmap.asImageBitmap()
    }

    /**
     * Reads [pfd] to its end, waiting at most until [deadline] (uptime ms) for each chunk, and at most [MAX_BYTES];
     * null when the deadline passed, it was too big, or the load was [cancelled] (checked between polls of at most
     * [POLL_SLICE_MS]). A pipe its writer closed with an error throws an [IOException] (`checkError`), as PocketNews
     * does when an image can't be made.
     */
    @WorkerThread
    private fun readWithDeadline(pfd: ParcelFileDescriptor, deadline: Long, cancelled: () -> Boolean): ByteArray? {
        val fd = pfd.fileDescriptor
        val input = FileInputStream(fd)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(CHUNK)
        while (true) {
            if (cancelled()) return null
            val left = deadline - SystemClock.uptimeMillis()
            if (left <= 0) return null
            val poll = StructPollfd().apply {
                this.fd = fd
                events = OsConstants.POLLIN.toShort()
            }
            val ready = try {
                Os.poll(arrayOf(poll), left.coerceAtMost(POLL_SLICE_MS).toInt())
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EINTR) continue
                throw IOException("poll failed", e)
            }
            // Nothing yet: look again (the deadline and a cancel are checked at the top).
            if (ready == 0) continue
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) return null
        }
        pfd.checkError()
        return out.toByteArray()
    }

    private companion object {
        const val TAG = "Thumbnails"
        const val PARALLEL = 4
        const val CACHE_BYTES = 16 * 1024 * 1024
        const val CHUNK = 16 * 1024

        /** A thumbnail is at most 512 × 256 WebP: a few tens of kilobytes. Anything far bigger isn't one. */
        const val MAX_BYTES = 2 * 1024 * 1024

        /** PocketNews gives each image up to 30 s; a little more, then the row shows no image. */
        const val READ_DEADLINE_MS = 35_000L

        /** The longest one wait for a pipe's next bytes, so a load cancelled meanwhile stops soon. */
        const val POLL_SLICE_MS = 250L

        /** How long a failed thumbnail isn't asked for again (PocketNews remembers its own failures for 15 minutes). */
        const val RETRY_AFTER_MS = 5 * 60_000L
    }
}
