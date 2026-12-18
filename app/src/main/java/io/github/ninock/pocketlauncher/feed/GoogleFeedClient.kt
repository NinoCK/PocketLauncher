package io.github.ninock.pocketlauncher.feed

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import io.github.ninock.pocketlauncher.core.panel.GoogleCheck
import io.github.ninock.pocketlauncher.core.panel.GoogleFeedStatus
import io.github.ninock.pocketlauncher.core.panel.GoogleRoute
import io.github.ninock.pocketlauncher.core.panel.googleCheck
import io.github.ninock.pocketlauncher.core.panel.overlayActivityState
import io.github.ninock.pocketlauncher.core.panel.overlayReady
import io.github.ninock.pocketlauncher.core.panel.overlayUri
import io.github.ninock.pocketlauncher.core.panel.usesActivityState
import io.github.ninock.pocketlauncher.core.panel.usesWindowAttached2
import io.github.ninock.pocketlauncher.home.ExternalPanel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import io.github.ninock.pocketlauncher.core.panel.GoogleOverlayContract as C

/**
 * Google's Discover overlay for home's window (L19). While [setEnabled], it binds the Google app's overlay service —
 * itself in a debuggable build, else through PocketLauncher Feed (docs/contracts/feed-bridge.md) — attaches it to
 * [activity]'s window and tells it the activity's state. [ready] says the overlay can be used now; while it can't,
 * home uses our own panel.
 *
 * Since Google app 17.82 the overlay service answers an app that isn't a system app with no binder (L21). Such a
 * refusal is remembered ([overlayRefused]) until the Google app or the bridge changes, so home doesn't ask again on
 * every start, and Settings says what to do. Whenever either app is installed, updated, downgraded or removed, it asks
 * again at once, without waiting for home to stop and start.
 *
 * Everything runs on the main thread; the binders' callbacks are posted to it.
 */
class GoogleFeedClient(private val activity: ComponentActivity) : ExternalPanel, DefaultLifecycleObserver {
    private val main = Handler(Looper.getMainLooper())

    private var enabled = false
    private var connection: ServiceConnection? = null

    /** Bumped on every bind and unbind, so a late callback of an old binding is ignored. */
    private var binding = 0
    private var apiVersion = 1
    private var overlay: GoogleOverlay? = null
    private var status = 0
    private var attrs: WindowManager.LayoutParams? = null
    private var started = false
    private var resumed = false

    private val _ready = MutableStateFlow(false)

    /** The binding generation that got Google's overlay at least once: a binding dropped before that was refused. */
    private var connectedGeneration = -1

