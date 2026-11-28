package io.github.ninock.pocketlauncher.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.onboarding.GrantState
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.core.onboarding.grantState

const val ONBOARDING_TAG = "onboarding"
const val ONBOARDING_NEXT_TAG = "onboarding_next"
const val ONBOARDING_SKIP_TAG = "onboarding_skip"
const val ONBOARDING_ROLE_TAG = "onboarding_role"
const val ONBOARDING_USAGE_TAG = "onboarding_usage"
const val ONBOARDING_FINISH_TAG = "onboarding_finish"

/** Test tag of the page a step shows: this prefix plus the step's name. */
const val ONBOARDING_STEP_TAG_PREFIX = "onboarding_step:"

/**
 * The first-run flow (spec §5.1), the same in home's window (as an in-tree layer) and in the setup screen: a welcome,
 * the home-app step (the system's role request; it reads as done when PocketLauncher already is the default home),
 * optional usage access, and a last step with the gestures to know. Every step but the last can be skipped, which ends
 * the flow; [onFinish] runs for both. [roleHeld] and [usageAccess] are the system's answers, checked again on resume.
 */
@Composable
fun OnboardingFlow(
    step: OnboardingStep,
    roleHeld: Boolean,
    usageAccess: Boolean?,
    onNext: () -> Unit,
    onFinish: () -> Unit,
    onRequestRole: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val shownProgress by animateFloatAsState(step.progress, motion.defaultSpatialSpec(), label = "onboardingProgress")
    Column(
        modifier
            .fillMaxSize()
            .testTag(ONBOARDING_TAG)
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            LinearWavyProgressIndicator(
                progress = { shownProgress },
                modifier = Modifier.weight(1f),
                // A still wave: nothing on this screen moves unless the user does something.
                waveSpeed = 0.dp,
            )
            if (step != OnboardingStep.DONE) {
                TextButton(onClick = onFinish, modifier = Modifier.padding(start = 8.dp).testTag(ONBOARDING_SKIP_TAG)) {
                    Text(stringResource(R.string.onboarding_skip))
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val slide = motion.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                val fade = motion.defaultEffectsSpec<Float>()
                (slideInHorizontally(slide) { if (forward) it / 4 else -it / 4 } + fadeIn(fade)) togetherWith
                    (slideOutHorizontally(slide) { if (forward) -it / 4 else it / 4 } + fadeOut(fade))
            },
            label = "onboardingStep",
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { shown ->
            StepPage(shown, roleHeld, usageAccess)
        }
        StepButtons(step, roleHeld, usageAccess, onNext, onFinish, onRequestRole, onOpenUsageAccess)
    }
}

@Composable
private fun StepPage(step: OnboardingStep, roleHeld: Boolean, usageAccess: Boolean?) {
    Column(
        Modifier.fillMaxSize().testTag(ONBOARDING_STEP_TAG_PREFIX + step.name).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        StepBadge(step)
        Spacer(Modifier.size(32.dp))
        val (title, body) = texts(step, roleHeld, usageAccess)
        Text(
            stringResource(title),
            style = MaterialTheme.typography.headlineMediumEmphasized,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.size(12.dp))
        Text(
            stringResource(body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        val granted = when (step) {
            OnboardingStep.HOME_APP -> grantState(roleHeld)
            OnboardingStep.USAGE_ACCESS -> grantState(usageAccess)
            else -> null
        }
        if (granted == GrantState.DONE) {
            Spacer(Modifier.size(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    stringResource(if (step == OnboardingStep.HOME_APP) R.string.onboarding_home_done else R.string.onboarding_usage_done),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        if (step == OnboardingStep.DONE) {
            Spacer(Modifier.size(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(R.string.onboarding_tip_drawer, R.string.onboarding_tip_panel, R.string.onboarding_tip_edit, R.string.onboarding_tip_settings)
                    .forEach { tip ->
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            Text(stringResource(tip), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
                        }
                    }
            }
        }
    }
}

/** The step's title and text, as string resources. */
private fun texts(step: OnboardingStep, roleHeld: Boolean, usageAccess: Boolean?): Pair<Int, Int> = when (step) {
    OnboardingStep.WELCOME -> R.string.onboarding_welcome_title to R.string.onboarding_welcome_text
    OnboardingStep.HOME_APP ->
        if (roleHeld) R.string.onboarding_home_held_title to R.string.onboarding_home_held_text
        else R.string.onboarding_home_title to R.string.onboarding_home_text
    OnboardingStep.USAGE_ACCESS ->
        if (usageAccess == true) R.string.onboarding_usage_held_title to R.string.onboarding_usage_text
        else R.string.onboarding_usage_title to R.string.onboarding_usage_text
    OnboardingStep.DONE -> R.string.onboarding_done_title to R.string.onboarding_done_text
}

@Composable
private fun StepButtons(
    step: OnboardingStep,
    roleHeld: Boolean,
    usageAccess: Boolean?,
    onNext: () -> Unit,
    onFinish: () -> Unit,
    onRequestRole: () -> Unit,
    onOpenUsageAccess: () -> Unit,
) {
    val height = ButtonDefaults.MediumContainerHeight
    val big = Modifier.fillMaxWidth().heightIn(min = height)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The step's own action (when its permission is still needed), then going on.
        val action: (Pair<Int, () -> Unit>)? = when {
            step == OnboardingStep.HOME_APP && !roleHeld -> R.string.onboarding_home_action to onRequestRole
            step == OnboardingStep.USAGE_ACCESS && usageAccess != true -> R.string.onboarding_usage_action to onOpenUsageAccess
            else -> null
        }
        val actionTag = if (step == OnboardingStep.HOME_APP) ONBOARDING_ROLE_TAG else ONBOARDING_USAGE_TAG
        if (action != null) {
            Button(
                onClick = action.second,
                shapes = ButtonDefaults.shapesFor(height),
                contentPadding = ButtonDefaults.contentPaddingFor(height),
                modifier = big.testTag(actionTag),
            ) { Text(stringResource(action.first), style = ButtonDefaults.textStyleFor(height)) }
            OutlinedButton(
                onClick = onNext,
                shapes = ButtonDefaults.shapesFor(height),
                contentPadding = ButtonDefaults.contentPaddingFor(height),
                modifier = big.testTag(ONBOARDING_NEXT_TAG),
            ) { Text(stringResource(R.string.onboarding_not_now), style = ButtonDefaults.textStyleFor(height)) }
        } else {
            val last = step == OnboardingStep.DONE
            Button(
                onClick = if (last) onFinish else onNext,
                shapes = ButtonDefaults.shapesFor(height),
                contentPadding = ButtonDefaults.contentPaddingFor(height),
                modifier = big.testTag(if (last) ONBOARDING_FINISH_TAG else ONBOARDING_NEXT_TAG),
            ) {
                Text(
                    stringResource(
                        when (step) {
                            OnboardingStep.WELCOME -> R.string.onboarding_start
                            OnboardingStep.DONE -> R.string.onboarding_finish
                            else -> R.string.onboarding_next
                        },
                    ),
                    style = ButtonDefaults.textStyleFor(height),
                )
            }
        }
    }
}

/**
 * The step's badge: its icon on an Expressive shape that morphs into the next step's shape as the flow moves on
 * (a one-off spring, never a running animation).
 */
@Composable
private fun StepBadge(step: OnboardingStep) {
    var from by remember { mutableStateOf(step) }
    var to by remember { mutableStateOf(step) }
    val progress = remember { Animatable(1f) }
    val spring = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(step) {
        if (step != to) {
            from = to
            to = step
            progress.snapTo(0f)
            progress.animateTo(1f, spring)
        }
    }
    val morph = remember(from, to) { Morph(shapeOf(from), shapeOf(to)) }
    val welcome = to == OnboardingStep.WELCOME
    val fill = if (welcome) colorResource(R.color.splash_background) else MaterialTheme.colorScheme.primaryContainer
    val path = remember { Path() }
    val matrix = remember { Matrix() }
    Box(
        Modifier
            .size(BadgeSize)
            .drawBehind {
                path.rewind()
                morph.toPath(progress.value, path)
                matrix.reset()
                matrix.scale(size.width, size.height)
                path.transform(matrix)
                drawPath(path, fill)
            },
        contentAlignment = Alignment.Center,
    ) {
        if (welcome) {
            // The launcher's own icon, as on the home screen it came from.
            Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(BadgeSize))
        } else {
            Icon(iconOf(to), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(64.dp))
        }
    }
}

@Composable
private fun iconOf(step: OnboardingStep): ImageVector = when (step) {
    OnboardingStep.HOME_APP -> Icons.Rounded.Home
    OnboardingStep.USAGE_ACCESS -> ImageVector.vectorResource(R.drawable.ic_apps)
    else -> Icons.Rounded.Check
}

private fun shapeOf(step: OnboardingStep): RoundedPolygon = when (step) {
    OnboardingStep.WELCOME -> MaterialShapes.Cookie9Sided
    OnboardingStep.HOME_APP -> MaterialShapes.Clover4Leaf
    OnboardingStep.USAGE_ACCESS -> MaterialShapes.Sunny
    OnboardingStep.DONE -> MaterialShapes.Cookie4Sided
}.normalized()

private val BadgeSize = 168.dp

/** The flow's surface colour, opaque over home and the wallpaper. */
@Composable
internal fun onboardingSurface(): Color = MaterialTheme.colorScheme.surfaceContainerLowest
