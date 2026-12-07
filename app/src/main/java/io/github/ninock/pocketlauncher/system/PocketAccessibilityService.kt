package io.github.ninock.pocketlauncher.system

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * The launcher's accessibility service (spec §6.10): the user turns it on, in the system's accessibility settings, to
 * let home's gestures lock the screen and show the recent apps (L6), and open the notifications and the quick settings
 * where the platform's own call doesn't work. It does nothing else: it asks for no events and can't read window content
 * (`res/xml/accessibility_service.xml`), and it acts only when a gesture asks it to, through [perform].
 */
class PocketAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = this
    }

    // No event types are asked for, so none arrive.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (connected === this) connected = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var connected: PocketAccessibilityService? = null

        /** True while the user has the service on and the system has connected it (it runs in the launcher's process). */
        val isConnected: Boolean get() = connected != null

        /** Runs global [action] (`GLOBAL_ACTION_*`); false when the service is off or the system refused it. */
        fun perform(action: Int): Boolean = connected?.performGlobalAction(action) ?: false
    }
}
