package io.github.ninock.pocketlauncher.setup

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.home.HomeRole
import io.github.ninock.pocketlauncher.settings.SettingsActivity
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.applySystemBars
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme

const val SETUP_SETTINGS_TAG = "setup_settings"

/**
 * The only entry in other launchers' app lists: explains the app and requests the home role. Once the role is held it
 * also leads to the settings screen.
 */
class SetupActivity : ComponentActivity() {
    private var held by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        held = HomeRole.isHeld(this)
        setContent {
            val theme = rememberUserTheme()
            LaunchedEffect(theme.dark) { applySystemBars(theme.dark) }
            PocketLauncherTheme(darkTheme = theme.dark, dynamicColor = theme.dynamicColor) {
                SetupScreen(
                    held = held,
                    onFinish = { finish() },
                    onSettings = { startActivity(SettingsActivity.intent(this)) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        held = HomeRole.isHeld(this)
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
