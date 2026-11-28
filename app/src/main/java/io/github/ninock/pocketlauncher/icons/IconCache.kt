package io.github.ninock.pocketlauncher.icons

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.UserManager
import android.util.LruCache
import androidx.annotation.AnyThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.createBitmap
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.max

/**
 * Renders app and shortcut icons off the main thread into a memory LRU. Every member is safe to call from any
 * thread: the LRU is synchronized, renders run on one background dispatcher, and [cached] only looks up memory.
 */
class IconCache(context: Context, private val catalog: AppCatalog) {
    private val density = context.resources.displayMetrics.density
    private val densityDpi = context.resources.displayMetrics.densityDpi
    private val launcherApps = context.applicationContext.getSystemService(LauncherApps::class.java)
    private val userManager = context.applicationContext.getSystemService(UserManager::class.java)

    /** 56dp: the drawer's icon size and the smallest size icons are rendered at. */
    private val basePx = (BASE_DP * density).toInt().coerceAtLeast(1)

    /** Side of every rendered icon in pixels: the largest icon size on screen (see [ensureSizeDp]). */
    @Volatile
    var sizePx: Int = basePx
        private set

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

    /** Package names whose icons were evicted, or [ALL_PACKAGES]; on-screen icons reload when theirs appears. */
    val evictions: SharedFlow<String> = _evictions.asSharedFlow()

    /** Bumped by evict so a render that raced an eviction is not cached. */
    private val generations = ConcurrentHashMap<String, Int>()

    /** Bumped when the render size changes. Guarded by [lock]. */
    private var sizeGeneration = 0

    @AnyThread
    fun cached(key: AppKey): ImageBitmap? = cache.get(key.flatten())

    @AnyThread
    fun cachedShortcut(packageName: String, shortcutId: String, userSerial: Long): ImageBitmap? =
        cache.get(shortcutKey(packageName, shortcutId, userSerial))

    /**
     * Returns the icon, rendering it on the icon dispatcher if needed; null if the app is unknown. Before the catalog's
     * first scan it waits for that scan, so an icon asked for at startup is not lost.
     */
    suspend fun load(key: AppKey): ImageBitmap? {
        cached(key)?.let { return it }
        if (catalog.activityInfo(key) == null && !catalog.state.value.loaded) catalog.state.first { it.loaded }
        return withContext(renderDispatcher) {
            cached(key) ?: renderAndCache(key.flatten(), key.packageName) { size -> renderApp(key, size) }
        }
    }

    /** The icon of a pinned or published shortcut; null when it can't be read (gone, or not the default home app). */
    suspend fun loadShortcut(packageName: String, shortcutId: String, userSerial: Long): ImageBitmap? {
        cachedShortcut(packageName, shortcutId, userSerial)?.let { return it }
        return withContext(renderDispatcher) {
            cachedShortcut(packageName, shortcutId, userSerial)
                ?: renderAndCache(shortcutKey(packageName, shortcutId, userSerial), packageName) { size ->
                    renderShortcut(packageName, shortcutId, userSerial, size)
                }
        }
    }

    /**
     * The icon of a shortcut the menu already holds as [info] (so it isn't queried again), cached under the same
     * shortcut key as [loadShortcut]; drawn with `LauncherApps.getShortcutIconDrawable` on the icon dispatcher.
     */
    suspend fun loadShortcut(info: ShortcutInfo, userSerial: Long): ImageBitmap? {
        cachedShortcut(info.`package`, info.id, userSerial)?.let { return it }
        return withContext(renderDispatcher) {
            cachedShortcut(info.`package`, info.id, userSerial)
                ?: renderAndCache(shortcutKey(info.`package`, info.id, userSerial), info.`package`) { size ->
                    launcherApps.getShortcutIconDrawable(info, densityDpi)?.let { draw(it, size) }
                }
        }
    }

    suspend fun warm(keys: List<AppKey>) {
        for (key in keys) load(key)
    }

    @AnyThread
    fun evict(packageName: String) {
        synchronized(lock) {
            generations.merge(packageName, 1, Int::plus)
            val prefix = "$packageName/"
            cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
        }
        _evictions.tryEmit(packageName)
    }

