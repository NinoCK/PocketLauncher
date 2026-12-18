package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R

/** Test tag of the Google Discover page's Open button (L21). */
const val PANEL_GOOGLE_OPEN_TAG = "panel_google_open"

/**
 * L21: Google's Discover as a page of our panel, while the Google app won't give PocketLauncher its overlay. Google's
 * Discover screen opens over it as soon as the panel rests on it (`PanelLayer`); this is what shows meanwhile, with a
 * button that opens it again ([onOpen]) should it not have.
 */
@Composable
internal fun GoogleDiscoverPage(onOpen: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(
                painterResource(R.drawable.ic_search_web),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.size(16.dp))
            Text(
                stringResource(R.string.panel_page_google),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.panel_google_screen_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(24.dp))
            FilledTonalButton(onClick = onOpen, modifier = Modifier.testTag(PANEL_GOOGLE_OPEN_TAG)) {
                Text(stringResource(R.string.panel_google_open))
            }
        }
    }
}
