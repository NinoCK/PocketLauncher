package io.github.ninock.pocketlauncher.settings

import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.home.OwnerHomeGuard
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.ThemeMode
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/** How settings is reached (`Action.OpenSettings(section)`'s intent) and how its theme settings apply live. */
class SettingsEntryTest {
    @get:Rule val rule = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<PocketLauncherApp>()

    private fun launchAt(section: SettingsSection?): ActivityScenario<SettingsActivity> =
        // The scenario manages the task itself, so the intent's own task flags are dropped.
        ActivityScenario.launch(Intent(SettingsActivity.intent(app, section)).setFlags(0))

    @Test fun intent_carriesTheSection_andUnknownNamesOpenTheRoot() {
        assertEquals(SettingsSection.ABOUT, SettingsActivity.sectionOf(SettingsActivity.intent(app, SettingsSection.ABOUT)))
        assertNull(SettingsActivity.sectionOf(SettingsActivity.intent(app, null)))
        assertNull(SettingsActivity.sectionOf(Intent().putExtra(SettingsActivity.EXTRA_SECTION, "NOPE")))
    }

    @Test fun openSettingsAtASection_showsThatSection() {
        launchAt(SettingsSection.ABOUT).use {
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(SETTING_TAG_PREFIX + "version")).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun openSettingsAtPanel_showsThePanelSection() {
        launchAt(SettingsSection.PANEL).use {
            rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag(SETTING_TAG_PREFIX + "panel_mode")).fetchSemanticsNodes().isNotEmpty() }
        }
    }
}

/**
 * Theme mode switches the theme in place: the composition follows the setting, nothing is recreated. It changes the
 * owner's real theme setting, so [OwnerHomeGuard] wraps it and puts the owner's settings back whatever happens.
 */
class ThemeSettingsTest {
    private val guard = OwnerHomeGuard()
    private val rule = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(guard).around(rule)

    private val settings = ApplicationProvider.getApplicationContext<PocketLauncherApp>().graph.settings

    @Test fun themeMode_switchesTheThemeLive() {
        var darkSurface: Boolean? = null
        rule.setContent {
            val theme = rememberUserTheme()
            PocketLauncherTheme(darkTheme = theme.dark, accent = theme.accent, font = theme.font) {
                darkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            }
        }
        runBlocking { settings.set(Prefs.ThemeMode, ThemeMode.DARK) }
        rule.waitUntil(5_000) { darkSurface == true }
        runBlocking { settings.set(Prefs.ThemeMode, ThemeMode.LIGHT) }
        rule.waitUntil(5_000) { darkSurface == false }
    }
}
