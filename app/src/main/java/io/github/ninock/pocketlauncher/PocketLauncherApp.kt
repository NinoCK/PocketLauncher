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
        registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = graph.onConfigurationChanged()

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .penaltyLog()
                    .build(),
            )
        }
    }
}
