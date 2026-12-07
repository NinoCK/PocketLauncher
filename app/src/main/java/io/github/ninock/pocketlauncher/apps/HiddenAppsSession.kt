package io.github.ninock.pocketlauncher.apps

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import io.github.ninock.pocketlauncher.core.apps.HiddenUnlock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether locked hidden apps (L15, Settings › Hidden apps › "Require fingerprint or screen lock") are unlocked now, by
 * the rule in [HiddenUnlock]: open from the moment the person authenticates until the screen goes off, they lock them
 * again, or no PocketLauncher window (home and its drawer, its settings) has shown for a minute.
 *
 * Made once, with the app, before any activity starts, so its count of PocketLauncher windows showing is exact. Lives
 * on the main thread: activity callbacks and the screen-off broadcast arrive there, and [unlock] and [lock] are called
 * from there. Kept in memory only, so a new process starts locked.
 */
class HiddenAppsSession(app: Application) {
    private val handler = Handler(Looper.getMainLooper())
    private var session = HiddenUnlock()
    private var started = 0
    private val relock = Runnable { update(expired(session)) }

    private val _open = MutableStateFlow(false)

    /** Whether hidden apps are unlocked: the drawer's Hidden apps container and the list in Settings show them. */
    val open: StateFlow<Boolean> = _open.asStateFlow()

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                started++
                if (started == 1) update(session.returned(SystemClock.elapsedRealtime()))
            }

            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                if (started == 0) update(session.left(SystemClock.elapsedRealtime()))
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        val screenOff = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = lock()
        }
        ContextCompat.registerReceiver(app, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** The person has just authenticated: hidden apps open. */
    @MainThread
    fun unlock() = update(session.unlocked(SystemClock.elapsedRealtime(), inView = started > 0))

    /** Locks hidden apps again: the person's Lock button, the setting turned off, or the screen going off. */
    @MainThread
    fun lock() = update(session.locked())

    /** [unlock] once its minute away is up: locked, as [HiddenUnlock.returned] would find it on the return. */
    private fun expired(unlock: HiddenUnlock): HiddenUnlock =
        if (unlock.isOpenAt(SystemClock.elapsedRealtime())) unlock else unlock.locked()

    private fun update(next: HiddenUnlock) {
        session = next
        _open.value = next.open
        handler.removeCallbacks(relock)
        next.relocksAt()?.let { at -> handler.postDelayed(relock, (at - SystemClock.elapsedRealtime()).coerceAtLeast(0)) }
    }
}
