package io.github.ninock.pocketlauncher.settings

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.applySystemBars
import io.github.ninock.pocketlauncher.ui.theme.applyWindowBackground
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme

/**
 * The settings screen (spec §5.7), in its own task with a normal opaque window, edge to edge. It is a separate window
 * from home, so ordinary dialogs are fine here. Opened by `Action.OpenSettings(section)` through [intent], from the
 * setup screen, and by the system's "app settings" link (`APPLICATION_PREFERENCES`).
 */
class SettingsActivity : ComponentActivity() {
    private val viewModel: SettingsViewModel by viewModels {
        viewModelFactory { initializer { SettingsViewModel((application as PocketLauncherApp).graph) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The bars' icons are right from the first frame when the theme settings are already loaded (home loads them).
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val stored = (application as PocketLauncherApp).graph.theme.value
        val dark = stored?.mode?.isDark(systemDark) ?: systemDark
        applySystemBars(dark = dark)
        // The window behind the first frame follows a forced light or dark theme too, not the system's night mode.
        applyWindowBackground(dark, stored?.accent ?: Prefs.AccentColor.default)
        val start = sectionOf(intent)
        setContent {
            val theme = rememberUserTheme()
            LaunchedEffect(theme.dark) { applySystemBars(theme.dark) }
            LaunchedEffect(theme) { applyWindowBackground(theme.dark, theme.accent) }
            PocketLauncherTheme(darkTheme = theme.dark, accent = theme.accent, font = theme.font) {
                SettingsApp(viewModel, startSection = start, onExit = ::finish)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // PocketSearch, usage access and the wallpaper may have changed while away.
        viewModel.refresh()
    }

    companion object {
        /** The [SettingsSection] name to open at; absent or unknown opens the root. */
        const val EXTRA_SECTION = "io.github.ninock.pocketlauncher.extra.SETTINGS_SECTION"

        /**
         * Opens settings at [section] (the root when null) as a fresh task, so an older settings screen left in recents
         * never shows instead.
         */
        fun intent(context: Context, section: SettingsSection? = null): Intent =
            Intent(context, SettingsActivity::class.java)
                .putExtra(EXTRA_SECTION, section?.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

        fun sectionOf(intent: Intent?): SettingsSection? {
            val name = intent?.getStringExtra(EXTRA_SECTION) ?: return null
            return SettingsSection.entries.firstOrNull { it.name == name }
        }
    }
}
