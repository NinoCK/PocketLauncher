package io.github.ninock.pocketlauncher.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.home.AppIcon

const val SCREEN_TIME_ACCESS_TAG = "screen_time_access"

/**
 * The screen-time card (L16): today's total screen time and the five apps with the most, each with a calm bar, from the
 * system's usage events. Without usage access it explains and its button opens the usage access settings (the flow the
 * launcher already uses for its recents); a tap on the card opens Digital Wellbeing when the phone has it, else those
 * same settings. Its source reads only while [active].
 */
@Composable
internal fun ScreenTimeCard(
    controller: PanelController,
    card: PanelCard,
    active: Boolean,
    onLongPress: (PanelCard, LayoutCoordinates) -> Unit,
    moves: List<CustomAccessibilityAction>,
) {
    val source = controller.sources.screenTime
    ConnectWhileShown(active, source, source::connect, source::disconnect)
    val state by source.state.collectAsStateWithLifecycle()
    PanelCardFrame(card, onLongPress, moves) {
        Column(Modifier.padding(CardPadding)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClickLabel = stringResource(R.string.panel_screen_time_open)) {
                        controller.run(Action.OpenScreenTime, R.string.settings_no_app)
                    },
            ) {
                CardHeading(painterResource(R.drawable.ic_hourglass), stringResource(R.string.panel_card_screen_time))
                when (val shown = state) {
                    ScreenTimeState.NoAccess -> Unit
                    is ScreenTimeState.Today -> Today(shown)
                    ScreenTimeState.Unreadable -> Note(stringResource(R.string.panel_screen_time_unreadable))
                    ScreenTimeState.Unknown -> Spacer(Modifier.height(8.dp))
                }
            }
            if (state == ScreenTimeState.NoAccess) {
                Note(stringResource(R.string.panel_screen_time_access_text))
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = { controller.run(Action.OpenUsageAccess, R.string.settings_no_app) },
                    modifier = Modifier.testTag(SCREEN_TIME_ACCESS_TAG),
                ) { Text(stringResource(R.string.panel_screen_time_access_button)) }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun Today(today: ScreenTimeState.Today) {
    Text(
        durationText(today.totalMillis),
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
    )
    if (today.top.isEmpty()) {
        Text(stringResource(R.string.panel_screen_time_none), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    // The bars are measured against the app with the most time.
    val longest = today.top.maxOf { it.millis }.coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (app in today.top) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.key, greyed = false, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(app.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(durationText(app.millis), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                        Box(Modifier.fillMaxWidth(app.millis.toFloat() / longest).height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
    }
}

/** [millis] as "2 h 14 min", "45 min", "3 h", or "less than a minute". */
@Composable
private fun durationText(millis: Long): String {
    val minutes = (millis / 60_000L).toInt()
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours > 0 && rest > 0 -> stringResource(R.string.screen_time_hours_minutes, hours, rest)
        hours > 0 -> stringResource(R.string.screen_time_hours, hours)
        minutes > 0 -> stringResource(R.string.screen_time_minutes, minutes)
        else -> stringResource(R.string.screen_time_under_a_minute)
    }
}

private val CardPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
