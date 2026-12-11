package io.github.ninock.pocketlauncher.feed

import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import android.view.WindowManager
import io.github.ninock.pocketlauncher.core.panel.GoogleOverlayContract as C

/**
 * The Google app's `ILauncherOverlay` (L19), written by hand: each call is a one-way transaction with the overlay's
 * interface token and the call's arguments, as [C] lists them. The overlay is another app's process that may die or
 * change at any time, so a failed call is logged and dropped, never thrown.
 */
class GoogleOverlay(private val binder: IBinder) {
    fun startScroll() = send(C.START_SCROLL) {}

    fun onScroll(progress: Float) = send(C.ON_SCROLL) { writeFloat(progress) }

    fun endScroll() = send(C.END_SCROLL) {}

    fun windowAttached(attrs: WindowManager.LayoutParams, callback: IBinder, options: Int) = send(C.WINDOW_ATTACHED) {
        writeTyped(attrs)
        writeStrongBinder(callback)
        writeInt(options)
    }

    fun windowAttached2(bundle: Bundle, callback: IBinder) = send(C.WINDOW_ATTACHED_2) {
        writeTyped(bundle)
        writeStrongBinder(callback)
    }

    fun windowDetached(isChangingConfigurations: Boolean) = send(C.WINDOW_DETACHED) { writeInt(if (isChangingConfigurations) 1 else 0) }

    fun closeOverlay(options: Int) = send(C.CLOSE_OVERLAY) { writeInt(options) }

    fun openOverlay(options: Int) = send(C.OPEN_OVERLAY) { writeInt(options) }

    fun onPause() = send(C.ON_PAUSE) {}

    fun onResume() = send(C.ON_RESUME) {}

    fun setActivityState(state: Int) = send(C.SET_ACTIVITY_STATE) { writeInt(state) }

    /** A non-null parcelable as AIDL writes an `in` argument: 1, then the object. */
    private fun Parcel.writeTyped(value: android.os.Parcelable) {
        writeInt(1)
        value.writeToParcel(this, 0)
    }

    private fun send(code: Int, write: Parcel.() -> Unit) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(C.OVERLAY_DESCRIPTOR)
            data.write()
            binder.transact(code, data, null, IBinder.FLAG_ONEWAY)
        } catch (e: Exception) {
            Log.w(TAG, "Google's overlay call $code failed", e)
        } finally {
            data.recycle()
        }
    }
}

/**
 * The launcher's `ILauncherOverlayCallback`, for the Google app: [onScroll] gets how far its panel is open (0–1) as
 * it moves, [onStatus] its status bits. Both run on a binder thread. A transaction with another interface's token is
 * refused.
 */
class OverlayCallback(private val onScroll: (Float) -> Unit, private val onStatus: (Int) -> Unit) : Binder() {
    init {
        attachInterface(null, C.CALLBACK_DESCRIPTOR)
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = when (code) {
        C.OVERLAY_SCROLL_CHANGED -> read(data) { onScroll(data.readFloat()) }
        C.OVERLAY_STATUS_CHANGED -> read(data) { onStatus(data.readInt()) }
        else -> super.onTransact(code, data, reply, flags)
    }

    private fun read(data: Parcel, then: () -> Unit): Boolean = try {
        data.enforceInterface(C.CALLBACK_DESCRIPTOR)
        then()
        true
    } catch (e: SecurityException) {
        Log.w(TAG, "Refused an overlay callback with another token", e)
        false
    }
}

/**
 * The launcher's `IFeedBridgeCallback`, for PocketLauncher Feed (docs/contracts/feed-bridge.md): [onOverlay] gets the
 * bridge's forwarding binder to Google's overlay when it connects, and null when it goes. Runs on a binder thread.
 */
class BridgeCallback(private val onOverlay: (IBinder?) -> Unit) : Binder() {
    init {
        attachInterface(null, C.BRIDGE_CALLBACK_DESCRIPTOR)
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != C.BRIDGE_ON_CONNECTED && code != C.BRIDGE_ON_DISCONNECTED) return super.onTransact(code, data, reply, flags)
        return try {
            data.enforceInterface(C.BRIDGE_CALLBACK_DESCRIPTOR)
            onOverlay(if (code == C.BRIDGE_ON_CONNECTED) data.readStrongBinder() else null)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Refused a bridge callback with another token", e)
            false
        }
    }
}

private const val TAG = "GoogleOverlay"
