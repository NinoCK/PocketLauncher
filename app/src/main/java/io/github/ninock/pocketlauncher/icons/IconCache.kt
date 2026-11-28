package io.github.ninock.pocketlauncher.icons

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.util.Log
import android.util.LruCache
import androidx.annotation.AnyThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.icons.IconShape
import io.github.ninock.pocketlauncher.core.icons.IconStamp
import io.github.ninock.pocketlauncher.core.icons.IconStyle
import io.github.ninock.pocketlauncher.core.icons.opaqueBounds
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.ThemeSettings
import io.github.ninock.pocketlauncher.ui.theme.colorSchemeFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.max

/** The icon settings the cache follows: the shape and themed icons, and the theme their colours come from. */
@Immutable
data class IconSettings(
    val shape: IconShape = Prefs.IconShape.default,
    val themed: Boolean = Prefs.ThemedIcons.default,
    val theme: ThemeSettings = ThemeSettings(),
)

/**
 * App, shortcut and widget icons (spec §5.6, §6.5), rendered off the main thread in the current [IconStyle] (the
 * settings' shape and themed icons, the largest icon size in use, the screen's density, the theme's darkness and
 * colours) by [IconRenderer], and kept in a memory LRU sized from the heap. App icons are also kept on disk
 * ([IconDiskCache]), checked against each app's APK path and last update time, so a cold start reads them back.
 *
 * Every member is safe to call from any thread: the LRU is synchronized, renders and disk access run on one icon
 * dispatcher, and [cached] only looks up memory. A style change (a setting, the theme, the density, a new size) drops
 * the memory cache and announces [ALL_PACKAGES], so icons on screen render again; a package change evicts that
 * package alone, in memory and on disk.
 */
