package io.github.ninock.pocketlauncher.feed

import android.content.res.Configuration
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.view.WindowManager
import io.github.ninock.pocketlauncher.core.panel.GoogleOverlayContract
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The binder parcels of Google's overlay protocol (L19), as the Google app reads them: each call's transaction code,
 * one-way flag, interface token and arguments, in order. In process, a transaction reaches the binder directly.
 */
class GoogleOverlayTest {
    /** One transaction the fake overlay received: its code, flags, and a copy of its data at position 0. */
    private class Call(val code: Int, val flags: Int, val data: Parcel)

    /** Stands in for the Google app's overlay: records every transaction. */
    private class Recorder : Binder() {
        val calls = mutableListOf<Call>()

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            val copy = Parcel.obtain()
            copy.appendFrom(data, 0, data.dataSize())
            copy.setDataPosition(0)
            calls += Call(code, flags, copy)
            return true
        }
    }

    private val recorder = Recorder()
    private val overlay = GoogleOverlay(recorder)

    @After fun recycle() = recorder.calls.forEach { it.data.recycle() }

    /** The only call made, checked one-way, with the overlay's token read; its data is left at the arguments. */
    private fun single(code: Int): Parcel {
        val call = recorder.calls.single()
        assertEquals(code, call.code)
        assertTrue("one-way", call.flags and IBinder.FLAG_ONEWAY != 0)
        call.data.enforceInterface(GoogleOverlayContract.OVERLAY_DESCRIPTOR)
        return call.data
    }

    @Test fun scrolls() {
        overlay.startScroll()
        overlay.onScroll(0.25f)
        overlay.endScroll()
        assertEquals(listOf(1, 2, 3), recorder.calls.map { it.code })
        val scroll = recorder.calls[1].data
        scroll.enforceInterface(GoogleOverlayContract.OVERLAY_DESCRIPTOR)
        assertEquals(0.25f, scroll.readFloat())
    }

    @Test fun windowAttached2_sendsTheBundleThenTheCallback() {
        val callback = Binder()
        val bundle = Bundle().apply {
            putParcelable(GoogleOverlayContract.KEY_LAYOUT_PARAMS, WindowManager.LayoutParams())
            putParcelable(GoogleOverlayContract.KEY_CONFIGURATION, Configuration())
            putInt(GoogleOverlayContract.KEY_CLIENT_OPTIONS, GoogleOverlayContract.CLIENT_OPTIONS)
        }
        overlay.windowAttached2(bundle, callback)
        val data = single(14)
        assertEquals("a bundle follows", 1, data.readInt())
        val sent = Bundle.CREATOR.createFromParcel(data)
        assertEquals(15, sent.getInt(GoogleOverlayContract.KEY_CLIENT_OPTIONS))
        assertSame(callback, data.readStrongBinder())
    }

    @Test fun windowAttached_sendsTheParamsTheCallbackAndTheOptions() {
        val callback = Binder()
        overlay.windowAttached(WindowManager.LayoutParams(), callback, 15)
        val data = single(4)
        assertEquals("layout params follow", 1, data.readInt())
        assertNotNull(WindowManager.LayoutParams.CREATOR.createFromParcel(data))
        assertSame(callback, data.readStrongBinder())
        assertEquals(15, data.readInt())
    }

    @Test fun windowDetached() {
        overlay.windowDetached(true)
        assertEquals(1, single(5).readInt())
    }

    @Test fun activityState() {
        overlay.setActivityState(3)
        assertEquals(3, single(16).readInt())
    }

    @Test fun openAndClose_animated() {
        overlay.openOverlay(GoogleOverlayContract.ANIMATE)
        overlay.closeOverlay(GoogleOverlayContract.ANIMATE)
        assertEquals(listOf(9, 6), recorder.calls.map { it.code })
        recorder.calls.forEach {
            it.data.enforceInterface(GoogleOverlayContract.OVERLAY_DESCRIPTOR)
            assertEquals(1, it.data.readInt())
        }
    }

    @Test fun pauseAndResume_haveNoArguments() {
        overlay.onPause()
        overlay.onResume()
        assertEquals(listOf(7, 8), recorder.calls.map { it.code })
    }

    @Test fun aDeadOverlay_isNoCrash() {
        val dead = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean = throw IllegalStateException("gone")
        }
        GoogleOverlay(dead).onScroll(0.5f)
    }

    private fun transact(binder: IBinder, descriptor: String, code: Int, write: Parcel.() -> Unit) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(descriptor)
            data.write()
            binder.transact(code, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    @Test fun overlayCallback_passesScrollAndStatus() {
        val scrolls = mutableListOf<Float>()
        val statuses = mutableListOf<Int>()
        val callback = OverlayCallback(onScroll = { scrolls += it }, onStatus = { statuses += it })
        transact(callback, GoogleOverlayContract.CALLBACK_DESCRIPTOR, 1) { writeFloat(0.5f) }
        transact(callback, GoogleOverlayContract.CALLBACK_DESCRIPTOR, 2) { writeInt(1) }
        assertEquals(listOf(0.5f), scrolls)
        assertEquals(listOf(1), statuses)
    }

    @Test fun overlayCallback_refusesAnotherInterface() {
        val scrolls = mutableListOf<Float>()
        val callback = OverlayCallback(onScroll = { scrolls += it }, onStatus = {})
        runCatching { transact(callback, "x.Other", 1) { writeFloat(0.5f) } }
        assertEquals(emptyList<Float>(), scrolls)
    }

    @Test fun bridgeCallback_givesTheOverlay_thenNull() {
        val got = mutableListOf<IBinder?>()
        val callback = BridgeCallback { got += it }
        val overlayBinder = Binder()
        transact(callback, GoogleOverlayContract.BRIDGE_CALLBACK_DESCRIPTOR, 1) { writeStrongBinder(overlayBinder) }
        transact(callback, GoogleOverlayContract.BRIDGE_CALLBACK_DESCRIPTOR, 2) {}
        assertEquals(listOf<IBinder?>(overlayBinder, null), got)
    }
}
