package io.github.ninock.pocketlauncher.focus

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import java.util.Date

/** Test tags of the dialog's buttons and of the search bar's Focus chip. */
const val FOCUS_OPEN_TAG = "focus_open"
const val FOCUS_NOT_NOW_TAG = "focus_not_now"
const val FOCUS_CHIP_TAG = "focus_chip"

/** [millis] as a time of day, in the phone's 12 or 24 hour style. */
@Composable
internal fun rememberClockText(millis: Long): String {
    val context = LocalContext.current
    return DateFormat.getTimeFormat(context).format(Date(millis))
}

/**
 * The calm dialog that opening an app Focus pauses shows (L16): "<App> is paused until 18:00", with *Open for 5
 * minutes*, which allows it and carries the open out through [onOpen], and *Not now*. Nothing is shown while no app is
 * being asked about.
 */
@Composable
fun FocusPausedDialog(focus: FocusState, onOpen: (FocusPrompt) -> Unit) {
    val prompt by focus.prompt.collectAsStateWithLifecycle()
    val asked = prompt ?: return
    val until = asked.untilMillis
    val title = if (until != null) {
        stringResource(R.string.focus_dialog_title_until, asked.label, rememberClockText(until))
    } else {
        stringResource(R.string.focus_dialog_title, asked.label)
    }
    AlertDialog(
        onDismissRequest = focus::dismissPrompt,
        title = { Text(title) },
        text = { Text(stringResource(R.string.focus_dialog_text)) },
        confirmButton = {
            TextButton(
                onClick = {
                    focus.allow(asked.key)
                    onOpen(asked)
                },
                modifier = Modifier.testTag(FOCUS_OPEN_TAG),
            ) { Text(stringResource(R.string.focus_dialog_open)) }
        },
        dismissButton = {
            TextButton(onClick = focus::dismissPrompt, modifier = Modifier.testTag(FOCUS_NOT_NOW_TAG)) {
                Text(stringResource(R.string.focus_dialog_not_now))
            }
        },
    )
}

/**
 * The small indicator on the search bar while focus is on: a ring icon and, when this stretch has an end, the time it
 * ends. A tap opens Settings › Focus (by [onClick]); a screen reader hears "Focus is on until 18:00".
 */
@Composable
fun RowScope.FocusChip(untilMillis: Long?, onClick: () -> Unit) {
    val time = untilMillis?.let { rememberClockText(it) }
    val description = if (time != null) stringResource(R.string.focus_chip_until, time) else stringResource(R.string.focus_chip)
    Row(
        Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            }
            .testTag(FOCUS_CHIP_TAG)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(R.drawable.ic_focus), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        if (time != null) Text(time, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
