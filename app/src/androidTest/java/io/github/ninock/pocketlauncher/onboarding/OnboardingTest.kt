package io.github.ninock.pocketlauncher.onboarding

import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.home.HomeActivity
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.ThemeMode
import io.github.ninock.pocketlauncher.home.HOME_DOCK_TAG
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import org.junit.Assert.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

private val app get() = ApplicationProvider.getApplicationContext<PocketLauncherApp>()

private fun onboardingDone(): Boolean = runBlocking { app.graph.settings.flow(Prefs.OnboardingDone).first() }

/**
 * The first-run flow on the real home window (spec §5.1), from a cleared flag: [OwnerHomeGuard] starts each test as a
 * fresh install would (the flow not yet finished) and puts the owner's own flag back afterwards with the rest of the
 * settings.
 */
class OnboardingTest {
    private val guard = OwnerHomeGuard(onboarded = false)
    private val rule = createAndroidComposeRule<HomeActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private fun shown(): Boolean = rule.onAllNodesWithTag(ONBOARDING_TAG).fetchSemanticsNodes().isNotEmpty()

    @Test fun showsOnAFreshInstall_skipEndsIt_andItDoesntComeBack() {
        rule.waitUntil(10_000) { shown() }
        rule.onNodeWithTag(ONBOARDING_SKIP_TAG).performClick()
        rule.waitUntil(5_000) { !shown() }
        rule.waitUntil(5_000) { onboardingDone() }
        // A new home window after completion: no flow.
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
        assertFalse("shown again after it was skipped", shown())
    }

    @Test fun inTheDarkTheme_theTextIsLightOnTheFlowsDarkSurface() {
        rule.waitUntil(10_000) { shown() }
        // The theme switches live; the guard puts the owner's theme back.
        runBlocking { check(app.graph.settings.set(Prefs.ThemeMode, ThemeMode.DARK)) }
        rule.waitForIdle()
        val title = rule.onNodeWithText(app.getString(R.string.onboarding_welcome_title)).captureToImage().toPixelMap()
        var lightest = 0f
        var darkest = 1f
        for (y in 0 until title.height) {
            for (x in 0 until title.width) {
                val l = title[x, y].luminance()
                if (l > lightest) lightest = l
                if (l < darkest) darkest = l
            }
        }
        // A dark background, and text light enough to read on it (black text was the bug).
        assertTrue("background $darkest", darkest < 0.2f)
        assertTrue("text $lightest", lightest > 0.6f)
    }

    @Test fun everyStep_leadsToTheNext_andTheLastFinishesIt() {
        rule.waitUntil(10_000) { shown() }
        // Welcome, the home-app step (done already, or "Not now"), usage access (allowed, or "Not now").
        repeat(3) {
            rule.onNodeWithTag(ONBOARDING_NEXT_TAG).performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithText(app.getString(R.string.onboarding_done_title)).assertExists()
        rule.onNodeWithTag(ONBOARDING_FINISH_TAG).performClick()
        rule.waitUntil(5_000) { !shown() }
        rule.waitUntil(5_000) { onboardingDone() }
    }

    @Test fun backGoesAStepBack_andHomeLeavesTheFlowWhereItIs() {
        rule.waitUntil(10_000) { shown() }
        rule.onNodeWithTag(ONBOARDING_NEXT_TAG).performClick()
        rule.waitForIdle()
        // Back: the welcome again, still in the flow.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.onboarding_welcome_title)).assertExists()
        // Back on the first step does nothing; nor does HOME pressed on home.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithTag(ONBOARDING_TAG).assertExists()
        rule.runOnUiThread {
            rule.activity.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setClass(rule.activity, HomeActivity::class.java),
            )
        }
        rule.waitForIdle()
        rule.onNodeWithTag(ONBOARDING_TAG).assertExists()
        assertFalse(onboardingDone())
    }
}

/** After the flow was finished, home opens without it. */
class OnboardedHomeTest {
    private val guard = OwnerHomeGuard(onboarded = true)
    private val rule = createAndroidComposeRule<HomeActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    @Test fun afterCompletion_theFlowDoesntShow() {
        // Home's dock is laid out only once the settings (the first-run flag among them) have loaded, so the flow
        // had every chance to show by then.
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(HOME_DOCK_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        assertTrue(onboardingDone())
        assertFalse(rule.onAllNodesWithTag(ONBOARDING_TAG).fetchSemanticsNodes().isNotEmpty())
    }
}
