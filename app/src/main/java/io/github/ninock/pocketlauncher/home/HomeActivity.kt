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
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.HomeActionRunner
import io.github.ninock.pocketlauncher.core.gestures.typedSearchText
import io.github.ninock.pocketlauncher.core.home.FolderBackground
import io.github.ninock.pocketlauncher.core.home.HomeEvent
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.home.classifyHomeIntent
import io.github.ninock.pocketlauncher.core.home.drawerCoversStatusBar
import io.github.ninock.pocketlauncher.core.look.DrawerBackground
import io.github.ninock.pocketlauncher.core.look.drawerBackdropSpec
import io.github.ninock.pocketlauncher.core.panel.GoogleReach
import io.github.ninock.pocketlauncher.core.panel.PanelPage
import io.github.ninock.pocketlauncher.core.panel.panelStack
import io.github.ninock.pocketlauncher.drawer.LocalDrawerBackdrop
import io.github.ninock.pocketlauncher.feed.GoogleFeedClient
import io.github.ninock.pocketlauncher.home.folder.LocalFolderBackdrop
import io.github.ninock.pocketlauncher.home.folder.folderBackdrop
import io.github.ninock.pocketlauncher.searchbar.SearchBarSources
import io.github.ninock.pocketlauncher.searchbar.VoiceSearchHost
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme
import io.github.ninock.pocketlauncher.widgets.WidgetScreens
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class HomeActivity : ComponentActivity(), WidgetScreens, VoiceSearchHost {
    private var roleHeld by mutableStateOf(false)
    private var homeState: HomeState? = null
    private var homeRunner: ActionRunner? = null

    /** When a typed key last opened PocketSearch's overlay; see [onKeyDown]. */
    private var typedIntoOverlayAt = 0L

    /** The wallpaper supports dark text (API 31+ colour hints): dark bar icons and dark home labels. */
    private var wallpaperDarkText by mutableStateOf(false)
    /**
     * Non-null while an opaque surface (the drawer, or the left panel) covers the wallpaper: dark icons (true) for a
     * light theme, light for dark.
     */
    private var surfaceDarkIcons: Boolean? = null

    /** J1: the window's blur of the wallpaper behind it, under a large folder open full screen (Android 12+). */
    private var wallpaperBlur: WallpaperBlur? = null

    private var stoppedSinceResume = false

    /** L19: Google's Discover overlay, the left panel in Google mode while it can be reached. */
    private lateinit var googleFeed: GoogleFeedClient
    private var focusGainedAt: Long? = null

    private val viewModel: HomeViewModel by viewModels {
        // The saved state holds a widget add in progress, so it can finish after process death (spec §6.6).
        viewModelFactory { initializer { HomeViewModel((application as PocketLauncherApp).graph, createSavedStateHandle()) } }
    }

    /** The system's "allow PocketLauncher to add widgets" screen, the add flow's step 3. */
    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.widgets.onBindResult(it.resultCode == RESULT_OK)
    }

    /** I1: the search bar's voice search. What the recogniser heard is searched as if typed (Action.OpenSearch). */
    private val voiceSearch = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (result.resultCode == RESULT_OK && !heard.isNullOrEmpty()) homeRunner?.run(Action.OpenSearch(heard))
    }

    override fun startVoiceSearch(): Boolean = try {
        voiceSearch.launch(SearchBarSources.voiceIntent(getString(R.string.search_bar_voice_prompt)))
        true
    } catch (_: ActivityNotFoundException) {
        false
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
        // The theme settings are waited for too, so a forced light or dark theme never flips after the reveal, and the
        // first-run flag, so the first-run flow is there from the first frame (or not at all).
        splash.setKeepOnScreenCondition {
            val waiting = !viewModel.ready.value || graph.theme.value == null || onboardingPending()
            waiting && SystemClock.uptimeMillis() - createdAt < WARM_CAP_MS
        }
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        roleHeld = HomeRole.isHeld(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val radius = (WallpaperBlurRadius.value * resources.displayMetrics.density).roundToInt()
            wallpaperBlur = WallpaperBlur(window, radius).also { it.attach() }
        }
        val settings = graph.settings
        viewModel.widgets.attach(this)
        googleFeed = GoogleFeedClient(this)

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
            PocketLauncherTheme(darkTheme = theme.dark, accent = theme.accent, font = theme.font) {
                val state = rememberHomeState()
                val darkTheme = theme.dark
                // The bar's icons follow the drawer once its top edge is over the status bar, and the panel past half
                // open; read through derivedStateOf, so this changes at those points, not every frame.
                val statusBarPx = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
                val windowHeightPx = LocalWindowInfo.current.containerSize.height.toFloat()
                val drawerCovers by remember(state, statusBarPx, windowHeightPx) {
                    derivedStateOf { drawerCoversStatusBar(state.drawerProgress, windowHeightPx, statusBarPx) }
                }
                val panelCovers by remember(state) { derivedStateOf { state.panelProgress > 0.5f } }
                // K3: what a large folder open full screen shows under it (Settings › Home), on this device and over
                // this wallpaper. It has no surface: past half open the bar's icons follow its text, which is the
                // wallpaper's own hint over the wallpaper blurred or left as it is.
                val blurs = wallpaperBlur?.available == true
                val folderChoice by viewModel.folderBackground.collectAsStateWithLifecycle()
                val scheme = MaterialTheme.colorScheme
                val backdrop = remember(folderChoice, blurs, wallpaperDarkText, scheme) {
                    folderBackdrop(folderChoice, blurs, wallpaperDarkText, scheme)
                }
                val folderOver by remember(state) {
                    derivedStateOf { state.folderShown?.fullScreen == true && state.folderProgress > 0.5f }
                }
                // L17: what the drawer has behind its apps (Settings › Drawer); over the wallpaper, the bar's icons follow
                // its text, not the theme.
                val drawerChoice by viewModel.drawerBackground.collectAsStateWithLifecycle()
                val drawerBackdrop = remember(drawerChoice, blurs, wallpaperDarkText) {
                    drawerBackdropSpec(drawerChoice, blurs, wallpaperDarkText)
                }
                LaunchedEffect(drawerCovers, panelCovers, folderOver, backdrop, darkTheme, drawerBackdrop) {
                    surfaceDarkIcons = when {
                        panelCovers -> !darkTheme
                        drawerCovers -> if (drawerBackdrop.themed) !darkTheme else drawerBackdrop.darkText
                        folderOver && !backdrop.followsWallpaper -> backdrop.darkText
                        else -> null
                    }
                    updateStatusBarIcons()
                }
                // J1: the wallpaper blurs behind the window while a large folder is open full screen, and stops as it
                // starts to close; the system fades it in and out. Asked for whenever Blur is chosen, whatever the
                // system said last about its blur, which can come late after the screen comes on (WallpaperBlur).
                // The drawer's Blur background (L17) asks for the same blur while the drawer is out.
                val wantsBlur = folderChoice.background == FolderBackground.BLUR
                val drawerWantsBlur = drawerChoice == DrawerBackground.BLUR
                LaunchedEffect(state, wantsBlur, drawerWantsBlur) {
                    snapshotFlow {
                        (wantsBlur && state.folder?.fullScreen == true) || (drawerWantsBlur && state.drawerProgress > 0f)
                    }.collect { wallpaperBlur?.blurBehind(it) }
                }
                // The window's one action runner, made here so hardware keys typed on home reach search through it.
                val view = LocalView.current
                val runner = remember(state, view) { HomeActionRunner(this, view, state, viewModel) }
                // L19, L20, L21: with Google's Discover on as the panel's last page, its overlay is bound. While the
                // overlay can be reached it follows our last page, a swipe right away; as the only page, the panel's
                // swipe, Open panel and HOME go straight to it. While it can't (Google app 17.82 and later refuses it),
                // Google's Discover screen is our panel's last page instead; without either, our pages (or the Cards).
                val panelPages by viewModel.panel.pages.collectAsStateWithLifecycle()
                val newsFeed by viewModel.panel.news.state.collectAsStateWithLifecycle()
                val googleReady by googleFeed.ready.collectAsStateWithLifecycle()
                val googleScreen by googleFeed.screen.collectAsStateWithLifecycle()
                val googleOn = panelPages.isOn(PanelPage.GOOGLE)
                LaunchedEffect(googleOn) { googleFeed.setEnabled(googleOn) }
                val reach = when {
                    googleReady -> GoogleReach.OVERLAY
                    googleScreen -> GoogleReach.SCREEN
                    else -> GoogleReach.NONE
                }
                val stack = panelStack(panelPages, newsFeed.status, reach)
                LaunchedEffect(state, stack, reach) {
                    state.googleReach = reach
                    state.externalPanel = googleFeed.takeIf { stack.googleAlone }
                    state.panelEndExternal = googleFeed.takeIf { stack.google && !stack.googleAlone }
                }
                DisposableEffect(state, runner) {
                    homeState = state
                    homeRunner = runner
                    onDispose {
                        if (homeState === state) homeState = null
                        if (homeRunner === runner) homeRunner = null
                    }
                }
                CompositionLocalProvider(LocalFolderBackdrop provides backdrop, LocalDrawerBackdrop provides drawerBackdrop) {
                    HomeScreen(
                        state = state,
                        viewModel = viewModel,
                        settings = settings,
                        roleHeld = roleHeld,
                        wallpaperDarkText = wallpaperDarkText,
                        onRoleHeldChanged = { roleHeld = it },
                        runner = runner,
                    )
                }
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

    /**
     * The first-run flag hasn't loaded yet, or the flow it calls for isn't in home's layer stack yet: home is held back
     * until the flow covers it, so it never flashes first.
     */
    private fun onboardingPending(): Boolean {
        val done = viewModel.onboardingDone.value ?: return true
        if (done) return false
        val state = homeState ?: return true
        return Layer.ONBOARDING !in state.layers.layers && !state.onboardingDismissed
    }

    private fun applyStatusBarIcons(colors: WallpaperColors?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        // New wallpaper colours can mean a new dynamic scheme: themed icons and plates follow it.
        (application as PocketLauncherApp).graph.icons.refreshStyle()
        wallpaperDarkText = colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        updateStatusBarIcons()
    }

    /** Status-bar and navigation-bar icons always share one appearance, so 3-button navigation stays readable. */
    private fun updateStatusBarIcons() {
        val dark = surfaceDarkIcons ?: wallpaperDarkText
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
        // PocketSearch may have been installed or removed meanwhile (spec §6.8).
        viewModel.refreshOnResume()
        // The theme's colours (a new wallpaper) or the display may have changed while away; icons follow.
        (application as PocketLauncherApp).graph.icons.refreshStyle()
        // The system's blur may have changed while away, unheard (a stopped home can miss it on HyperOS).
        wallpaperBlur?.refresh()
    }

    override fun onStart() {
        super.onStart()
        (application as PocketLauncherApp).graph.widgets.startListening()
    }

    override fun onStop() {
        super.onStop()
        stoppedSinceResume = true
        homeState?.onStopped()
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

    /**
     * Typing on a hardware keyboard while on home (spec §5.3): the first printable key opens search with that
     * character, and the Search key opens it empty. A key reaches here only when nothing in the window took it, so a
     * focused field (the search layer's, the drawer's, a rename) always gets its own keys.
     *
     * Keys typed in the moment before search's field takes focus are added to its query. PocketSearch's overlay can't
     * be added to once it is starting (a second start would replace its text), so until it covers home those are
     * dropped.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val state = homeState
        val runner = homeRunner
        if (state != null && runner != null) {
            val text = typedSearchText(event.getUnicodeChar(event.metaState), event.isCtrlPressed, event.isMetaPressed, event.repeatCount)
            val top = state.layers.top
            when {
                top == null && SystemClock.uptimeMillis() - typedIntoOverlayAt < OVERLAY_START_MS && (text != null || keyCode == KeyEvent.KEYCODE_SEARCH) ->
                    return true
                top == null && keyCode == KeyEvent.KEYCODE_SEARCH -> {
                    openTypedSearch(state, runner, null)
                    return true
                }
                top == null && text != null -> {
                    openTypedSearch(state, runner, text)
                    return true
                }
                top == Layer.SEARCH && text != null -> {
                    state.openSearch(text)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun openTypedSearch(state: HomeState, runner: ActionRunner, text: String?) {
        runner.run(Action.OpenSearch(text))
        if (state.layers.top != Layer.SEARCH) typedIntoOverlayAt = SystemClock.uptimeMillis()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focusGainedAt = if (hasFocus) SystemClock.uptimeMillis() else null
        // Back from the shade or the lock screen with a folder open: its blur is asked again.
        if (hasFocus) wallpaperBlur?.refresh()
        // The overlay covered home: keys no longer come here.
        if (!hasFocus) typedIntoOverlayAt = 0L
    }

    override fun onDestroy() {
        wallpaperBlur?.detach()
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

        /** How long keys typed after opening PocketSearch's overlay are dropped, at most, while it starts. */
        const val OVERLAY_START_MS = 1_000L

        /** Request codes of a widget's configure activity: adding one (step 4), and its menu's Reconfigure. */
        const val REQUEST_CONFIGURE_WIDGET = 0x5701
        const val REQUEST_RECONFIGURE_WIDGET = 0x5702
    }
}
