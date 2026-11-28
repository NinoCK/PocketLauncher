package io.github.ninock.pocketlauncher.onboarding

import android.content.ActivityNotFoundException
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.home.Layer
import io.github.ninock.pocketlauncher.core.onboarding.showOnboarding
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel

/**
 * The first-run flow over home, in the one window (spec §5.1, §6.2): the ONBOARDING layer, in the stack exactly while
 * its progress is above 0, like every other layer. It opens at once, at full size, while the stored flag says the flow
 * hasn't been finished or skipped (the splash waits for that flag, so home never shows first), and fades away when it
 * is; a flow finished in the setup screen meanwhile closes it too. While it shows, nothing under it can be touched,
 * and the root's swipes stay off (a layer is open). Back goes a step back; HOME leaves it where it is.
 */
@Composable
fun OnboardingLayer(state: HomeState, viewModel: HomeViewModel, roleHeld: Boolean, onRequestRole: () -> Unit) {
    val done by viewModel.onboardingDone.collectAsStateWithLifecycle()
    val usageAccess by viewModel.usageAccess.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state, done) {
        when {
            showOnboarding(done) -> state.showOnboarding()
            done == true && Layer.ONBOARDING in state.layers.layers -> state.dismissOnboarding()
        }
    }
    val inStack by remember(state) { derivedStateOf { Layer.ONBOARDING in state.layers.layers } }
    // Drawn from the very first frame the flag is known to be unset, before the layer is pushed.
    val wanted = showOnboarding(done) && !state.onboardingDismissed
    if (!inStack && !wanted) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val shown = if (inStack) state.onboardingProgress else 1f
                alpha = shown
                val scale = LEAVE_SCALE + (1f - LEAVE_SCALE) * shown
                scaleX = scale
                scaleY = scale
            }
            .background(onboardingSurface())
            // Every touch is the flow's: nothing on home under it reacts.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) {
        OnboardingFlow(
            step = state.onboardingStep,
            roleHeld = roleHeld,
            usageAccess = usageAccess,
            onNext = state::onboardingNext,
            onFinish = {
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
