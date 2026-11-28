package io.github.ninock.pocketlauncher.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.annotation.WorkerThread
import java.lang.reflect.Method

/**
 * The system actions home's gestures run (spec §5.5): opening the notification shade and locking the screen.
 *
 * - **Notifications** first use the platform's status-bar expand, a non-SDK call behind `EXPAND_STATUS_BAR`. It is
 *   feature-detected (the method must exist and the permission be granted) and turns itself off for the rest of the
 *   process after its first failure. Then the accessibility service's `GLOBAL_ACTION_NOTIFICATIONS`.
 * - **Lock** has no platform call a normal app may make, so only the accessibility service's
 *   `GLOBAL_ACTION_LOCK_SCREEN`.
 *
 * Which way is tried in what order is `:core`'s `notificationsRoute` and `lockRoute`; this class only carries each out.
 * Safe from any thread.
 */
class SystemActions(private val context: Context) {
    @Volatile
    private var shadeFailed = false

    private val expandMethod: Method? by lazy {
        try {
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel")
        } catch (e: ReflectiveOperationException) {
            Log.i(TAG, "No status-bar expand on this build; notifications use the accessibility service", e)
            null
        } catch (e: LinkageError) {
            Log.i(TAG, "No status-bar expand on this build", e)
            null
        }
    }

    /** Whether the platform's shade expand is worth trying: present, permitted, and it hasn't failed yet. */
    val shadeUsable: Boolean
        get() = !shadeFailed &&
            context.checkSelfPermission(EXPAND_STATUS_BAR) == PackageManager.PERMISSION_GRANTED &&
            expandMethod != null

    /** Expands the notification shade through the status bar; false, and off from now on, when that fails. */
    @SuppressLint("WrongConstant") // The status bar service has no public name constant.
    fun expandShade(): Boolean {
        if (!shadeUsable) return false
        val method = expandMethod ?: return false
        return try {
            val manager = context.getSystemService(STATUS_BAR_SERVICE) ?: throw IllegalStateException("no status bar service")
            method.invoke(manager)
            true
        } catch (e: Exception) {
            // InvocationTargetException (a SecurityException inside), IllegalAccessException (blocked), and the rest.
            Log.w(TAG, "The status-bar expand failed; it stays off for this process", e)
            shadeFailed = true
            false
        }
    }

    /** True while the launcher's accessibility service is on and connected. */
    val serviceConnected: Boolean get() = PocketAccessibilityService.isConnected

    fun openNotificationsWithService(): Boolean = PocketAccessibilityService.perform(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)

    fun lockWithService(): Boolean = PocketAccessibilityService.perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)

    /**
     * Whether the user has turned the launcher's accessibility service on, as the system's settings list it (it may
     * not be connected yet). A binder call: off the main thread.
     */
    @WorkerThread
    fun serviceEnabled(): Boolean = try {
        val manager = context.getSystemService(AccessibilityManager::class.java)
        manager?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).orEmpty().any {
            val service = it.resolveInfo?.serviceInfo
            service != null && service.packageName == context.packageName && service.name == PocketAccessibilityService::class.java.name
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Couldn't read the enabled accessibility services", e)
        serviceConnected
    }

    companion object {
        private const val TAG = "SystemActions"
        private const val EXPAND_STATUS_BAR = "android.permission.EXPAND_STATUS_BAR"
        private const val STATUS_BAR_SERVICE = "statusbar"

        /** The system's accessibility settings, where the launcher's service is turned on. */
        fun accessibilitySettingsIntent(): Intent =
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /**
         * The launcher's own App info screen, where a permission (the calendar's, say) can be given or taken back,
         * also one refused for good. Home's Action.OpenLauncherAppInfo and Settings › Panel both open it.
         */
        fun launcherAppInfoIntent(context: Context): Intent =
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