    /**
     * L21: the Google app or the bridge was installed, updated, downgraded or removed. A refusal Google gave the old
     * versions no longer holds, whether or not the Google page is on (Settings lets it be turned on again), and while
     * it is on the overlay is asked for again.
     */
    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            if (pkg != C.GOOGLE_PACKAGE && pkg != C.BRIDGE_PACKAGE) return
            forgetRefusal()
            // A little later, so the binding the old version held has died by then and is let go first.
            main.postDelayed({ if (enabled && connection == null) bind() }, REBIND_DELAY_MS)
        }
    }

    /** Google's panel is connected and attached: the swipe can go to it. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    override var progress: Float by mutableFloatStateOf(0f)
        private set

    private val callback = OverlayCallback(
        onScroll = { p -> main.post { progress = p.coerceIn(0f, 1f) } },
        onStatus = { s ->
            main.post {
                status = s
                updateReady()
            }
        },
    )

    private val windowListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            attrs = activity.window.attributes
            attach()
        }

        override fun onViewDetachedFromWindow(v: View) {
            overlay?.windowDetached(activity.isChangingConfigurations)
            attrs = null
        }
    }

    init {
        activity.lifecycle.addObserver(this)
        val decor = activity.window.decorView
        decor.addOnAttachStateChangeListener(windowListener)
        if (decor.isAttachedToWindow) attrs = activity.window.attributes
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(activity, packages, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Binds Google's overlay ([on], in Google mode) or lets it go. */
    fun setEnabled(on: Boolean) {
        if (on == enabled) return
        enabled = on
        if (on) {
            bind()
        } else {
            if (attrs != null) overlay?.windowDetached(false)
            unbind()
        }
    }

    // ExternalPanel: home's swipe and actions, while ready.

    override fun startScroll() {
        overlay?.startScroll()
    }

    override fun scroll(progress: Float) {
        overlay?.onScroll(progress)
    }

    override fun endScroll() {
        overlay?.endScroll()
    }

    override fun open() {
        overlay?.openOverlay(C.ANIMATE)
    }

    override fun close() {
        overlay?.closeOverlay(C.ANIMATE)
    }

    // The activity's state.

    override fun onStart(owner: LifecycleOwner) {
        started = true
        // The Google app or the bridge may have come (or come back) while home was away.
        if (enabled && connection == null) bind()
        sendActivityState()
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        // Home may come back without stopping first (another window over it), after either app changed.
        if (enabled && connection == null) bind()
        sendActivityState()
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
        sendActivityState()
    }

    override fun onStop(owner: LifecycleOwner) {
        started = false
        sendActivityState()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        runCatching { activity.unregisterReceiver(packages) }
        // Nothing binds again for this activity: a rebind the receiver scheduled is dropped.
        enabled = false
        main.removeCallbacksAndMessages(null)
        activity.window.decorView.removeOnAttachStateChangeListener(windowListener)
        if (attrs != null) overlay?.windowDetached(activity.isChangingConfigurations)
        unbind()
    }

    // Binding.

    private fun bind() {
        val check = check(activity)
        if (check.status != GoogleFeedStatus.AVAILABLE) return
        // Google refused this Google app and bridge before: no use asking again until one of them changes.
        val versions = versions(activity)
        if (refusedVersions != null && refusedVersions == versions) return
        apiVersion = apiVersion(activity)
        val generation = ++binding
        val route = check.route ?: return
        val conn = when (route) {
            // Android reconnects a binding whose service died by itself; one that died with its app (updated,
            // disabled) or that the service refused never comes back, so it is let go, to be bound again at the next start.
            GoogleRoute.DIRECT -> object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) = setOverlay(generation, service)

                override fun onServiceDisconnected(name: ComponentName) = setOverlay(generation, null)

                override fun onBindingDied(name: ComponentName) = dropBinding(generation)

                override fun onNullBinding(name: ComponentName) = dropBinding(generation, refused = true)
            }
            GoogleRoute.BRIDGE -> object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) = connectThroughBridge(generation, service)

                override fun onServiceDisconnected(name: ComponentName) = setOverlay(generation, null)

                override fun onBindingDied(name: ComponentName) = dropBinding(generation)

                override fun onNullBinding(name: ComponentName) = dropBinding(generation)
            }
        }
        val intent = when (route) {
            GoogleRoute.DIRECT -> googleIntent(activity)
            GoogleRoute.BRIDGE -> Intent().setComponent(ComponentName(C.BRIDGE_PACKAGE, C.BRIDGE_SERVICE))
        }
        val bound = try {
            activity.bindService(intent, conn, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        } catch (e: SecurityException) {
            Log.w(TAG, "Couldn't bind Google's overlay ($route)", e)
            false
        }
        if (bound) {
            connection = conn
        } else {
            runCatching { activity.unbindService(conn) }
        }
    }

    /**
     * Asks the bridge for Google's overlay; its answer comes to a [BridgeCallback]. The bridge says disconnected when
     * Google's service went for good or refused it, so that binding is let go too, to be asked again at the next start.
     */
    private fun connectThroughBridge(generation: Int, bridge: IBinder) {
        val answer = BridgeCallback { overlayBinder ->
            main.post { if (overlayBinder != null) setOverlay(generation, overlayBinder) else dropBinding(generation, refused = true) }
        }
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(C.BRIDGE_DESCRIPTOR)
            data.writeStrongBinder(answer)
            bridge.transact(C.BRIDGE_CONNECT, data, null, IBinder.FLAG_ONEWAY)
        } catch (e: Exception) {
            Log.w(TAG, "PocketLauncher Feed didn't take the connect", e)
        } finally {
            data.recycle()
        }
    }

    /**
     * Lets the binding of [generation] go for good: home uses our own panel until the next
     * start binds again. When Google gave no overlay ([refused]) to a binding that never had one (Google app 17.82 and
     * later), that is remembered, so it isn't asked again until the Google app or the bridge changes.
     */
    private fun dropBinding(generation: Int, refused: Boolean = false) {
        if (generation != binding) return
        if (refused && connectedGeneration != generation) {
            Log.i(TAG, "The Google app refused its Discover overlay (Google app 17.82 and later serves only system apps)")
            refusedVersions = versions(activity)
            _overlayRefused.value = true
        }
        unbind()
    }

    private fun unbind() {
        binding++
        connection?.let { runCatching { activity.unbindService(it) } }
        connection = null
        overlay = null
        status = 0
        progress = 0f
        updateReady()
    }

    private fun setOverlay(generation: Int, binder: IBinder?) {
        if (generation != binding) return
        if (binder != null) {
            connectedGeneration = generation
            refusedVersions = null
            _overlayRefused.value = false
        }
        overlay = binder?.let(::GoogleOverlay)
        if (binder == null) {
            status = 0
            progress = 0f
        }
        updateReady()
        attach()
    }

    /** Once both the overlay and the window are there: the window's attach, then the activity's state. */
    private fun attach() {
        val o = overlay ?: return
        val params = attrs ?: return
        if (usesWindowAttached2(apiVersion)) {
            val bundle = Bundle().apply {
                putParcelable(C.KEY_LAYOUT_PARAMS, params)
                putParcelable(C.KEY_CONFIGURATION, activity.resources.configuration)
                putInt(C.KEY_CLIENT_OPTIONS, C.CLIENT_OPTIONS)
            }
            o.windowAttached2(bundle, callback)
        } else {
            o.windowAttached(params, callback, C.CLIENT_OPTIONS)
        }
        sendActivityState()
    }

    private fun sendActivityState() {
        val o = overlay ?: return
        if (attrs == null) return
        when {
            usesActivityState(apiVersion) -> o.setActivityState(overlayActivityState(started, resumed))
            resumed -> o.onResume()
            else -> o.onPause()
        }
    }

    private fun updateReady() {
        _ready.value = overlayReady(overlay != null, status)
        if (!_ready.value) progress = 0f
    }

    companion object {
        private const val TAG = "GoogleFeed"

        /** How long after a package change of the Google app or the bridge the overlay is asked for again. */
        private const val REBIND_DELAY_MS = 1_500L

        /** The Google app's and the bridge's versions when Google last refused its overlay; null when it didn't. */
        private var refusedVersions: String? = null

        private val _overlayRefused = MutableStateFlow(false)

        /**
         * L21: the Google app refused its Discover overlay in this process (Google app 17.82 and later, for an app that
         * isn't a system app). Settings says so, and how to bring it back.
         */
        val overlayRefused: StateFlow<Boolean> = _overlayRefused.asStateFlow()

        /** A refusal no longer holds: the Google app or the bridge changed. */
        private fun forgetRefusal() {
            refusedVersions = null
            _overlayRefused.value = false
        }

        /** The installed versions of the Google app and of the bridge, to tell when either changed since a refusal. */
        private fun versions(context: Context): String {
            val pm = context.packageManager
            fun version(pkg: String) = try {
                val info = pm.getPackageInfo(pkg, 0)
                "${info.longVersionCode}@${info.lastUpdateTime}"
            } catch (_: PackageManager.NameNotFoundException) {
                "-"
            }
            return version(C.GOOGLE_PACKAGE) + "/" + version(C.BRIDGE_PACKAGE)
        }

        private fun googleIntent(context: Context): Intent = Intent(C.ACTION)
            .setPackage(C.GOOGLE_PACKAGE)
            .setData(Uri.parse(overlayUri(context.packageName, Process.myUid())))

        /** Whether Google's panel can be had now, and how (spec: Google app, then a debug build or a signed bridge). */
        fun check(context: Context): GoogleCheck {
            val pm = context.packageManager
            val googleFound = pm.resolveService(googleIntent(context), 0) != null
            val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            val bridgeFound = try {
                pm.getPackageInfo(C.BRIDGE_PACKAGE, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
            val bridgeSigned = bridgeFound && pm.checkSignatures(context.packageName, C.BRIDGE_PACKAGE) == PackageManager.SIGNATURE_MATCH
            return googleCheck(debuggable, googleFound, bridgeFound, bridgeSigned)
        }

        /** The overlay service's API version, from its meta-data (1 when it has none). */
        private fun apiVersion(context: Context): Int =
            context.packageManager.resolveService(googleIntent(context), PackageManager.GET_META_DATA)
                ?.serviceInfo?.metaData?.getInt(C.API_META, 1) ?: 1
    }
}
