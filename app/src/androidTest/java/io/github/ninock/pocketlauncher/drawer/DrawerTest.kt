package io.github.ninock.pocketlauncher.drawer

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import io.github.ninock.pocketlauncher.home.HomeActivity
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

private fun hasTestTagStartingWith(prefix: String) =
    SemanticsMatcher("test tag starts with $prefix") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
    }

/**
 * The drawer on the real home window. [OwnerHomeGuard] wraps it: it marks the first-run flow finished (it would cover
 * home) and puts the owner's settings back afterwards.
 */
class DrawerTest {
    private val guard = OwnerHomeGuard()
    private val rule = createAndroidComposeRule<HomeActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    @Test fun swipeUpOpensDrawer_listsSettings_backCloses() {
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 10f) }
        rule.onNodeWithTag(DRAWER_TAG).assertIsDisplayed()
        // The grid exists only once the catalog has loaded.
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(DRAWER_GRID_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(DRAWER_GRID_TAG).performScrollToNode(hasTestTagStartingWith("app:com.android.settings/"))
        rule.onNode(hasTestTagStartingWith("app:com.android.settings/")).assertIsDisplayed()
        // Same path the system Back press takes; avoids an Espresso dependency.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithTag(DRAWER_TAG).assertIsNotDisplayed()
    }
}
