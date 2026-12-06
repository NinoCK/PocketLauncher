package io.github.ninock.pocketlauncher

import android.app.Application
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.os.StrictMode

class PocketLauncherApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        // L8: draws At a glance again, and starts watching for its changes, if one is placed.
        graph.glance.refreshAsync()
        registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = graph.onConfigurationChanged()

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
        if (BuildConfig.DEBUG) {
            // This policy replaces the platform's default one, so the network check that default carries is asked for
            // again (I fix wave): with the weather the launcher has INTERNET, and network on the main thread still
            // fails at once in debug builds, as it does everywhere else.
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .penaltyLog()
                    .penaltyDeathOnNetwork()
                    .build(),
            )
        }
    }
}
