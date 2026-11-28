package io.github.ninock.pocketlauncher.onboarding

import android.content.ActivityNotFoundException
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import io.github.ninock.pocketlauncher.core.onboarding.declinesHomeRole
import io.github.ninock.pocketlauncher.core.onboarding.resumeStep
import io.github.ninock.pocketlauncher.core.onboarding.showOnboarding
import io.github.ninock.pocketlauncher.core.onboarding.stepAfterRoleCheck
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.HomeViewModel

/**
 * The first-run flow over home, in the one window (spec §5.1, §6.2): the ONBOARDING layer, in the stack exactly while
 * its progress is above 0, like every other layer, and drawn only from the stack.
 * - It is pushed, at full size, in the very frame the stored flag and step are first known with the flag unset; the
 *   splash holds home back until it is in the stack, so home never shows first.
 * - It fades away once finished or skipped; a flow finished in the setup screen meanwhile closes it too.
 * - Its step is the one stored step the setup screen shares ([OnboardingStepStore]): it opens there, every move is
 *   stored, and a move made in the setup screen shows here. So a new window, task or process (a theme change, or the
 *   home role granted from the setup screen) never starts it over.
 * - Opened on the home-app step with the role now held, or with the role granted while that step shows, it moves on to
 *   the next step by itself.
 * - While it shows, nothing under it can be touched, home is hidden from screen readers, and the root's swipes stay
 *   off (a layer is open). Back goes a step back; HOME leaves it where it is.
 * - Leaving its home-app step without the role (Next, or Skip) counts as the role asked, so the in-home prompt doesn't
 *   ask again at once.
 * - It is a [Surface] in the theme's colours, so every text on it takes the theme's content colour.
 */
@Composable
fun OnboardingLayer(state: HomeState, viewModel: HomeViewModel, roleHeld: Boolean, onRequestRole: () -> Unit) {
    val done by viewModel.onboardingDone.collectAsStateWithLifecycle()
    val stored by viewModel.onboardingStep.collectAsStateWithLifecycle()
    val usageAccess by viewModel.usageAccess.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val storedStep = stored
    if (showOnboarding(done) && storedStep != null && !state.onboardingDismissed) {
        // In this frame's apply: the layer is in the stack before anything of it is drawn. Every step it moves to,
        // starting with this one, is stored.
        SideEffect {
            state.onOnboardingStep = viewModel::onboardingStepChanged
            state.showOnboarding(from = resumeStep(storedStep, roleHeld))
        }
    }
    DisposableEffect(state, viewModel) {
        state.onOnboardingStep = viewModel::onboardingStepChanged
        onDispose { state.onOnboardingStep = null }
    }
    LaunchedEffect(state, done) {
        if (done == true && Layer.ONBOARDING in state.layers.layers) state.dismissOnboarding()
    }
    // A move made in the setup screen meanwhile. This window's own moves reach the store at once, so what comes back
    // here is always the step already showing.
    LaunchedEffect(state, viewModel) {
        viewModel.onboardingStep.collect { step -> if (step != null) state.onboardingGoTo(step) }
    }
    // The role granted while the home-app step shows (the request's answer, or the check on every resume): on to the
    // next step.
    val heldBefore = remember { booleanArrayOf(roleHeld) }
    LaunchedEffect(state, roleHeld) {
        val was = heldBefore[0]
        heldBefore[0] = roleHeld
        state.onboardingGoTo(stepAfterRoleCheck(state.onboardingStep, was, roleHeld))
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