    /**
     * Renders icons at least [dp] wide from now on (never below 56dp). A change drops every cached icon and announces
     * [ALL_PACKAGES], so on-screen icons re-render sharp at the new size.
     */
    @AnyThread
    fun ensureSizeDp(dp: Float) {
        val px = max(basePx, ceil(dp * density).toInt())
        synchronized(lock) {
            if (px == sizePx) return
            sizePx = px
            sizeGeneration++
            cache.evictAll()
        }
        _evictions.tryEmit(ALL_PACKAGES)
    }

    private inline fun renderAndCache(cacheKey: String, packageName: String, render: (Int) -> ImageBitmap?): ImageBitmap? {
        val (generation, sizeGen, size) = synchronized(lock) { Triple(generations[packageName] ?: 0, sizeGeneration, sizePx) }
        val bitmap = try {
            render(size)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        synchronized(lock) {
            if ((generations[packageName] ?: 0) == generation && sizeGeneration == sizeGen) cache.put(cacheKey, bitmap)
        }
        return bitmap
    }

    private fun renderApp(key: AppKey, size: Int): ImageBitmap? {
        val info = catalog.activityInfo(key) ?: return null
        return draw(info.getIcon(densityDpi), size)
    }

    private fun renderShortcut(packageName: String, shortcutId: String, userSerial: Long, size: Int): ImageBitmap? {
        val user = userManager.getUserForSerialNumber(userSerial) ?: return null
        val query = LauncherApps.ShortcutQuery()
            .setPackage(packageName)
            .setShortcutIds(listOf(shortcutId))
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST,
            )
        val info = launcherApps.getShortcuts(query, user)?.firstOrNull() ?: return null
        val drawable = launcherApps.getShortcutIconDrawable(info, densityDpi) ?: return null
        return draw(drawable, size)
    }

    private fun draw(drawable: Drawable, size: Int): ImageBitmap {
        val bitmap = createBitmap(size, size)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(Canvas(bitmap))
        return bitmap.asImageBitmap()
    }

    private fun shortcutKey(packageName: String, shortcutId: String, userSerial: Long) =
        "$packageName/shortcut:$shortcutId#$userSerial"

    companion object {
        /** Sent on [evictions] when every icon was dropped. */
        const val ALL_PACKAGES = "*"

        const val BASE_DP = 56f
    }
}

/**
 * Shows the cached icon immediately when present, then loads (or confirms) it off the main thread, and reloads it
 * whenever its package's icons are evicted.
 */
@Composable
fun rememberAppIcon(key: AppKey): ImageBitmap? {
    val cache = (LocalContext.current.applicationContext as PocketLauncherApp).graph.icons
    val icon by produceState(initialValue = cache.cached(key), key) {
        // Subscribed before the first load, so an eviction that races it is still seen.
        cache.evictions
            .onSubscription { value = cache.load(key) }
            .filter { it == key.packageName || it == IconCache.ALL_PACKAGES }
            .collect { value = cache.load(key) }
    }
    return icon
}

/** Like [rememberAppIcon], for a shortcut a menu lists, rendered from the [ShortcutInfo] it already has. */
@Composable
fun rememberShortcutIcon(info: ShortcutInfo, userSerial: Long): ImageBitmap? {
    val cache = (LocalContext.current.applicationContext as PocketLauncherApp).graph.icons
    val icon by produceState(initialValue = cache.cachedShortcut(info.`package`, info.id, userSerial), info.`package`, info.id, userSerial) {
        value = cache.loadShortcut(info, userSerial)
    }
    return icon
}

/** Like [rememberAppIcon], for a shortcut placed on home. */
@Composable
fun rememberShortcutIcon(packageName: String, shortcutId: String, userSerial: Long): ImageBitmap? {
    val cache = (LocalContext.current.applicationContext as PocketLauncherApp).graph.icons
    val icon by produceState(initialValue = cache.cachedShortcut(packageName, shortcutId, userSerial), packageName, shortcutId, userSerial) {
        cache.evictions
            .onSubscription { value = cache.loadShortcut(packageName, shortcutId, userSerial) }
            .filter { it == packageName || it == IconCache.ALL_PACKAGES }
            .collect { value = cache.loadShortcut(packageName, shortcutId, userSerial) }
    }
    return icon
}
