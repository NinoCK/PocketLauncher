package io.github.ninock.pocketlauncher.home

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.HomeActionRunner
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.drawer.DrawerLayer
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.launch

/**
 * The whole home window: the workspace, the drawer above it, and the in-tree role prompt and snackbar. Every action
 * runs through one [ActionRunner] (the window's own unless [runner] is given), provided as [LocalActionRunner].
 */
@Composable
fun HomeScreen(
    state: HomeState,
    viewModel: HomeViewModel,
    settings: SettingsStore,
    roleHeld: Boolean,
    wallpaperDarkText: Boolean,
    onRoleHeldChanged: (Boolean) -> Unit,
    runner: ActionRunner? = null,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // Starts as true so the card never flashes before DataStore has answered.
    val asked by settings.flow(Prefs.HomeRoleAsked).collectAsState(initial = true)
    val markAsked: () -> Unit = { scope.launch { if (!settings.set(Prefs.HomeRoleAsked, true)) viewModel.say(R.string.home_save_failed) } }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRoleHeldChanged(it.resultCode == Activity.RESULT_OK || HomeRole.isHeld(context))
    }
    var heightPx by remember { mutableIntStateOf(1) }
    val gesture = remember { IntArray(1) }
    val drawerOpen = state.layers.top == Layer.DRAWER
    val actions = runner ?: remember(state, viewModel, view) { HomeActionRunner(context, view, state, viewModel) }
    val model by viewModel.home.collectAsStateWithLifecycle()
    val look by viewModel.look.collectAsStateWithLifecycle()
    val labelStyle = remember(wallpaperDarkText) { HomeLabelStyle.forWallpaper(wallpaperDarkText) }
    val snackbar = remember { SnackbarHostState() }
    val launchFailed = stringResource(R.string.launch_failed)

    LaunchedEffect(drawerOpen) { if (drawerOpen) viewModel.onDrawerOpened() }
    val resources = LocalResources.current
    LaunchedEffect(viewModel, snackbar, resources) {
        viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
    }

    CompositionLocalProvider(LocalActionRunner provides actions) {
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
                .homeGestures(
                    // Only upward swipes are claimed: horizontal ones stay with the pager.
                    onClaim = {
                        val claim = it == SwipeDirection.UP && state.layers.top == null
                        if (claim) gesture[0] = state.beginDrag()
                        claim
                    },
                    onDrag = { state.dragDrawerBy(-it.y / heightPx, gesture[0]) },
                    onRelease = { state.settleDrawer(-it.y / heightPx, gesture[0]) },
                ),
        ) {
            // The home content fades out as the drawer rises.
            HomeWorkspace(
                // Nothing is laid out until the real settings are in, so the first page shown is the default page.
                model = model.takeIf { look != null },
                look = look ?: HomeLook(),
                state = state,
                labelStyle = labelStyle,
                onGridArea = viewModel::onGridArea,
                onLaunchFailed = { scope.launch { snackbar.showSnackbar(launchFailed) } },
                modifier = Modifier.graphicsLayer { alpha = 1f - state.drawerProgress },
            )
            DrawerLayer(state, viewModel)
            if (!roleHeld && !asked && state.layers.top == null) {
                RolePromptCard(
                    onMakeDefault = {
                        markAsked()
                        request.launch(HomeRole.requestIntent(context))
                    },
                    onDismiss = markAsked,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(16.dp),
                )
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
        }
    }
}