class IconCache(
    context: Context,
    private val catalog: AppCatalog,
    private val scope: CoroutineScope,
    settings: Flow<IconSettings>,
) {
    private val app = context.applicationContext
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val userManager = app.getSystemService(UserManager::class.java)
    private val renderer = IconRenderer()
    private val disk = IconDiskCache(File(app.cacheDir, DISK_FOLDER))

    @OptIn(ExperimentalCoroutinesApi::class)
    private val renderDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val cache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt().coerceAtLeast(1),
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.asAndroidBitmap().byteCount / 1024).coerceAtLeast(1)
    }

    /** Previews of other shapes for the settings' shape picker; small, and dropped with the style. */
    private val samples = LruCache<String, ImageBitmap>(SAMPLES)

    private val lock = Any()

    private val _evictions = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Package names whose icons were evicted, or [ALL_PACKAGES]; on-screen icons reload when theirs appears. */
    val evictions: SharedFlow<String> = _evictions.asSharedFlow()

    /** Bumped by evict so a render that raced an eviction is not cached. */
    private val generations = ConcurrentHashMap<String, Int>()

    /** Bumped when the style changes. Guarded by [lock]. */
    private var styleGeneration = 0

    /** The work badge of each profile serial, at the current size; an empty bitmap means none. */
    private val badges = ConcurrentHashMap<Long, ImageBitmap>()

    /** Each app's [IconStamp], by package and APK path; dropped for a package when it changes. */
    private val stamps = ConcurrentHashMap<String, IconStamp>()

    @Volatile private var settingsNow: IconSettings? = null

    @Volatile private var wantedSizeDp: Float = BASE_DP

    private val _style = MutableStateFlow<IconStyle?>(null)

    /** The style icons are rendered in now; null until the icon settings have loaded. */
    val style: StateFlow<IconStyle?> = _style.asStateFlow()

    /** Side of every rendered icon in pixels: the largest icon size on screen (see [ensureSizeDp]). */
    val sizePx: Int get() = _style.value?.sizePx ?: basePx()

    init {
        scope.launch {
            settings
                .catch { e ->
                    Log.e(TAG, "Icon settings unreadable; using the defaults", e)
                    emit(IconSettings())
                }
                .collect {
                    settingsNow = it
                    refreshStyle()
                }
        }
    }

    @AnyThread
    fun cached(key: AppKey): ImageBitmap? = cache.get(key.flatten())

    @AnyThread
    fun cachedShortcut(packageName: String, shortcutId: String, userSerial: Long): ImageBitmap? =
        cache.get(shortcutKey(packageName, shortcutId, userSerial))

    /**
     * Returns the icon, from disk or rendered on the icon dispatcher if needed; null if the app is unknown. Before the
     * catalog's first scan, and before the icon settings have loaded, it waits for them, so an icon asked for at
     * startup is neither lost nor rendered in the wrong style.
     */
    suspend fun load(key: AppKey): ImageBitmap? {
        cached(key)?.let { return it }
        if (catalog.activityInfo(key) == null && !catalog.state.value.loaded) catalog.state.first { it.loaded }
        _style.first { it != null }
        return withContext(renderDispatcher) {
            cached(key) ?: renderAndCache(key.flatten(), key.packageName) { style -> renderApp(key, style) }
        }
    }

    /** The icon of a pinned or published shortcut; null when it can't be read (gone, or not the default home app). */
    suspend fun loadShortcut(packageName: String, shortcutId: String, userSerial: Long): ImageBitmap? {
        cachedShortcut(packageName, shortcutId, userSerial)?.let { return it }
        _style.first { it != null }
        return withContext(renderDispatcher) {
            cachedShortcut(packageName, shortcutId, userSerial)
                ?: renderAndCache(shortcutKey(packageName, shortcutId, userSerial), packageName) { style ->
                    renderShortcut(packageName, shortcutId, userSerial, style)
                }
        }
    }

    /**
     * The icon of a shortcut the menu already holds as [info] (so it isn't queried again), cached under the same
     * shortcut key as [loadShortcut]; drawn with `LauncherApps.getShortcutIconDrawable` on the icon dispatcher.
     */
    suspend fun loadShortcut(info: ShortcutInfo, userSerial: Long): ImageBitmap? {
        cachedShortcut(info.`package`, info.id, userSerial)?.let { return it }
        _style.first { it != null }
        return withContext(renderDispatcher) {
            cachedShortcut(info.`package`, info.id, userSerial)
                ?: renderAndCache(shortcutKey(info.`package`, info.id, userSerial), info.`package`) { style ->
                    launcherApps.getShortcutIconDrawable(info, style.densityDpi)?.let { renderer.render(it, style).asImageBitmap() }
                }
        }
    }

    /** The icon a widget provider shows in the picker when it has no preview, in the icon shape; memory only. */
    suspend fun loadWidgetIcon(info: AppWidgetProviderInfo): ImageBitmap? {
        val key = widgetKey(info)
        cache.get(key)?.let { return it }
        _style.first { it != null }
        return withContext(renderDispatcher) {
            cache.get(key) ?: renderAndCache(key, info.provider.packageName) { style ->
                info.loadIcon(app, style.densityDpi)?.let { renderer.render(it, style).asImageBitmap() }
            }
        }
    }

    /**
     * The platform's work badge for the profile [userSerial] at the icon size, to draw over an icon (never baked into
     * it, so the Work tab can show the same icon without it); null for the personal profile, or a profile without a
     * badge.
     */
    suspend fun workBadge(userSerial: Long): ImageBitmap? {
        _style.first { it != null }
        badges[userSerial]?.let { return it.takeIf { badge -> badge.width > 1 } }
        return withContext(renderDispatcher) {
            val badge = renderBadge(userSerial) ?: NO_BADGE
            badges[userSerial] = badge
            badge.takeIf { it.width > 1 }
        }
    }

    /**
     * [key]'s icon as it would look in [shape] (the rest of the current style kept), for the shape picker's preview;
     * kept in a small cache of its own.
     */
    suspend fun sample(key: AppKey, shape: IconShape): ImageBitmap? {
        val style = _style.first { it != null }!!.copy(shape = shape)
        val sampleKey = "${key.flatten()}|${style.signature}"
        samples.get(sampleKey)?.let { return it }
        return withContext(renderDispatcher) {
            samples.get(sampleKey) ?: try {
                catalog.activityInfo(key)?.let { renderer.render(it.getIcon(style.densityDpi), style).asImageBitmap() }
                    ?.also { samples.put(sampleKey, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't render a sample of ${key.packageName}", e)
                null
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
            samples.snapshot().keys.filter { it.startsWith(prefix) }.forEach { samples.remove(it) }
            stamps.keys.filter { it.startsWith(prefix) }.forEach { stamps.remove(it) }
        }
        scope.launch(renderDispatcher) { disk.evict(packageName) }
        _evictions.tryEmit(packageName)
    }

    /**
     * Renders icons at least [dp] wide from now on (never below 56dp). A change of size starts a new style: every
     * cached icon is dropped and [ALL_PACKAGES] announced, so on-screen icons re-render sharp at the new size.
     */
    @AnyThread
    fun ensureSizeDp(dp: Float) {
        wantedSizeDp = dp
        refreshStyle()
    }

    /**
     * Works the style out again from the settings and the current configuration (density, night mode, the
     * wallpaper's colours): call it when any of those may have changed. Nothing happens unless the pixels would differ.
     */
    @AnyThread
    fun refreshStyle() {
        val next = synchronized(lock) {
            // Worked out under the lock, so two refreshes racing (a new size, a new setting) can't apply out of order.
            val style = currentStyle() ?: return
            val now = _style.value
            if (now != null && now.signature == style.signature) {
                _style.value = style
                return
            }
            styleGeneration++
            cache.evictAll()
            samples.evictAll()
            badges.clear()
            _style.value = style
            style
        }
        scope.launch(renderDispatcher) { disk.use(next.signature) }
        _evictions.tryEmit(ALL_PACKAGES)
    }

    /** The style the settings and the configuration call for now; null until the settings have loaded. */
    private fun currentStyle(): IconStyle? {
        val settings = settingsNow ?: return null
        val resources = app.resources
        val metrics = resources.displayMetrics
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val dark = settings.theme.mode.isDark(systemDark)
        val scheme = colorSchemeFor(app, dark, settings.theme.dynamicColor)
        return IconStyle(
            shape = settings.shape,
            themed = settings.themed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
            sizePx = max(basePx(), ceil(wantedSizeDp * metrics.density).toInt()),
            densityDpi = metrics.densityDpi,
            night = dark,
            plateColor = scheme.surfaceContainerHighest.toArgb(),
            themedBackground = scheme.primaryContainer.toArgb(),
            themedForeground = scheme.onPrimaryContainer.toArgb(),
        )
    }

    /** 56dp at the current density: the drawer's icon size and the smallest size icons are rendered at. */
    private fun basePx(): Int = (BASE_DP * app.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private inline fun renderAndCache(cacheKey: String, packageName: String, render: (IconStyle) -> ImageBitmap?): ImageBitmap? {
        val (generation, styleGen, style) = synchronized(lock) { Triple(generations[packageName] ?: 0, styleGeneration, _style.value) }
        style ?: return null
        val bitmap = try {
            render(style)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't render an icon of $packageName", e)
            null
        } ?: return null
        synchronized(lock) {
            if ((generations[packageName] ?: 0) == generation && styleGeneration == styleGen) cache.put(cacheKey, bitmap)
        }
        return bitmap
    }

    @WorkerThread
    private fun renderApp(key: AppKey, style: IconStyle): ImageBitmap? {
        val info = catalog.activityInfo(key) ?: return null
        val stamp = stampOf(info.applicationInfo)
        if (stamp != null) {
            disk.read(style.signature, key.packageName, key.activityName, key.userSerial, stamp, style.sizePx)?.let { return it.asImageBitmap() }
        }
        val bitmap = renderer.render(info.getIcon(style.densityDpi), style)
        if (stamp != null) disk.write(style.signature, key.packageName, key.activityName, key.userSerial, stamp, bitmap)
        return bitmap.asImageBitmap()
    }

    /**
     * What [info]'s icon is rendered from: its APK path and its package's last update time (the APK's modified time
     * when the package can't be looked up from this profile). Null when there is no APK to check against (an archived
     * app); such icons aren't kept on disk.
     */
    @WorkerThread
    private fun stampOf(info: ApplicationInfo): IconStamp? {
        val apk = info.sourceDir ?: return null
        val memo = "${info.packageName}/$apk"
        stamps[memo]?.let { return it }
        val updated = try {
            lastUpdateTime(info.packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            File(apk).lastModified().takeIf { it > 0L }
        } catch (e: RuntimeException) {
            Log.w(TAG, "No update time for ${info.packageName}", e)
            null
        } ?: return null
        return IconStamp(apk, updated).also { stamps[memo] = it }
    }

    private fun lastUpdateTime(packageName: String): Long {
        val pm = app.packageManager
        // Matches the package when it is installed in another profile only (the APK is shared).
        val flags = PackageManager.MATCH_UNINSTALLED_PACKAGES
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong())).lastUpdateTime
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags).lastUpdateTime
        }
    }

    @WorkerThread
    private fun renderShortcut(packageName: String, shortcutId: String, userSerial: Long, style: IconStyle): ImageBitmap? {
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
        val drawable = launcherApps.getShortcutIconDrawable(info, style.densityDpi) ?: return null
        return renderer.render(drawable, style).asImageBitmap()
    }

    /**
     * The platform's badge for [userSerial]'s profile, alone on a transparent square at the icon size (the platform
     * draws it in the bottom corner, as on its own launcher's icons); null when the profile has none.
     */
    @WorkerThread
    private fun renderBadge(userSerial: Long): ImageBitmap? = try {
        val user = userManager.getUserForSerialNumber(userSerial)
        if (user == null || user == Process.myUserHandle()) {
            null
        } else {
            val size = sizePx
            val blank: Drawable = createBitmap(size, size).toDrawable(app.resources)
            val badged = app.packageManager.getUserBadgedIcon(blank, user)
            val out = createBitmap(size, size)
            badged.setBounds(0, 0, size, size)
            badged.draw(Canvas(out))
            val pixels = IntArray(size * size)
            out.getPixels(pixels, 0, size, 0, 0, size, size)
            if (opaqueBounds(pixels, size, size) == null) null else out.asImageBitmap()
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "No work badge for profile $userSerial", e)
        null
    }

    private fun shortcutKey(packageName: String, shortcutId: String, userSerial: Long) =
        "$packageName/shortcut:$shortcutId#$userSerial"

    private fun widgetKey(info: AppWidgetProviderInfo): String {
        val serial = try {
            userManager.getSerialNumberForUser(info.profile)
        } catch (_: RuntimeException) {
            -1L
        }
        return "${info.provider.packageName}/widget:${info.provider.className}#$serial"
    }

    companion object {
        /** Sent on [evictions] when every icon was dropped. */
        const val ALL_PACKAGES = "*"

        const val BASE_DP = 56f

        private const val TAG = "IconCache"

        /** The disk cache's folder in the app's cache directory. */
        const val DISK_FOLDER = "icons"

        private const val SAMPLES = 24

        /** Stands for "this profile has no badge" in [badges]. */
        private val NO_BADGE = createBitmap(1, 1).asImageBitmap()
    }
}

