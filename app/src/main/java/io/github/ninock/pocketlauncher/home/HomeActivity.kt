package io.github.ninock.pocketlauncher.home

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.classifyHomeIntent
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class HomeActivity : ComponentActivity() {
    private var roleHeld by mutableStateOf(false)
    private var homeState: HomeState? = null

    private var stoppedSinceResume = false
    private var focusGainedAt: Long? = null

    private val viewModel: HomeViewModel by viewModels {
        viewModelFactory { initializer { HomeViewModel((application as PocketLauncherApp).graph) } }
    }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            homeState?.onHome(HomeEvent.RETURNED_TO_HOME)
        }
    }

    private val wallpaperListener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) applyStatusBarIcons(colors)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        roleHeld = HomeRole.isHeld(this)
        val settings = (application as PocketLauncherApp).graph.settings

        // Back never leaves the launcher: it closes the top layer or does nothing.
        onBackPressedDispatcher.addCallback(this, true) { homeState?.onBack() }

        addOnNewIntentListener { intent ->
            if (intent.hasCategory(Intent.CATEGORY_HOME)) {
                val heldFor = focusGainedAt?.let { SystemClock.uptimeMillis() - it }
                val brought = intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT != 0
                homeState?.onHome(classifyHomeIntent(stoppedSinceResume, brought, heldFor))
            }
        }

        ContextCompat.registerReceiver(
            this,
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        setContent {
            PocketLauncherTheme {
                val state = rememberHomeState()
                DisposableEffect(state) {
                    homeState = state
                    onDispose { if (homeState === state) homeState = null }
                }
                HomeScreen(
                    state = state,
                    viewModel = viewModel,
                    settings = settings,
                    roleHeld = roleHeld,
                    onRoleHeldChanged = { roleHeld = it },
                )
            }
        }

        // Light status-bar icons until the wallpaper says otherwise.
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val wallpapers = getSystemService(WallpaperManager::class.java)
            wallpapers.addOnColorsChangedListener(wallpaperListener, Handler(Looper.getMainLooper()))
            lifecycleScope.launch(Dispatchers.IO) {
                val colors = wallpapers.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                launch(Dispatchers.Main) { applyStatusBarIcons(colors) }
            }
        }
    }

    private fun applyStatusBarIcons(colors: WallpaperColors?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val darkText = colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = darkText
    }

    override fun onResume() {
        super.onResume()
        // The user may have changed the default home app in system settings.
        roleHeld = HomeRole.isHeld(this)
        stoppedSinceResume = false
    }

    override fun onStop() {
        super.onStop()
        stoppedSinceResume = true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focusGainedAt = if (hasFocus) SystemClock.uptimeMillis() else null
    }

    override fun onDestroy() {
        unregisterReceiver(screenOffReceiver)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(WallpaperManager::class.java).removeOnColorsChangedListener(wallpaperListener)
        }
        super.onDestroy()
    }
}
