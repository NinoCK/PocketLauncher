package io.github.ninock.pocketlauncher.search

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import kotlinx.coroutines.launch

/**
 * L5: opens an app shortcut for PocketSearch. Only the home app may start another app's shortcuts, so PocketSearch
 * sends the PendingIntent the launcher gave it ([LauncherStateSharing.shortcutIntent]), which starts this empty,
 * see-through activity; in front, it starts the shortcut and finishes at once. Not exported: only that PendingIntent
 * reaches it, and it checks again that the shortcut is still shared.
 */
class ShortcutTrampolineActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated while the shortcut opened (a configuration change): it was handled already.
        if (savedInstanceState != null) {
            finish()
            return
        }
        val target = intent.getStringExtra(EXTRA_PACKAGE)
        val id = intent.getStringExtra(EXTRA_ID)
        val userSerial = intent.getLongExtra(EXTRA_USER_SERIAL, -1L)
        if (target == null || id == null || userSerial < 0) {
            finish()
            return
        }
        val sharing = (application as PocketLauncherApp).graph.launcherState
        lifecycleScope.launch {
            if (!sharing.open(target, id, userSerial, null, launchOptions())) {
                Toast.makeText(this@ShortcutTrampolineActivity, R.string.launch_failed, Toast.LENGTH_SHORT).show()
            }
            finish()
        }
    }

    /**
     * Android 14+ starts a shortcut's activity on the publishing app's behalf, and lets the launcher's own right to start
     * activities count only when the launcher says so, as it does for widgets and the media card. This activity is in
     * front, so that right holds.
     */
    private fun launchOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
        } else {
            @Suppress("DEPRECATION")
            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
        }
        return ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    }

    companion object {
        private const val EXTRA_PACKAGE = "package"
        private const val EXTRA_ID = "id"
        private const val EXTRA_USER_SERIAL = "user_serial"

        /**
         * The intent that opens [packageName]'s shortcut [id] in the profile [userSerial] through this activity. Its
         * identifier makes each shortcut's PendingIntent its own.
         */
        fun intent(context: Context, packageName: String, id: String, userSerial: Long): Intent =
            Intent(context, ShortcutTrampolineActivity::class.java)
                .setIdentifier("$userSerial/$packageName/$id")
                .putExtra(EXTRA_PACKAGE, packageName)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_USER_SERIAL, userSerial)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
