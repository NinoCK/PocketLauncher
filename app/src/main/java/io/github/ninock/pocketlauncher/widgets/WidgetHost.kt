package io.github.ninock.pocketlauncher.widgets

import android.app.Activity
import android.app.ActivityOptions
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.AnyThread
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.core.graphics.drawable.toBitmap
import io.github.ninock.pocketlauncher.apps.AppCatalog
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.panelWidgetIds
import io.github.ninock.pocketlauncher.core.widgets.CellBounds
import io.github.ninock.pocketlauncher.core.widgets.CellSize
import io.github.ninock.pocketlauncher.core.widgets.WidgetChoice
import io.github.ninock.pocketlauncher.core.widgets.WidgetSizeSpec
import io.github.ninock.pocketlauncher.core.layout.Grid
import io.github.ninock.pocketlauncher.core.widgets.FALLBACK_CELL
import io.github.ninock.pocketlauncher.core.widgets.FALLBACK_GRID
import io.github.ninock.pocketlauncher.core.widgets.SweepDecision
import io.github.ninock.pocketlauncher.core.widgets.SweepSession
import io.github.ninock.pocketlauncher.core.widgets.WidgetSpans
import io.github.ninock.pocketlauncher.core.widgets.sweepOrphans as decideSweep
import io.github.ninock.pocketlauncher.core.widgets.widgetIds
import io.github.ninock.pocketlauncher.core.widgets.widgetSpansNow
import io.github.ninock.pocketlauncher.core.widgets.defaultPanelCardHeightDp
import io.github.ninock.pocketlauncher.core.widgets.homeWidgetReportDp
import io.github.ninock.pocketlauncher.core.widgets.panelDrawsPadded
import io.github.ninock.pocketlauncher.core.widgets.panelWidgetReportDp
import io.github.ninock.pocketlauncher.core.widgets.reportedDp
import io.github.ninock.pocketlauncher.core.widgets.widgetReconfigurable
import io.github.ninock.pocketlauncher.data.LayoutRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/** Frees widget ids that nothing shows any more (a removed widget, a reset layout). */
fun interface WidgetIdReleaser {
    fun release(ids: Set<Int>)

    companion object {
        val NONE = WidgetIdReleaser { }
    }
}

/**
 * A widget kind the picker offers: what it shows ([choice]), the provider's [info], and its declared sizes in dp
 * ([size]) for the span maths.
 */
class WidgetProvider(val choice: WidgetChoice, val info: AppWidgetProviderInfo, val size: WidgetSizeSpec)

/**
 * The launcher's one widget host (spec §6.6), shared by home and (Milestone F) the panel's widget cards:
 * - **The host:** one `AppWidgetHost` with the fixed id [HOST_ID]; home starts listening in `onStart` and stops in
 *   `onStop` ([startListening], [stopListening]).
 * - **Views:** [LauncherWidgetHostView]s, created with the application context and inflated off the main thread
 *   (`setExecutor`), kept in [registry] by widget id, outside composition.
 * - **The add flow's binder** ([WidgetBinder]): allocate, bind, configure, delete, always under [HOST_ID].
 * - **Sizes** reported to each provider in dp from the view's measured size ([reportSize]): the size the widget is
 *   drawn at, its Padding's inset already taken off (the inset is outside the view), once per size.
 * - **The orphan sweep** at startup ([sweepOrphans]) and freeing removed widgets' ids ([release]).
 * - **[touch]:** the widget the current gesture started on, for home's gesture arbiter.
 *
 * [cellSize] is the size of a home cell now and [grid] home's grid (both null before home has measured): the span
 * maths everything that adds a widget shares ([spansFor]). [expected] is where a new widget is expected to land on
 * home (null for a panel card, or before home shows its layout), for the size its bind carries.
 */
