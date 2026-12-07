package io.github.ninock.pocketlauncher.setup

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.core.onboarding.declinesHomeRole
import io.github.ninock.pocketlauncher.core.onboarding.resumeStep
import io.github.ninock.pocketlauncher.core.onboarding.setupHandsOver
import io.github.ninock.pocketlauncher.home.HomeRole
import io.github.ninock.pocketlauncher.onboarding.OnboardingFlow
import io.github.ninock.pocketlauncher.onboarding.onboardingSurface
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.settings.SettingsActivity
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.applySystemBars
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

const val SETUP_SETTINGS_TAG = "setup_settings"

/**
 * The only entry in other launchers' app lists. Until the first-run flow has been finished or skipped it shows that
 * flow (spec §5.1, the same one home shows, at the same stored step); after that, a short screen that requests the
 * home role or goes home, and leads to the settings.
 *
 * Once PocketLauncher holds the home role, an unfinished flow is handed over to home: its step is stored (moved past
 * the home-app step, which is done), home is brought up, and this screen finishes. So becoming the home app never
 * leaves two copies of the flow, and home goes on from where the user was instead of the welcome.
 */
class SetupActivity : ComponentActivity() {
    private var held by mutableStateOf(false)
    private var usageAccess by mutableStateOf<Boolean?>(null)
    private var handedOver = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        held = HomeRole.isHeld(this)
        val graph = (application as PocketLauncherApp).graph
        setContent {
            val theme = rememberUserTheme()
            LaunchedEffect(theme.dark) { applySystemBars(theme.dark) }
            PocketLauncherTheme(darkTheme = theme.dark, accent = theme.accent, font = theme.font) {
                val doneFlow = remember(graph) { graph.settings.flow(Prefs.OnboardingDone) }
                val done by doneFlow.collectAsState(initial = null)
                val stored by graph.onboarding.step.collectAsState()
                val step = stored
                val handsOver = setupHandsOver(done, held)
                LaunchedEffect(handsOver, step) {
                    if (handsOver && step != null) handOver(graph, step)
                }
                when {
                    done == true -> SetupScreen(
                        held = held,
                        onFinish = { finish() },
                        onSettings = { startActivity(SettingsActivity.intent(this)) },
                    )
                    done == false && step != null && !handsOver ->
                        SetupFlow(graph, step, held, usageAccess, onRoleResult = { held = HomeRole.isHeld(this) }, onDone = ::afterFlow)
                    // Loading, or on its way home.
                    else -> Surface(Modifier.fillMaxSize(), color = onboardingSurface()) {}
                }
            }
        }
    }

    /** The flow goes on in home, at [stored] (past the home-app step, now done); this screen's part is over. */
    private fun handOver(graph: AppGraph, stored: OnboardingStep) {
        if (handedOver) return
        handedOver = true
        graph.onboarding.moveTo(resumeStep(stored, roleHeld = true))
        HomeRole.goHome(this)
        finish()
    }

    /** The flow ended: with the home role, straight to the home screen; without it, the setup screen offers it. */
    private fun afterFlow() {
        if (HomeRole.isHeld(this)) {
            HomeRole.goHome(this)
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        held = HomeRole.isHeld(this)
        val usage = (application as PocketLauncherApp).graph.systemUsage
        lifecycleScope.launch(Dispatchers.IO) {
            val allowed = runCatching { usage.hasAccess() }.getOrDefault(false)
            launch(Dispatchers.Main) { usageAccess = allowed }
        }
    }
}

/**
 * The first-run flow in the setup screen's own window, at [step], the stored step home shares: every move is stored.
 * Back goes a step back, and leaves from the first.
 */
@Composable
private fun SetupFlow(
    graph: AppGraph,
    step: OnboardingStep,
    held: Boolean,
    usageAccess: Boolean?,
    onRoleResult: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onRoleResult() }
    val failed = stringResource(R.string.home_save_failed)
    val noApp = stringResource(R.string.settings_no_app)
    BackHandler(enabled = step.previous != null) { step.previous?.let(graph.onboarding::moveTo) }
    // Leaving the home-app step without the role: the in-home prompt won't ask again at once.
    val leaving = {
        if (declinesHomeRole(step, held)) scope.launch { graph.settings.set(Prefs.HomeRoleAsked, true) }
    }
    Surface(Modifier.fillMaxSize(), color = onboardingSurface(), contentColor = MaterialTheme.colorScheme.onSurface) {
        OnboardingFlow(
            step = step,
            roleHeld = held,
            usageAccess = usageAccess,
            onNext = {
                leaving()
                step.next?.let(graph.onboarding::moveTo)
            },
            onFinish = {
                leaving()
                scope.launch {
                    if (graph.settings.set(Prefs.OnboardingDone, true)) onDone() else Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
                }
            },
            onRequestRole = {
                scope.launch { graph.settings.set(Prefs.HomeRoleAsked, true) }
                request.launch(HomeRole.requestIntent(context))
            },
            onOpenUsageAccess = {
                try {
                    context.startActivity(graph.systemUsage.accessSettingsIntent())
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, noApp, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

@Composable
private fun SetupScreen(held: Boolean, onFinish: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) {
            HomeRole.goHome(context)
            onFinish()
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmallEmphasized)
            Text(stringResource(R.string.setup_tagline), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = {
                if (held) HomeRole.goHome(context) else request.launch(HomeRole.requestIntent(context))
            }) {
                Text(stringResource(if (held) R.string.setup_go_home else R.string.setup_set_default))
            }
            if (held) {
                FilledTonalButton(onClick = onSettings, modifier = Modifier.testTag(SETUP_SETTINGS_TAG)) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.setup_settings))
                }
            }
        }
    }
}
