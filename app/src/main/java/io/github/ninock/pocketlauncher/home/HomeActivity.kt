package io.github.ninock.pocketlauncher.home

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.classifyHomeIntent
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme
import io.github.ninock.pocketlauncher.widgets.WidgetScreens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class HomeActivity : ComponentActivity(), WidgetScreens {
    private var roleHeld by mutableStateOf(false)
    private var homeState: HomeState? = null

    /** The wallpaper supports dark text (API 31+ colour hints): dark bar icons and dark home labels. */
    private var wallpaperDarkText by mutableStateOf(false)
    /** Non-null while the opaque drawer covers the wallpaper: dark icons (true) for a light theme, light for dark. */
    private var drawerDarkIcons: Boolean? = null

    private var stoppedSinceResume = false
    private var focusGainedAt: Long? = null

    private val viewModel: HomeViewModel by viewModels {
        // The saved state holds a widget add in progress, so it can finish after process death (spec §6.6).
        viewModelFactory { initializer { HomeViewModel((application as PocketLauncherApp).graph, createSavedStateHandle()) } }
    }

    /** The system's "allow PocketLauncher to add widgets" screen, the add flow's step 3. */
    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.widgets.onBindResult(it.resultCode == RESULT_OK)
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
        // Before super.onCreate: switches to the post-splash theme. Home is revealed once its first page and dock icons
        // are warm, or after WARM_CAP_MS at most, so icons never pop in (spec §6.5).
        val createdAt = SystemClock.uptimeMillis()
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val graph = (application as PocketLauncherApp).graph
        // The theme settings are waited for too, so a forced light or dark theme never flips after the reveal.
        splash.setKeepOnScreenCondition {
            (!viewModel.ready.value || graph.theme.value == null) && SystemClock.uptimeMillis() - createdAt < WARM_CAP_MS
        }
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        roleHeld = HomeRole.isHeld(this)
        val settings = graph.settings
        viewModel.widgets.attach(this)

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
            // Theme mode and wallpaper colours switch live: the theme recomposes, the activity is never recreated.
            val theme = rememberUserTheme()
            PocketLauncherTheme(darkTheme = theme.dark, dynamicColor = theme.dynamicColor) {
                val state = rememberHomeState()
                val darkTheme = theme.dark
                // Changes only when the drawer crosses half open, not every frame.
                val drawerCovers by remember(state) { derivedStateOf { state.drawerProgress > 0.5f } }
                LaunchedEffect(drawerCovers, darkTheme) {
                    drawerDarkIcons = if (drawerCovers) !darkTheme else null
                    updateStatusBarIcons()
                }
                DisposableEffect(state) {
                    homeState = state
                    onDispose { if (homeState === state) homeState = null }
                }
                HomeScreen(
                    state = state,
                    viewModel = viewModel,
                    settings = settings,
                    roleHeld = roleHeld,
                    wallpaperDarkText = wallpaperDarkText,
                    onRoleHeldChanged = { roleHeld = it },
                )
            }
        }

        // Light bar icons until the wallpaper says otherwise.
        updateStatusBarIcons()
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
        wallpaperDarkText = colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        updateStatusBarIcons()
    }

    /** Status-bar and navigation-bar icons always share one appearance, so 3-button navigation stays readable. */
    private fun updateStatusBarIcons() {
        val dark = drawerDarkIcons ?: wallpaperDarkText
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = dark
            isAppearanceLightNavigationBars = dark
        }
    }

    override fun onResume() {
        super.onResume()
        // The user may have changed the default home app in system settings.
        roleHeld = HomeRole.isHeld(this)
        stoppedSinceResume = false
        // A read-only layout session (the database couldn't be opened for writing) tries again on every resume.
        val layout = (application as PocketLauncherApp).graph.layout
        if (!layout.writable) lifecycleScope.launch { layout.retryIfReadOnly() }
    }

    override fun onStart() {
        super.onStart()
        (application as PocketLauncherApp).graph.widgets.startListening()
    }

    override fun onStop() {
        super.onStop()
        stoppedSinceResume = true
        (application as PocketLauncherApp).graph.widgets.stopListening()
    }

    // Widgets' system screens (WidgetScreens); their results come back to the view model's widget controller.

    override fun askToBind(widgetId: Int, provider: String, userSerial: Long): Boolean {
        val graph = (application as PocketLauncherApp).graph
        val user = graph.catalog.userFor(userSerial) ?: return false
        val component = ComponentName.unflattenFromString(provider) ?: return false
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, component)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, user)
        return try {
            bindWidget.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            // Some builds lack the screen.
            false
        }
    }

    override fun configure(widgetId: Int): Boolean =
        (application as PocketLauncherApp).graph.widgets.startConfigure(this, widgetId, REQUEST_CONFIGURE_WIDGET)

    override fun reconfigure(widgetId: Int): Boolean =
        (application as PocketLauncherApp).graph.widgets.startConfigure(this, widgetId, REQUEST_RECONFIGURE_WIDGET)

    /**
     * The configure activity's result. It is started through the widget host's intent sender, which only reports back
     * here (the result APIs can't start it): the add flow's step 4, or Reconfigure, whose result needs nothing.
     */
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CONFIGURE_WIDGET) viewModel.widgets.onConfigureResult(resultCode == RESULT_OK)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focusGainedAt = if (hasFocus) SystemClock.uptimeMillis() else null
    }

    override fun onDestroy() {
        viewModel.widgets.detach(this)
        unregisterReceiver(screenOffReceiver)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(WallpaperManager::class.java).removeOnColorsChangedListener(wallpaperListener)
        }
        super.onDestroy()
    }

    private companion object {
        /** The longest the splash waits for warm icons. */
        const val WARM_CAP_MS = 600L

        /** Request codes of a widget's configure activity: adding one (step 4), and its menu's Reconfigure. */
        const val REQUEST_CONFIGURE_WIDGET = 0x5701
        const val REQUEST_RECONFIGURE_WIDGET = 0x5702
    }
}
