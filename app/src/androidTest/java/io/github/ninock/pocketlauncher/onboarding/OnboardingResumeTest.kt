package io.github.ninock.pocketlauncher.onboarding

import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.core.onboarding.OnboardingStep
import io.github.ninock.pocketlauncher.home.HomeActivity
import io.github.ninock.pocketlauncher.home.HomeRoleOverride
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.setup.SetupActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

private val app get() = ApplicationProvider.getApplicationContext<PocketLauncherApp>()

private fun storedStep(): OnboardingStep = runBlocking { app.graph.settings.flow(Prefs.OnboardingStep).first() }

private fun SemanticsNodeInteractionsProvider.shows(step: OnboardingStep): Boolean =
    onAllNodesWithTag(ONBOARDING_STEP_TAG_PREFIX + step.name).fetchSemanticsNodes().isNotEmpty()

/**
 * The owner's bug (H2): the flow was on its home-app step, PocketLauncher became the home app, and home came up with the
 * welcome again. The step is stored, so home opens where the flow was, and past the home-app step, which is done.
 */
class OnboardingResumeTest {
    private val guard = OwnerHomeGuard(onboarded = false, onboardingStep = OnboardingStep.HOME_APP)
    private val role = HomeRoleOverride(held = true)
    private val rule = createAndroidComposeRule<HomeActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(role).around(rule)

    @Test fun storedHomeAppStep_withTheRoleHeld_showsTheNextStep_notTheWelcome() {
        rule.waitUntil(10_000) { rule.shows(OnboardingStep.USAGE_ACCESS) }
        assertFalse("the welcome again", rule.shows(OnboardingStep.WELCOME))
        assertFalse("the home-app step, already done", rule.shows(OnboardingStep.HOME_APP))
        // Stored, so the setup screen and a later window open there too.
        rule.waitUntil(5_000) { storedStep() == OnboardingStep.USAGE_ACCESS }
    }
}

/** The role granted while home's flow shows its home-app step: back on home, the flow moves on by itself. */
class OnboardingRoleGrantTest {
    private val guard = OwnerHomeGuard(onboarded = false, onboardingStep = OnboardingStep.HOME_APP)
    private val role = HomeRoleOverride(held = false)
    private val rule = createAndroidComposeRule<HomeActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(role).around(rule)

    @Test fun theRoleGrantedOnTheHomeAppStep_movesOnByItself() {
        rule.waitUntil(10_000) { rule.shows(OnboardingStep.HOME_APP) }
        assertFalse(rule.shows(OnboardingStep.WELCOME))
        // The system's role screen covers home, the user grants the role, and home resumes (and checks it again).
        role.grant()
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitUntil(10_000) { rule.shows(OnboardingStep.USAGE_ACCESS) && !rule.shows(OnboardingStep.HOME_APP) }
        rule.waitUntil(5_000) { storedStep() == OnboardingStep.USAGE_ACCESS }
    }
}

/** The setup screen reads and writes the same stored step as home, so neither starts the other's flow over. */
class SetupResumeTest {
    private val guard = OwnerHomeGuard(onboarded = false, onboardingStep = OnboardingStep.HOME_APP)
    private val role = HomeRoleOverride(held = false)
    private val rule = createAndroidComposeRule<SetupActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(role).around(rule)

    @Test fun theSetupScreen_opensAtTheStoredStep_andStoresItsMoves() {
        rule.waitUntil(10_000) { rule.shows(OnboardingStep.HOME_APP) }
        assertFalse("the welcome again", rule.shows(OnboardingStep.WELCOME))
        // "Not now": on to usage access, stored for home to open at.
        rule.onNodeWithTag(ONBOARDING_NEXT_TAG).performClick()
        rule.waitUntil(5_000) { rule.shows(OnboardingStep.USAGE_ACCESS) && !rule.shows(OnboardingStep.HOME_APP) }
        rule.waitUntil(5_000) { storedStep() == OnboardingStep.USAGE_ACCESS }
    }
}
