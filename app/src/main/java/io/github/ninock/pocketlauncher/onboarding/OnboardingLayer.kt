package io.github.ninock.pocketlauncher.onboarding

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.core.onboarding.declinesHomeRole
import io.github.ninock.pocketlauncher.core.onboarding.showOnboarding
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel

/**
 * The first-run flow over home, in the one window (spec §5.1, §6.2): the ONBOARDING layer, in the stack exactly while
 * its progress is above 0, like every other layer, and drawn only from the stack.
 * - It is pushed, at full size, in the very frame the stored flag first reads unset; the splash holds home back until
 *   it is in the stack, so home never shows first.
 * - It fades away once finished or skipped; a flow finished in the setup screen meanwhile closes it too.
 * - Its step survives the window's recreation (a night-mode, density or language change).
 * - While it shows, nothing under it can be touched, home is hidden from screen readers, and the root's swipes stay
 *   off (a layer is open). Back goes a step back; HOME leaves it where it is.
 * - Leaving its home-app step without the role (Next, or Skip) counts as the role asked, so the in-home prompt doesn't
 *   ask again at once.
 * - It is a [Surface] in the theme's colours, so every text on it takes the theme's content colour.
 */
@Composable
fun OnboardingLayer(state: HomeState, viewModel: HomeViewModel, roleHeld: Boolean, onRequestRole: () -> Unit) {
    val done by viewModel.onboardingDone.collectAsStateWithLifecycle()
    val usageAccess by viewModel.usageAccess.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var savedStep by rememberSaveable { mutableStateOf(OnboardingStep.WELCOME) }
    if (showOnboarding(done) && !state.onboardingDismissed) {
        // In this frame's apply: the layer is in the stack before anything of it is drawn.
        SideEffect { state.showOnboarding(from = savedStep) }
    }
    LaunchedEffect(state, done) {
        if (done == true && Layer.ONBOARDING in state.layers.layers) state.dismissOnboarding()
    }
    LaunchedEffect(state) {
        snapshotFlow { state.onboardingStep }.collect { if (Layer.ONBOARDING in state.layers.layers) savedStep = it }
    }
    val inStack by remember(state) { derivedStateOf { Layer.ONBOARDING in state.layers.layers } }
    if (!inStack) return
    val leaving = {
        if (declinesHomeRole(state.onboardingStep, roleHeld)) viewModel.markHomeRoleAsked()
    }
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val shown = state.onboardingProgress
                alpha = shown
                val scale = LEAVE_SCALE + (1f - LEAVE_SCALE) * shown
                scaleX = scale
                scaleY = scale
            }
            // Every touch is the flow's: nothing on home under it reacts.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
        color = onboardingSurface(),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        OnboardingFlow(
            step = state.onboardingStep,
            roleHeld = roleHeld,
            usageAccess = usageAccess,
            onNext = {
                leaving()
                state.onboardingNext()
            },
            onFinish = {
                leaving()
                state.dismissOnboarding()
                viewModel.finishOnboarding()
            },
            onRequestRole = onRequestRole,
            onOpenUsageAccess = {
                try {
                    context.startActivity(viewModel.usageAccessIntent())
                } catch (_: ActivityNotFoundException) {
                    viewModel.say(R.string.settings_no_app)
                }
            },
        )
    }
}

/** The scale the flow shrinks to as it fades away. */
private const val LEAVE_SCALE = 0.94f
