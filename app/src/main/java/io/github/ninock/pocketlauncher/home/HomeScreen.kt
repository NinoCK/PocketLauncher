package io.github.ninock.pocketlauncher.home

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.drawer.DrawerLayer
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.SettingsStore
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    state: HomeState,
    viewModel: HomeViewModel,
    settings: SettingsStore,
    roleHeld: Boolean,
    onRoleHeldChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Starts as true so the card never flashes before DataStore has answered.
    val asked by settings.flow(Prefs.HomeRoleAsked).collectAsState(initial = true)
    val markAsked: () -> Unit = { scope.launch { settings.set(Prefs.HomeRoleAsked, true) } }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onRoleHeldChanged(it.resultCode == Activity.RESULT_OK || HomeRole.isHeld(context))
    }
    var heightPx by remember { mutableIntStateOf(1) }
    val gesture = remember { IntArray(1) }
    val drawerOpen = state.layers.top == Layer.DRAWER

    LaunchedEffect(drawerOpen) { if (drawerOpen) viewModel.onDrawerOpened() }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            .homeGestures(
                onClaim = {
                    val claim = it == SwipeDirection.UP && state.layers.top == null
                    if (claim) gesture[0] = state.beginDrag()
                    claim
                },
                onDrag = { state.dragDrawerBy(-it.y / heightPx, gesture[0]) },
                onRelease = { state.settleDrawer(-it.y / heightPx, gesture[0]) },
            ),
    ) {
        // Home content: empty in plan 1. It fades out as the drawer rises.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - state.drawerProgress })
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
    }
}