class WidgetHost(
    context: Context,
    private val catalog: AppCatalog,
    private val scope: CoroutineScope,
    private val cellSize: () -> CellSize?,
    private val grid: () -> Grid?,
    private val expected: (WidgetTarget, Span) -> CellBounds? = { _, _ -> null },
) : WidgetBinder, WidgetIdReleaser {
    private val app = context.applicationContext
    private val manager: AppWidgetManager = AppWidgetManager.getInstance(app)
    private val main = Handler(Looper.getMainLooper())
    private val density get() = app.resources.displayMetrics.density

    /** Inflates widgets' RemoteViews off the main thread; updates are still applied on it. */
    private val inflater: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "widget-inflate").apply { isDaemon = true }
    }

    val touch = WidgetTouch()

    val registry = WidgetViewRegistry<LauncherWidgetHostView>()

    private val infos = ConcurrentHashMap<Int, AppWidgetProviderInfo>()

    /** Ids handed out in this process: the sweep spares them (an add or a pin request may be binding one). */
    private val allocated: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** The size the provider was last told per widget id (by a report, or the bind's options), in whole dp. */
    private val reported = ConcurrentHashMap<Int, Pair<Int, Int>>()

    /** The size each widget's view was last laid out at, in whole dp: what the next report sends. */
    private val laidOut = ConcurrentHashMap<Int, Pair<Int, Int>>()

    /** Size reports go out one at a time, in order (K1). */
    private val reports = Dispatchers.IO.limitedParallelism(1)

    private val swept = AtomicBoolean(false)

    /** The picker's last provider list, with the app list it was labelled from; dropped when providers change. */
    @Volatile
    private var providerCache: Pair<List<*>, List<WidgetProvider>>? = null

    /** Preview layouts made off the main thread, by provider and profile; dropped when providers change. */
    private val previewViews = LruCache<String, RemoteViews>(PREVIEW_CACHE_SIZE)

    private val _providersChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Widget providers were installed, updated or removed: the picker reloads. */
    val providersChanged: SharedFlow<Unit> = _providersChanged.asSharedFlow()

    private val host = object : AppWidgetHost(app, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
            LauncherWidgetHostView(app, touch, ::reportSize).also { it.setExecutor(inflater) }

        override fun onProvidersChanged() {
            providerCache = null
            previewViews.evictAll()
            // Re-read the infos already known instead of dropping them: a tile composed meanwhile finds its info
            // at once (no blink through loading), and a provider that went away is forgotten.
            val known = infos.keys.toList()
            if (known.isNotEmpty()) {
                scope.launch(Dispatchers.IO) {
                    for (id in known) {
                        val fresh = try {
                            manager.getAppWidgetInfo(id)
                        } catch (e: RuntimeException) {
                            null
                        }
                        if (fresh != null) infos[id] = fresh else infos.remove(id)
                    }
                }
            }
            _providersChanged.tryEmit(Unit)
        }

        override fun onAppWidgetRemoved(appWidgetId: Int) {
            // The system deleted it (its provider went away, say): forget the view.
            infos.remove(appWidgetId)
            main.post { registry.release(appWidgetId) }
        }
    }

    // Listening.

    /**
     * Starts receiving widget updates (home's `onStart`). A big collection widget's pending update can exceed the
     * binder limit and throw here; that is logged, never allowed to crash the return home.
     */
    @MainThread
    fun startListening() {
        try {
            host.startListening()
        } catch (e: RuntimeException) {
            Log.e(TAG, "Widget host couldn't start listening", e)
        }
    }

    @MainThread
    fun stopListening() {
        try {
            host.stopListening()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Widget host couldn't stop listening", e)
        }
    }

    // Views.

    /** The provider info of [widgetId], cached; null when the id isn't bound (its provider is gone). Binder call. */
    @WorkerThread
    fun info(widgetId: Int): AppWidgetProviderInfo? = infos[widgetId] ?: try {
        manager.getAppWidgetInfo(widgetId)?.also { infos[widgetId] = it }
    } catch (e: RuntimeException) {
        Log.w(TAG, "No info for widget $widgetId", e)
        null
    }

    /** The cached provider info of [widgetId], without a binder call. */
    @AnyThread
    fun cachedInfo(widgetId: Int): AppWidgetProviderInfo? = infos[widgetId]

    /**
     * The view of [widgetId] ([info] its provider), made once and kept in [registry]; detached from any old parent,
     * ready for an `AndroidView` to attach. Creating it asks the host for the widget's current views (one binder call,
     * once per widget and process); inflating them runs on the widget executor.
     */
    @MainThread
    fun view(widgetId: Int, info: AppWidgetProviderInfo): LauncherWidgetHostView =
        registry.attach(widgetId) { host.createView(app, widgetId, info) as LauncherWidgetHostView }

    /**
     * [info]'s preview layout (API 31+ `previewLayout`) as RemoteViews, made once per provider and kept until providers
     * change; null when it has none or it can't be made. Making it resolves the provider's package (and its label,
     * which the view's setup reads), package-manager work: call it off the main thread.
     */
    @WorkerThread
    fun previewRemoteViews(info: AppWidgetProviderInfo): RemoteViews? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || info.previewLayout == 0) return null
        val key = previewKey(info)
        previewViews.get(key)?.let { return it }
        return try {
            RemoteViews(info.provider.packageName, info.previewLayout).also {
                info.loadLabel(app.packageManager)
                previewViews.put(key, it)
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "No preview layout for ${info.provider.flattenToShortString()}", e)
            null
        }
    }

    /** [previewRemoteViews] when it has been made already, without any package-manager work. */
    @AnyThread
    fun cachedPreviewRemoteViews(info: AppWidgetProviderInfo): RemoteViews? = previewViews.get(previewKey(info))

    private fun previewKey(info: AppWidgetProviderInfo) = "${info.provider.flattenToString()}#${info.profile.hashCode()}"

    /**
     * A view showing [views], [info]'s preview layout from [previewRemoteViews], for the picker, inflated off the main
     * thread; null when it can't be shown. It isn't a widget, so it is never kept.
     */
    @MainThread
    fun previewView(info: AppWidgetProviderInfo, views: RemoteViews): AppWidgetHostView? {
        return try {
            AppWidgetHostView(app).apply {
                setExecutor(inflater)
                setAppWidget(NO_WIDGET_ID, info)
                setPadding(0, 0, 0, 0)
                updateAppWidget(views)
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "No preview layout for ${info.provider.flattenToShortString()}", e)
            null
        }
    }

    /**
     * [info]'s preview image (`previewImage`) as a bitmap no larger than [maxPx] on its longer side; null when it has
     * none (the picker then shows the provider's icon, in the icon shape, from the icon cache). Loads the provider's
     * resources: call it off the main thread.
     */
    @WorkerThread
    fun previewImage(info: AppWidgetProviderInfo, maxPx: Int): Bitmap? = try {
        val dpi = app.resources.displayMetrics.densityDpi
        val drawable = info.loadPreviewImage(app, dpi)
        drawable?.let {
            val w = it.intrinsicWidth.takeIf { w -> w > 0 } ?: maxPx
            val h = it.intrinsicHeight.takeIf { h -> h > 0 } ?: maxPx
            val scale = minOf(1f, maxPx.toFloat() / maxOf(w, h))
            it.toBitmap((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "No preview image for ${info.provider.flattenToShortString()}", e)
        null
    }

    // The add flow's binder.

    @WorkerThread
    override fun allocate(): Int = host.allocateAppWidgetId().also { allocated += it }

    @WorkerThread
    override fun bindIfAllowed(widgetId: Int, provider: String, userSerial: Long, span: Span, target: WidgetTarget, spec: WidgetSizeSpec?): Boolean {
        val component = ComponentName.unflattenFromString(provider) ?: return false
        val user = catalog.userFor(userSerial) ?: return false
        val size = boundSizeDp(span, target, spec)
        val bound = manager.bindAppWidgetIdIfAllowed(widgetId, user, component, bindOptions(size))
        // The bind carried the size its layout will give it, to the dp: that first layout has nothing new to tell.
        if (bound && size != null) reported[widgetId] = size
        return bound
    }

    @WorkerThread
    override fun needsConfigure(widgetId: Int): Boolean {
        val info = info(widgetId) ?: error("Widget $widgetId isn't bound")
        if (info.configure == null) return false
        // A widget that works without configuring and can be reconfigured later is placed straight away.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val optional = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
            if (info.widgetFeatures and optional == optional) return false
        }
        return true
    }

    @WorkerThread
    override fun delete(widgetId: Int) {
        try {
            host.deleteAppWidgetId(widgetId)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't delete widget $widgetId", e)
        }
        infos.remove(widgetId)
        reported.remove(widgetId)
        laidOut.remove(widgetId)
        main.post { registry.release(widgetId) }
    }

    /** Frees [ids] (their widgets left home and the panel), off the main thread. */
    @AnyThread
    override fun release(ids: Set<Int>) {
        if (ids.isEmpty()) return
        scope.launch(Dispatchers.IO) { ids.forEach(::delete) }
    }

    /**
     * True when [info]'s widget can be configured again after it was placed (its menu's Reconfigure): it has a
     * configure activity, and declares `WIDGET_FEATURE_RECONFIGURABLE`, or any configure activity before Android 12
     * (`:core`'s [widgetReconfigurable]).
     */
    @AnyThread
    fun canReconfigure(info: AppWidgetProviderInfo): Boolean = widgetReconfigurable(
        hasConfigureActivity = info.configure != null,
        declaresReconfigurable = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0,
        sdk = Build.VERSION.SDK_INT,
    )

    /**
     * Starts [widgetId]'s configure activity for a result to [activity] under [requestCode], through the host (a
     * system-made intent sender, so non-exported configure activities work). False when it can't be started.
     */
    @MainThread
    fun startConfigure(activity: Activity, widgetId: Int, requestCode: Int): Boolean = try {
        host.startAppWidgetConfigureActivityForResult(activity, widgetId, 0, requestCode, configureOptions())
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "No configure activity for widget $widgetId", e)
        false
    } catch (e: RuntimeException) {
        Log.w(TAG, "Couldn't start the configure activity of widget $widgetId", e)
        false
    }

    /** Android 14+ blocks background starts from intent senders unless allowed: the launcher is in front, so allow it. */
    private fun configureOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
        } else {
            @Suppress("DEPRECATION")
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        }
        return ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    }

    // Sizes.

    /**
     * Tells [widgetId]'s provider its size: the view's measured [widthPx] × [heightPx] in whole dp (`:core`'s
     * [reportedDp]; the view is exactly the size the widget is drawn at, its Padding's inset outside it), as the min
     * and max size options and (API 31+) the one-entry size list, so it lays itself out to fill that size. Off the main
     * thread, one report at a time in the order the layouts happened, each sending the size the widget was laid out at
     * last (K1): a resize that lays it out twice in quick succession can't leave the provider on the older size. A size
     * the provider already has is not sent again.
     */
    @AnyThread
    fun reportSize(widgetId: Int, widthPx: Int, heightPx: Int) {
        laidOut[widgetId] = reportedDp(widthPx, heightPx, density)
        // Always queued: whether the provider has this size already is only known in order, on the reports' thread.
        scope.launch(reports) {
            val latest = laidOut[widgetId] ?: return@launch
            if (reported[widgetId] == latest) return@launch
            try {
                manager.updateAppWidgetOptions(widgetId, sizeOptions(latest.first.toFloat(), latest.second.toFloat()))
                reported[widgetId] = latest
            } catch (e: RuntimeException) {
                Log.w(TAG, "Couldn't report the size of widget $widgetId", e)
                reported.remove(widgetId)
            }
        }
    }

    /** The bind's options: a home widget, drawn at [size] (dp) when known. */
    private fun bindOptions(size: Pair<Int, Int>?): Bundle {
        val options = Bundle()
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
        size?.let { (w, h) -> options.putAll(sizeOptions(w.toFloat(), h.toFloat())) }
        return options
    }

    // What home and the panel lay widgets out in, as last measured, in whole pixels: for the size a bind carries.
    @Volatile
    private var homePage: Pair<Int, Int>? = null

    @Volatile
    private var panelCardWidth = 0

    /** Home's pages were laid out with a cell area of [widthPx] x [heightPx]. */
    @AnyThread
    fun onHomePageLaidOut(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) homePage = widthPx to heightPx
    }

    /** A left panel widget card's widget area was laid out [widthPx] wide (the panel's width less its padding). */
    @AnyThread
    fun onPanelCardLaidOut(widthPx: Int) {
        if (widthPx > 0) panelCardWidth = widthPx
    }

    /**
     * The size in whole dp a new widget of [span] added at [target] reports once laid out (I fix wave): on home, at the
     * cell it is expected to land on ([expected]), on a page as last laid out, with a new widget's Padding drawn as its
     * layout will draw it ([homeWidgetReportDp]); in the panel, on a card as wide as the last one laid out and as tall
     * as asked or, by default, as its own Padding makes it ([defaultPanelCardHeightDp], [panelWidgetReportDp]). [spec]
     * is its declared sizes. Null while that isn't known (home or the panel not laid out in this process yet): then the
     * bind carries no size, and the widget hears its first layout's only. A widget joining a stack (L7) is expected at
     * the stack's cells.
     */
    private fun boundSizeDp(span: Span, target: WidgetTarget, spec: WidgetSizeSpec?): Pair<Int, Int>? {
        val d = density
        return when (target) {
            is WidgetTarget.PanelCard -> {
                val width = panelCardWidth.takeIf { it > 0 } ?: return null
                val height = target.heightDp
                    ?: spec?.let { defaultPanelCardHeightDp(it, cellSizeNow(), grid() ?: FALLBACK_GRID, padding = true) }
                    ?: return null
                panelWidgetReportDp(width, height, d, panelDrawsPadded(spec, width / d, height.toFloat(), padding = true))
            }
            is WidgetTarget.HomePage, is WidgetTarget.HomeCell, is WidgetTarget.HomeNewPage, is WidgetTarget.Stack -> {
                val (pageWidth, pageHeight) = homePage ?: return null
                val grid = grid() ?: return null
                val at = expected(target, span) ?: return null
                homeWidgetReportDp(at.cell, at.span, grid, pageWidth, pageHeight, d, padding = true, spec = spec)
            }
            // A restored placeholder's widget hears its first layout's size, like a widget bound before home measured.
            is WidgetTarget.HomePlaceholder, is WidgetTarget.PanelPlaceholder -> null
        }
    }

    private fun sizeOptions(widthDp: Float, heightDp: Float): Bundle = Bundle().apply {
        // Portrait only, so the widest and narrowest sizes are the same.
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp.roundToInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp.roundToInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp.roundToInt())
        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp.roundToInt())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(widthDp, heightDp)))
        }
    }

    // The picker's providers.

    /**
     * Every widget the user can add: `getInstalledProvidersForProfile` for the personal and work profiles (never
     * private space), home-screen widgets only, without those hidden from pickers. Binder and package-manager calls:
     * call it off the main thread.
     */
    @WorkerThread
    fun providers(): List<WidgetProvider> {
        val apps = catalog.state.value.apps
        cachedProviders()?.let { return it }
        val pm = app.packageManager
        val labels = apps.groupBy { it.key.packageName to it.key.userSerial }
        val out = ArrayList<WidgetProvider>()
        for (profile in catalog.profiles()) {
            val infos = try {
                manager.getInstalledProvidersForProfile(profile.user)
            } catch (e: RuntimeException) {
                Log.w(TAG, "No widgets listed for a profile", e)
                continue
            }
            for (info in infos) {
                if (info.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN == 0) continue
                if (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER != 0) continue
                val pkg = info.provider.packageName
                val appLabel = labels[pkg to profile.serial]?.firstOrNull()?.label ?: appLabel(pkg, info) ?: pkg
                val label = try {
                    info.loadLabel(pm)
                } catch (_: RuntimeException) {
                    null
                } ?: info.provider.className.substringAfterLast('.')
                out += WidgetProvider(
                    WidgetChoice(info.provider.flattenToString(), profile.serial, pkg, label, appLabel, work = profile.kind == ProfileKind.WORK),
                    info,
                    sizeSpecOf(info),
                )
            }
        }
        providerCache = apps to out
        return out
    }

    /**
     * The last [providers] list, while no provider and no app changed since; null otherwise. No binder call: the
     * picker shows it at once and reloads only when it is stale.
     */
    @AnyThread
    fun cachedProviders(): List<WidgetProvider>? =
        providerCache?.takeIf { it.first === catalog.state.value.apps }?.second

    /** The label of [pkg]'s app in [info]'s profile, for a provider whose app has no launcher activity. */
    private fun appLabel(pkg: String, info: AppWidgetProviderInfo): String? = try {
        app.getSystemService(LauncherApps::class.java).getApplicationInfo(pkg, 0, info.profile).loadLabel(app.packageManager).toString()
    } catch (_: Exception) {
        Log.d(TAG, "No label for $pkg")
        null
    }

    /**
     * The spans a widget declaring [size] gets on home's grid now (a typical phone's until home has measured itself),
     * drawn with [padding] (a new widget's is on): what the picker shows, an add uses, a pin request places with and a
     * resize is limited by. The one place that does this sum.
     */
    @AnyThread
    fun spansFor(size: WidgetSizeSpec, padding: Boolean = true): WidgetSpans = widgetSpansNow(size, cellSize(), grid(), padding)

    /** A home cell's size now, in dp (a typical phone's until home has measured itself). */
    @AnyThread
    fun cellSizeNow(): CellSize = cellSize() ?: FALLBACK_CELL

    /** Home's grid now (a typical phone's until home has measured itself). */
    @AnyThread
    fun gridNow(): Grid = grid() ?: FALLBACK_GRID

    /** [info]'s declared sizes in dp (the info gives pixels, at this display's density). */
    fun sizeSpecOf(info: AppWidgetProviderInfo): WidgetSizeSpec {
        val d = density
        val s = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        return WidgetSizeSpec(
            minWidthDp = info.minWidth / d,
            minHeightDp = info.minHeight / d,
            minResizeWidthDp = info.minResizeWidth / d,
            minResizeHeightDp = info.minResizeHeight / d,
            maxResizeWidthDp = if (s) info.maxResizeWidth / d else 0f,
            maxResizeHeightDp = if (s) info.maxResizeHeight / d else 0f,
            targetColumns = if (s) info.targetCellWidth else 0,
            targetRows = if (s) info.targetCellHeight else 0,
            resizeHorizontally = info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0,
            resizeVertically = info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0,
        )
    }

    // The orphan sweep.

    /**
     * Once per process, from home: deletes the host's widget ids that nothing may still mean. Deleting an id can't be
     * undone, so `:core`'s [decideSweep] decides: never in a read-only or recovered session, nor while the sweep is
     * held (a file named [SWEEP_HOLD_FILE] in the app's files: a test run stored its own layout), nor when the panel's
     * cards or the snapshots can't be read; and it spares the ids of the stored layout, the panel's cards, every
     * retained snapshot, the add in progress ([pendingAdd]), removals still offered with Undo ([pendingUndo]) and
     * ids handed out in this process.
     */
    suspend fun sweepOrphans(layout: LayoutRepository, pendingAdd: Int?, pendingUndo: () -> Set<Int>) {
        if (!swept.compareAndSet(false, true)) return
        try {
            val stored = layout.awaitLoaded()
            val held = withContext(Dispatchers.IO) { File(app.filesDir, SWEEP_HOLD_FILE).exists() }
            val session = SweepSession(writable = layout.writable, recovered = layout.recovered, held = held)
            val panel = layout.panelCards()?.let(::panelWidgetIds)
            val snapshots = layout.snapshotWidgetIds()
            val hostIds = withContext(Dispatchers.IO) { host.appWidgetIds?.toList().orEmpty() }
            when (val decision = decideSweep(session, hostIds, widgetIds(stored), panel, snapshots, pendingAdd, pendingUndo(), allocated.toSet())) {
                is SweepDecision.Skip -> Log.i(TAG, "Widget sweep skipped: ${decision.reason}")
                is SweepDecision.Delete -> if (decision.ids.isNotEmpty()) {
                    Log.i(TAG, "Deleting ${decision.ids.size} orphaned widget ids")
                    withContext(Dispatchers.IO) { decision.ids.forEach(::delete) }
                }
            }
        } catch (e: CancellationException) {
            swept.set(false)
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Widget sweep failed", e)
        }
    }

    companion object {
        /** How many providers' preview layouts are kept made, for scrolling back through the picker. */
        private const val PREVIEW_CACHE_SIZE = 64

        /** The launcher's widget host id. Every widget id it binds is under this host. */
        const val HOST_ID = 0x504C

        /**
         * While a file of this name is in the app's files folder, the orphan sweep doesn't run: something has stored a
         * temporary layout in place of the owner's (the instrumented tests' OwnerHomeGuard writes it before storing
         * its test layout and deletes it once the owner's is back), so the stored layout says nothing about which
         * widgets are the owner's. A run that dies leaves it, and the sweep keeps off until a guard puts things back.
         */
        const val SWEEP_HOLD_FILE = "widget-sweep.hold"

        /** The widget id a picker preview is set up with: it shows a layout, not a bound widget. */
        private const val NO_WIDGET_ID = -1
        private const val TAG = "WidgetHost"
    }
}
