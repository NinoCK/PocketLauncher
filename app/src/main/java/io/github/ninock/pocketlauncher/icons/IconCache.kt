package io.github.ninock.pocketlauncher.icons

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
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
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.icons.IconRef
import io.github.ninock.pocketlauncher.core.icons.IconShape
import io.github.ninock.pocketlauncher.core.icons.IconStamp
import io.github.ninock.pocketlauncher.core.icons.IconStyle
import io.github.ninock.pocketlauncher.core.icons.ThemedIconMode
import io.github.ninock.pocketlauncher.core.icons.customIconChanges
import io.github.ninock.pocketlauncher.core.icons.customIconFor
import io.github.ninock.pocketlauncher.core.icons.customIconStamp
import io.github.ninock.pocketlauncher.core.icons.opaqueBounds
import io.github.ninock.pocketlauncher.core.icons.packagesUsingPack
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.ThemeSettings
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

/**
 * The icon settings the cache follows: the shape, which apps themed icons cover, and the theme their colours come
 * from; L4: the icon pack apps are drawn from ([pack], null for System icons) and the apps' custom icons
 * ([customIcons], flattened `AppKey` → core `IconRef.encode`).
 */
@Immutable
data class IconSettings(
    val shape: IconShape = Prefs.IconShape.default,
    val themed: ThemedIconMode = Prefs.ThemedIcons.default,
    val theme: ThemeSettings = ThemeSettings(),
    val pack: ChosenIconPack? = null,
    val customIcons: Map<String, String> = emptyMap(),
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
 *
 * L4, icon packs ([IconPacks]): the chosen pack's version is part of the style, so a pack chosen, updated or removed
 * renders into a folder of its own. A custom icon is stored on disk against the pack's version and the drawable in
 * place of the app's APK; setting or resetting one evicts that app's package alone, and a pack's update or removal
 * evicts the packages whose custom icons it draws. Folders' and shortcuts' custom icons ([loadCustom]) and the
 * picker's previews ([loadPackPreview]) are kept in memory only, the previews in a small cache of their own, rendered
 * on a dispatcher of their own so the picker never holds back home's icons.
 */
class IconCache(
    context: Context,
    private val catalog: AppCatalog,
    private val scope: CoroutineScope,
    settings: Flow<IconSettings>,
    private val packs: IconPacks = IconPacks(context),
    diskRoot: () -> File = { File(context.applicationContext.cacheDir, DISK_FOLDER) },
) {
    private val app = context.applicationContext
    private val launcherApps = app.getSystemService(LauncherApps::class.java)
    private val userManager = app.getSystemService(UserManager::class.java)
    private val renderer = IconRenderer()
    private val resolver = IconStyleResolver(app)
    private val stamps = IconStamps(app)

    /** Made, and its folder looked up (a disk access), on the icon dispatcher only, which is the only user. */
    private val disk by lazy { IconDiskCache(diskRoot()) }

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

    /** L4: the icon picker's previews of a pack's icons, at most [PREVIEW_KB]; dropped with the style or the pack. */
    private val previews = object : LruCache<String, ImageBitmap>(PREVIEW_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.asAndroidBitmap().byteCount / 1024).coerceAtLeast(1)
    }

    /** The previews' own renderer and dispatcher (a renderer serves one thread). */
    private val previewRenderer = IconRenderer()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val previewDispatcher = Dispatchers.IO.limitedParallelism(1)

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

    @Volatile private var settingsNow: IconSettings? = null

    @Volatile private var wantedSizeDp: Float = BASE_DP

    private val _style = MutableStateFlow<IconStyle?>(null)

    /** The style icons are rendered in now; null until the icon settings have loaded. */
    val style: StateFlow<IconStyle?> = _style.asStateFlow()

    /** Side of every rendered icon in pixels: the largest icon size on screen (see [ensureSizeDp]). */
    val sizePx: Int get() = _style.value?.sizePx ?: resolver.basePx()

    init {
        scope.launch {
            settings
                .catch { e ->
                    Log.e(TAG, "Icon settings unreadable; using the defaults", e)
                    emit(IconSettings())
                }
                .collect {
                    val before = settingsNow?.customIcons
                    settingsNow = it
                    refreshStyle()
                    // L4: an app's custom icon set, changed or reset: that app's package is drawn again, nothing else.
                    if (before != null) customIconChanges(before, it.customIcons).forEach(::evict)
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
        _style.first { it != null }
        // The key needs the profile's serial, a binder call: worked out on the icon dispatcher, never on the caller's.
        return withContext(renderDispatcher) {
            val key = widgetKey(info)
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

    /** L4: a folder's or a shortcut's custom icon, if it is in memory. */
    @AnyThread
    fun cachedCustom(icon: IconRef): ImageBitmap? = cache.get(customKey(icon))

    /**
     * L4: a folder's or a shortcut's custom icon, the pack's drawable as the pack drew it, rendered on the icon
     * dispatcher if needed (memory only); null when its pack isn't installed or has no such drawable.
     */
    suspend fun loadCustom(icon: IconRef): ImageBitmap? {
        cachedCustom(icon)?.let { return it }
        _style.first { it != null }
        return withContext(renderDispatcher) {
            cachedCustom(icon) ?: renderAndCache(customKey(icon), icon.pack) { style ->
                packs.stampOf(icon.pack)
                    ?.let { pack -> packs.drawable(pack, icon.drawable, style.densityDpi) }
                    ?.let { renderer.renderPackIcon(it, style).asImageBitmap() }
            }
        }
    }

    /** L4: loads [icons] (the custom icons of the folders and shortcuts home shows first) before home shows. */
    suspend fun warmCustom(icons: List<IconRef>) {
        for (icon in icons) loadCustom(icon)
    }

    /**
     * L4: the icon picker's preview of the drawable [drawable] of the pack [pack], [PREVIEW_DP] wide, as it would be
     * drawn; kept in a small cache of its own and rendered on the previews' own dispatcher. Null when the pack has no
     * such drawable.
     */
    suspend fun loadPackPreview(pack: String, drawable: String): ImageBitmap? {
        val key = "$pack/preview:$drawable"
        previews.get(key)?.let { return it }
        val style = _style.first { it != null }!!
        return withContext(previewDispatcher) {
            previews.get(key) ?: try {
                val generation = synchronized(lock) { generations[pack] ?: 0 }
                val stamp = packs.stampOf(pack) ?: return@withContext null
                val size = (PREVIEW_DP * app.resources.displayMetrics.density).toInt().coerceAtLeast(1)
                packs.drawable(stamp, drawable, style.densityDpi)
                    ?.let { previewRenderer.renderPackIcon(it, style.copy(sizePx = size)).asImageBitmap() }
                    ?.also { synchronized(lock) { if ((generations[pack] ?: 0) == generation) previews.put(key, it) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't render $drawable of $pack", e)
                null
            }
        }
    }

    /** L4: an installed package's own icon (an icon pack's, for its row in settings and its chip in the picker). */
    suspend fun loadPackageIcon(packageName: String): ImageBitmap? {
        val key = "$packageName/package"
        cache.get(key)?.let { return it }
        _style.first { it != null }
        return withContext(renderDispatcher) {
            cache.get(key) ?: renderAndCache(key, packageName) { style ->
                renderer.render(app.packageManager.getApplicationIcon(packageName), style).asImageBitmap()
            }
        }
    }

    /**
     * Evicts [packageName]'s icons, in memory and on disk: its app was installed, updated, changed or removed. L4: when
     * it is an icon pack, what was read of it is forgotten too, and the apps whose custom icons it draws are drawn
     * again.
     */
    @AnyThread
    fun evict(packageName: String) {
        packs.forget(packageName)
        evictPackage(packageName)
        packagesUsingPack(settingsNow?.customIcons.orEmpty(), packageName).forEach { if (it != packageName) evictPackage(it) }
    }

    private fun evictPackage(packageName: String) {
        synchronized(lock) {
            generations.merge(packageName, 1, Int::plus)
            val prefix = "$packageName/"
            cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
            samples.snapshot().keys.filter { it.startsWith(prefix) }.forEach { samples.remove(it) }
            previews.snapshot().keys.filter { it.startsWith(prefix) }.forEach { previews.remove(it) }
            stamps.forget(packageName)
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
            val style = resolver.resolve(settingsNow ?: return, wantedSizeDp)
            val now = _style.value
            if (now != null && now.signature == style.signature) {
                _style.value = style
                return
            }
            styleGeneration++
            cache.evictAll()
            samples.evictAll()
            previews.evictAll()
            badges.clear()
            _style.value = style
            style
        }
        scope.launch(renderDispatcher) { disk.use(next.signature) }
        _evictions.tryEmit(ALL_PACKAGES)
    }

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
        // L15: a private-space app's icon is kept in memory only, never on disk (nothing about it is stored).
        val private = key.userSerial == catalog.state.value.privateSpace?.userSerial
        // L4: the app's custom icon, while its pack is installed and has it; otherwise the app's icon as usual.
        customIconFor(settingsNow?.customIcons.orEmpty(), key)?.let { icon ->
            val pack = packs.stampOf(icon.pack) ?: return@let
            renderStored(key, style, customIconStamp(pack, icon.drawable).takeUnless { private }) {
                packs.drawable(pack, icon.drawable, style.densityDpi)?.let { renderer.renderPackIcon(it, style) }
            }?.let { return it }
        }
        return renderStored(key, style, stamps.of(info.applicationInfo).takeUnless { private }) { renderOwn(key, info, style) }
    }

    /**
     * [key]'s icon rendered from [stamp], read from disk, else drawn by [render] and stored (with a [stamp]; null keeps
     * it in memory only); null when [render] draws nothing.
     */
    @WorkerThread
    private inline fun renderStored(key: AppKey, style: IconStyle, stamp: IconStamp?, render: () -> Bitmap?): ImageBitmap? {
        if (stamp != null) {
            disk.read(style.signature, key.packageName, key.activityName, key.userSerial, stamp, style.sizePx)?.let { return it.asImageBitmap() }
        }
        val bitmap = render() ?: return null
        // Stored after the renders already waiting (same one thread, so the disk cache is never used concurrently):
        // the PNG encode and the sync to disk never hold back the icons the screen is waiting for.
        if (stamp != null) scope.launch(renderDispatcher) { disk.write(style.signature, key.packageName, key.activityName, key.userSerial, stamp, bitmap) }
        return bitmap.asImageBitmap()
    }

    /**
     * The app's icon in [style]. L4, with an icon pack: the pack's icon for its activity; else, when the pack styles the
     * apps it has no icon for and that is on, the app's own icon on the pack's plate; otherwise the app's own icon.
     */
    @WorkerThread
    private fun renderOwn(key: AppKey, info: LauncherActivityInfo, style: IconStyle): Bitmap {
        val pack = style.pack ?: return renderer.render(info.getIcon(style.densityDpi), style)
        val index = packs.index(pack)
        index.drawableFor(key.packageName, key.activityName)
            ?.let { packs.drawable(pack, it, style.densityDpi) }
            ?.let { return renderer.renderPackIcon(it, style) }
        val own = info.getIcon(style.densityDpi)
        val parts = if (style.styleUnthemed) index.styleFor(key.packageName, key.activityName) else null
        parts ?: return renderer.render(own, style)
        val part = { name: String? -> name?.let { packs.drawable(pack, it, style.densityDpi) } }
        return renderer.renderStyled(own, part(parts.back), part(parts.mask), part(parts.upon), parts.scale, style)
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

    /** Under its pack's package, so the pack's eviction drops it. */
    private fun customKey(icon: IconRef) = "${icon.pack}/custom:${icon.drawable}"

    @WorkerThread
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

        /** L4: how wide the icon picker's previews are drawn, and how much memory they may take (in KB). */
        const val PREVIEW_DP = 48f
        private const val PREVIEW_KB = 6 * 1024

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

/** L4: a folder's or a shortcut's custom icon as it shows: still loading, unavailable (its pack is gone), or ready. */
@Immutable
sealed interface CustomIcon {
    /** Not rendered yet: nothing is drawn in its place, so the item's own icon never flashes first. */
    data object Loading : CustomIcon

    /** Its pack isn't installed, or no longer has it: the item shows its own icon. */
    data object Unavailable : CustomIcon

    /** Rendered: [bitmap] is drawn in place of the item's own icon. */
    data class Ready(val bitmap: ImageBitmap) : CustomIcon
}

/** L4: like [rememberAppIcon], for a folder's or a shortcut's custom [icon]; reloads when its pack's icons are evicted. */
@Composable
fun rememberCustomIcon(icon: IconRef): CustomIcon {
    val cache = LocalContext.current.icons
    val shown by produceState<CustomIcon>(initialValue = cache.cachedCustom(icon)?.let(CustomIcon::Ready) ?: CustomIcon.Loading, icon) {
        val load = suspend { cache.loadCustom(icon)?.let(CustomIcon::Ready) ?: CustomIcon.Unavailable }
        cache.evictions
            .onSubscription { value = load() }
            .filter { it == icon.pack || it == IconCache.ALL_PACKAGES }
            .collect { value = load() }
    }
    return shown
}

/** L4: the icon picker's preview of the drawable [drawable] of the pack [pack]; null while it loads, or if it can't. */
@Composable
fun rememberPackPreview(pack: String, drawable: String): ImageBitmap? {
    val cache = LocalContext.current.icons
    val preview by produceState<ImageBitmap?>(initialValue = null, pack, drawable) {
        cache.evictions
            .onSubscription { value = cache.loadPackPreview(pack, drawable) }
            .filter { it == pack || it == IconCache.ALL_PACKAGES }
            .collect { value = cache.loadPackPreview(pack, drawable) }
    }
    return preview
}

/** L4: an installed package's own icon in the icon shape (an icon pack's, in settings and the picker). */
@Composable
fun rememberPackageIcon(packageName: String): ImageBitmap? {
    val cache = LocalContext.current.icons
    val icon by produceState<ImageBitmap?>(initialValue = null, packageName) {
        cache.evictions
            .onSubscription { value = cache.loadPackageIcon(packageName) }
            .filter { it == packageName || it == IconCache.ALL_PACKAGES }
            .collect { value = cache.loadPackageIcon(packageName) }
    }
    return icon
}
