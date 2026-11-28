package io.github.ninock.pocketlauncher.home

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.launch

class HomeActivity : ComponentActivity() {
    private var roleHeld by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        roleHeld = HomeRole.isHeld(this)
        val settings = (application as PocketLauncherApp).graph.settings
        setContent {
            PocketLauncherTheme {
                val scope = rememberCoroutineScope()
                // Starts as true so the card never flashes before DataStore has answered.
                val asked by settings.flow(Prefs.HomeRoleAsked).collectAsState(initial = true)
                val markAsked: () -> Unit = { scope.launch { settings.set(Prefs.HomeRoleAsked, true) } }
                val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                    roleHeld = it.resultCode == Activity.RESULT_OK || HomeRole.isHeld(this@HomeActivity)
                }
                Box(Modifier.fillMaxSize()) {
                    if (!roleHeld && !asked) {
                        RolePromptCard(
                            onMakeDefault = {
                                markAsked()
                                request.launch(HomeRole.requestIntent(this@HomeActivity))
                            },
                            onDismiss = markAsked,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(16.dp),
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The user may have changed the default home app in system settings.
        roleHeld = HomeRole.isHeld(this)
    }
}
