package io.github.ninock.pocketlauncher.home

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import androidx.annotation.VisibleForTesting

/** The system home role: whether PocketLauncher holds it, how to ask for it, and how to get to the home screen. */
object HomeRole {
    /**
     * Tests only: the answer [isHeld] gives instead of the system's, so the first-run flow's role handling can be
     * tested on a phone whose home app is another launcher. Null (always, outside tests) asks the system.
     */
    @VisibleForTesting
    @Volatile
    var heldForTests: Boolean? = null

    fun isHeld(context: Context): Boolean {
        heldForTests?.let { return it }
        val roles = context.getSystemService(RoleManager::class.java)
        return roles.isRoleHeld(RoleManager.ROLE_HOME)
    }

    fun requestIntent(context: Context): Intent {
        val roles = context.getSystemService(RoleManager::class.java)
        return roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
    }

    /** Starts the system's home; only the default home app answers, so this never creates a second instance of ours. */
    fun goHome(context: Context) {
        context.startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
