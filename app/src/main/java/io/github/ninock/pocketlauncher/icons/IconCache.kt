package io.github.ninock.pocketlauncher.icons

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.AppKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Renders app icons off the main thread into a memory LRU. */
class IconCache(context: Context, private val catalog: AppCatalog) {
    private val densityDpi = context.resources.displayMetrics.densityDpi

    /** 56dp in pixels: the largest icon size used in Plan 1. */
    val sizePx: Int = (56 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val renderDispatcher = Dispatchers.Default.limitedParallelism(1)

    private val cache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt().coerceAtLeast(1),
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.asAndroidBitmap().byteCount / 1024).coerceAtLeast(1)
    }

    private val lock = Any()

    private val _evictions = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Package names whose icons were evicted; on-screen icons reload when theirs appears. */
    val evictions: SharedFlow<String> = _evictions.asSharedFlow()

    /** Bumped by evict so a render that raced an eviction is not cached. */
    private val generations = ConcurrentHashMap<String, Int>()

    /** Memory only; safe on the main thread. */
    fun cached(key: AppKey): ImageBitmap? = cache.get(key.flatten())

    /** Returns the icon, rendering it on the icon dispatcher if needed; null if the app is unknown. */
    suspend fun load(key: AppKey): ImageBitmap? {
        cached(key)?.let { return it }
        return withContext(renderDispatcher) {
            cached(key) ?: run {
                val generation = generations[key.packageName] ?: 0
                render(key)?.also {
                    synchronized(lock) {
                        if ((generations[key.packageName] ?: 0) == generation) cache.put(key.flatten(), it)
                    }
                }
            }
        }
    }

    suspend fun warm(keys: List<AppKey>) {
        for (key in keys) load(key)
    }

    fun evict(packageName: String) {
        synchronized(lock) {
            generations.merge(packageName, 1, Int::plus)
            val prefix = "$packageName/"
            cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
        }
        _evictions.tryEmit(packageName)
    }

    private fun render(key: AppKey): ImageBitmap? {
        val info = catalog.activityInfo(key) ?: return null
        return try {
            val drawable = info.getIcon(densityDpi)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

/** Shows the cached icon immediately when present, then loads it off the main thread. */
@Composable
fun rememberAppIcon(key: AppKey): ImageBitmap? {
    val cache = (LocalContext.current.applicationContext as PocketLauncherApp).graph.icons
    val icon by produceState(initialValue = cache.cached(key), key) {
        if (value == null) value = cache.load(key)
        cache.evictions.filter { it == key.packageName }.collect { value = cache.load(key) }
    }
    return icon
}
