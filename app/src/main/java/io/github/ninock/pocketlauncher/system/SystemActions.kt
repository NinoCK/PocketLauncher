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
 * The system actions home's gestures run (spec §5.5, L6): opening the notification shade or the quick settings,
 * locking the screen, and showing the recent apps.
 *
 * - **Notifications** first use the platform's status-bar expand, a non-SDK call behind `EXPAND_STATUS_BAR`. It is
 *   feature-detected (the method must exist and the permission be granted) and turns itself off for the rest of the
 *   process after its first failure. Then the accessibility service's `GLOBAL_ACTION_NOTIFICATIONS`.
 * - **Quick settings** the same way, with the status bar's settings expand (off on its own after its first failure)
 *   and then `GLOBAL_ACTION_QUICK_SETTINGS`.
 * - **Lock** and **recent apps** have no platform call a normal app may make, so only the accessibility service's
 *   `GLOBAL_ACTION_LOCK_SCREEN` and `GLOBAL_ACTION_RECENTS`.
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

    @Volatile
    private var settingsPanelFailed = false

    private val settingsPanelMethod: Method? by lazy {
        try {
            Class.forName("android.app.StatusBarManager").getMethod("expandSettingsPanel")
        } catch (e: ReflectiveOperationException) {
            Log.i(TAG, "No status-bar settings expand on this build; quick settings use the accessibility service", e)
            null
        } catch (e: LinkageError) {
            Log.i(TAG, "No status-bar settings expand on this build", e)
            null
        }
    }

    /** Whether the platform's shade expand is worth trying: present, permitted, and it hasn't failed yet. */
    val shadeUsable: Boolean
        get() = !shadeFailed &&
            context.checkSelfPermission(EXPAND_STATUS_BAR) == PackageManager.PERMISSION_GRANTED &&
            expandMethod != null

    /** Expands the notification shade through the status bar; false, and off from now on, when that fails. */
    fun expandShade(): Boolean {
        if (!shadeUsable) return false
        val method = expandMethod ?: return false
        return invokeStatusBar(method).also { if (!it) shadeFailed = true }
    }

    @SuppressLint("WrongConstant") // The status bar service has no public name constant.
    private fun invokeStatusBar(method: Method): Boolean = try {
        val manager = context.getSystemService(STATUS_BAR_SERVICE) ?: throw IllegalStateException("no status bar service")
        method.invoke(manager)
        true
    } catch (e: Exception) {
        // InvocationTargetException (a SecurityException inside), IllegalAccessException (blocked), and the rest.
        Log.w(TAG, "The status-bar ${method.name} failed; it stays off for this process", e)
        false
    }

    /** Whether the platform's quick settings expand is worth trying, as [shadeUsable] for the shade. */
    val quickSettingsUsable: Boolean
        get() = !settingsPanelFailed &&
            context.checkSelfPermission(EXPAND_STATUS_BAR) == PackageManager.PERMISSION_GRANTED &&
            settingsPanelMethod != null

    /** Expands the quick settings through the status bar; false, and off from now on, when that fails. */
    fun expandQuickSettings(): Boolean {
        if (!quickSettingsUsable) return false
        val method = settingsPanelMethod ?: return false
        return invokeStatusBar(method).also { if (!it) settingsPanelFailed = true }
    }

    /** True while the launcher's accessibility service is on and connected. */
    val serviceConnected: Boolean get() = PocketAccessibilityService.isConnected

    fun openNotificationsWithService(): Boolean = PocketAccessibilityService.perform(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)

    fun lockWithService(): Boolean = PocketAccessibilityService.perform(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)

    fun openQuickSettingsWithService(): Boolean = PocketAccessibilityService.perform(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)

    fun openRecentsWithService(): Boolean = PocketAccessibilityService.perform(AccessibilityService.GLOBAL_ACTION_RECENTS)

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

        /**
         * Opens the web link [url] in the phone's default browser app: pinned to it, so a site's own app (an app link)
         * doesn't take the link instead. With no default browser chosen, the system asks as for any link. Null when
         * [url] isn't an http(s) link (headlines come from another app).
         */
        fun browserIntent(context: Context, url: String): Intent? {
            val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
            if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrEmpty()) return null
            val view = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // A link no app claims resolves to the default browser, or to the system's chooser ("android") without one.
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://")).addCategory(Intent.CATEGORY_BROWSABLE)
            val browser = runCatching {
                context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            }.getOrNull()
            if (browser != null && browser != "android") view.setPackage(browser)
            return view
        }
    }
}