private val Context.icons: IconCache get() = (applicationContext as PocketLauncherApp).graph.icons

/**
 * Shows the cached icon immediately when present, then loads (or confirms) it off the main thread, and reloads it
 * whenever its package's icons are evicted.
 */
@Composable
fun rememberAppIcon(key: AppKey): ImageBitmap? {
    val cache = LocalContext.current.icons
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
    val cache = LocalContext.current.icons
    val icon by produceState(initialValue = cache.cachedShortcut(info.`package`, info.id, userSerial), info.`package`, info.id, userSerial) {
        value = cache.loadShortcut(info, userSerial)
    }
    return icon
}

/** Like [rememberAppIcon], for a shortcut placed on home. */
@Composable
fun rememberShortcutIcon(packageName: String, shortcutId: String, userSerial: Long): ImageBitmap? {
    val cache = LocalContext.current.icons
    val icon by produceState(initialValue = cache.cachedShortcut(packageName, shortcutId, userSerial), packageName, shortcutId, userSerial) {
        cache.evictions
            .onSubscription { value = cache.loadShortcut(packageName, shortcutId, userSerial) }
            .filter { it == packageName || it == IconCache.ALL_PACKAGES }
            .collect { value = cache.loadShortcut(packageName, shortcutId, userSerial) }
    }
    return icon
}

