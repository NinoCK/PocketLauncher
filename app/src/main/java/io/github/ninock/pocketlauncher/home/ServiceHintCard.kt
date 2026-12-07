package io.github.ninock.pocketlauncher.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R

const val SERVICE_HINT_TAG = "service_hint"

/**
 * The one-time, in-tree hint shown when a gesture ([need]) needs the launcher's accessibility service and it is off:
 * what the service does, and a button to the accessibility settings ([onTurnOn]). Either answer hides it for good.
 */
@Composable
fun ServiceHintCard(need: ServiceNeed, onTurnOn: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth().testTag(SERVICE_HINT_TAG),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(MaterialShapes.Cookie6Sided.toShape())
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_accessibility),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    stringResource(
                        when (need) {
                            ServiceNeed.NOTIFICATIONS -> R.string.service_hint_title_notifications
                            ServiceNeed.LOCK -> R.string.service_hint_title_lock
                            ServiceNeed.QUICK_SETTINGS -> R.string.service_hint_title_quick_settings
                            ServiceNeed.RECENTS -> R.string.service_hint_title_recents
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(stringResource(R.string.service_hint_body), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.service_hint_dismiss)) }
                Button(onClick = onTurnOn) { Text(stringResource(R.string.service_hint_turn_on)) }
            }
        }
    }
}
