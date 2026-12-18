package io.github.ninock.pocketlauncher.feed

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.RemoteException

/**
 * PocketLauncher Feed (L19, docs/contracts/feed-bridge.md). The Google app serves its Discover overlay only to
 * system launchers, Google-signed ones and debuggable apps; this app is debuggable, so it binds the overlay service
 * for PocketLauncher and hands it a binder that passes every transaction through unchanged.
 *
 * Only an app signed with this app's own key (PocketLauncher) may use it: [BridgeBinder] and every [Forwarder]
 * check their caller.
 */
class FeedBridgeService : Service() {
    /** The Google app's bindings this service holds, one per `connect`. Guarded by itself. */
    private val bindings = mutableListOf<ServiceConnection>()

    override fun onBind(intent: Intent): IBinder = BridgeBinder()

    /** PocketLauncher let go: so does the bridge, of every Google binding. */
    override fun onUnbind(intent: Intent): Boolean {
        val all = synchronized(bindings) { bindings.toList().also { bindings.clear() } }
        all.forEach { unbind(it) }
        return false
    }

    private fun enforceCaller() {
        val uid = Binder.getCallingUid()
        val trusted = uid == Process.myUid() || packageManager.checkSignatures(uid, Process.myUid()) == PackageManager.SIGNATURE_MATCH
        if (!trusted) throw SecurityException("uid $uid isn't signed with PocketLauncher's key")
    }

    /** `IFeedBridge`: its one call, `connect(callback)`, binds the Google app's overlay for the caller. */
    private inner class BridgeBinder : Binder() {
        init {
            attachInterface(null, DESCRIPTOR)
        }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != CONNECT) return super.onTransact(code, data, reply, flags)
            enforceCaller()
            data.enforceInterface(DESCRIPTOR)
            val callback = data.readStrongBinder() ?: return true
            connect(callback)
            return true
        }
    }

    /** Binds the Google app's overlay service as this app and tells [callback] when it connects and goes. */
    private fun connect(callback: IBinder) {
        val intent = Intent(ACTION)
            .setPackage(GOOGLE_PACKAGE)
            .setData(Uri.parse("app://$packageName:${Process.myUid()}?v=7&cv=9"))
        val binding = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) = tell(callback, ON_CONNECTED, Forwarder(service))

            override fun onServiceDisconnected(name: ComponentName) = tell(callback, ON_DISCONNECTED, null)

            override fun onBindingDied(name: ComponentName) {
                tell(callback, ON_DISCONNECTED, null)
                drop(this)
            }

            override fun onNullBinding(name: ComponentName) {
                tell(callback, ON_DISCONNECTED, null)
                drop(this)
            }
        }
        // Held before binding: this runs on a binder thread, and the Google app's answer (a refusal, onNullBinding) can
        // reach the main thread before bindService returns. Added only afterwards, drop() found nothing and the
        // binding leaked, keeping Google's service (and its refusal) alive.
        synchronized(bindings) { bindings += binding }
        val bound = try {
            bindService(intent, binding, BIND_AUTO_CREATE or BIND_IMPORTANT)
        } catch (_: SecurityException) {
            false
        }
        if (!bound) {
            synchronized(bindings) { bindings.remove(binding) }
            unbind(binding)
            tell(callback, ON_DISCONNECTED, null)
            return
        }
        // PocketLauncher's process died: its binding goes too.
        try {
            callback.linkToDeath({ drop(binding) }, 0)
        } catch (_: RemoteException) {
            drop(binding)
        }
    }

    private fun drop(binding: ServiceConnection) {
        val held = synchronized(bindings) { bindings.remove(binding) }
        if (held) unbind(binding)
    }

    private fun unbind(binding: ServiceConnection) {
        try {
            unbindService(binding)
        } catch (_: IllegalArgumentException) {
            // Not bound (any more).
        }
    }

    /** One-way `IFeedBridgeCallback` call [code], with the overlay's [binder] for [ON_CONNECTED]. */
    private fun tell(callback: IBinder, code: Int, binder: IBinder?) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(CALLBACK_DESCRIPTOR)
            if (code == ON_CONNECTED) data.writeStrongBinder(binder)
            callback.transact(code, data, null, IBinder.FLAG_ONEWAY)
        } catch (_: RemoteException) {
            // PocketLauncher is gone; linkToDeath lets the binding go.
        } finally {
            data.recycle()
        }
    }

    /** The Google app's overlay binder, for PocketLauncher: each transaction is passed on as it came. */
    private inner class Forwarder(private val target: IBinder) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            enforceCaller()
            return try {
                target.transact(code, data, reply, flags)
            } catch (_: RemoteException) {
                false
            }
        }
    }

    private companion object {
        // The values of the launcher's GoogleOverlayContract (docs/contracts/feed-bridge.md); the bridge has no
        // dependency on :core.
        const val GOOGLE_PACKAGE = "com.google.android.googlequicksearchbox"
        const val ACTION = "com.android.launcher3.WINDOW_OVERLAY"
        const val DESCRIPTOR = "io.github.ninock.pocketlauncher.feed.IFeedBridge"
        const val CALLBACK_DESCRIPTOR = "io.github.ninock.pocketlauncher.feed.IFeedBridgeCallback"
        const val CONNECT = 1
        const val ON_CONNECTED = 1
        const val ON_DISCONNECTED = 2
    }
}