/** A widget provider's icon in the icon shape, for a picker card without a preview. */
@Composable
fun rememberWidgetIcon(info: AppWidgetProviderInfo): ImageBitmap? {
    val cache = LocalContext.current.icons
    val icon by produceState<ImageBitmap?>(initialValue = null, info) {
        cache.evictions
            .onSubscription { value = cache.loadWidgetIcon(info) }
            .filter { it == info.provider.packageName || it == IconCache.ALL_PACKAGES }
            .collect { value = cache.loadWidgetIcon(info) }
    }
    return icon
}

/** The work badge to draw over the icon of an app in profile [userSerial]; null for the personal profile. */
@Composable
fun rememberWorkBadge(userSerial: Long): ImageBitmap? {
    val cache = LocalContext.current.icons
    val badge by produceState<ImageBitmap?>(initialValue = null, userSerial) {
        cache.evictions
            .onSubscription { value = cache.workBadge(userSerial) }
            .filter { it == IconCache.ALL_PACKAGES }
            .collect { value = cache.workBadge(userSerial) }
    }
    return badge
}

/** [key]'s icon as it would look in [shape], for the shape picker; follows the theme and size like other icons. */
@Composable
fun rememberShapeSample(key: AppKey?, shape: IconShape): ImageBitmap? {
    val cache = LocalContext.current.icons
    val sample by produceState<ImageBitmap?>(initialValue = null, key, shape) {
        if (key == null) return@produceState
        cache.evictions
            .onSubscription { value = cache.sample(key, shape) }
            .filter { it == key.packageName || it == IconCache.ALL_PACKAGES }
            .collect { value = cache.sample(key, shape) }
    }
    return sample
}
