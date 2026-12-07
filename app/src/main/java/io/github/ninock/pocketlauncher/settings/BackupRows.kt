package io.github.ninock.pocketlauncher.settings

import android.content.ActivityNotFoundException
import android.icu.text.ListFormatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.backup.BACKUP_MIME_TYPE
import io.github.ninock.pocketlauncher.backup.RestoreSummary
import io.github.ninock.pocketlauncher.backup.backupFileName
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

/** Settings row ids of Backup & restore's two rows (L2), also their test tags after [SETTING_TAG_PREFIX]. */
internal const val BACKUP_ROW = "backup_create"
internal const val RESTORE_ROW = "backup_restore"

/** The section's view model, shared by its two rows. */
@Composable
private fun backupViewModel(): BackupViewModel {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    return viewModel { BackupViewModel(graph.backups) }
}

/** Passes [vm]'s outcomes to the settings screen's snackbar while this row is shown. */
@Composable
private fun ToldOutcomes(vm: BackupViewModel) {
    val settings = LocalSettingsViewModel.current
    LaunchedEffect(vm, settings) { vm.messages.collect(settings::say) }
}

/**
 * Settings › Backup & restore › Back up (L2): the system's file picker creates the file (`ACTION_CREATE_DOCUMENT`,
 * offered as `PocketLauncher-<date>.plbackup`), and the backup is written into it.
 */
@Composable
internal fun BackUpCell(shapes: ListItemShapes, highlighted: Boolean) {
    val vm = backupViewModel()
    val settings = LocalSettingsViewModel.current
    val state by vm.state.collectAsStateWithLifecycle()
    ToldOutcomes(vm)
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE)) { uri ->
        uri?.let(vm::backUp)
    }
    SegmentedListItem(
        onClick = {
            try {
                create.launch(backupFileName(LocalDate.now()))
            } catch (_: ActivityNotFoundException) {
                settings.say(R.string.settings_no_app)
            }
        },
        enabled = state == BackupViewModel.State.Idle,
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + BACKUP_ROW),
        supportingContent = { Text(stringResource(R.string.backup_create_summary)) },
        trailingContent = if (state == BackupViewModel.State.Saving) ({ LoadingIndicator(Modifier.size(24.dp)) }) else null,
        colors = rowColors(highlighted),
    ) { Text(stringResource(R.string.backup_create)) }
}

/**
 * Settings › Backup & restore › Restore (L2): the system's file picker opens a file (`ACTION_OPEN_DOCUMENT`; any type,
 * since a backup has none of its own), which is checked and planned, and its summary asks to confirm before anything
 * is replaced.
 */
@Composable
internal fun RestoreCell(shapes: ListItemShapes, highlighted: Boolean) {
    val vm = backupViewModel()
    val settings = LocalSettingsViewModel.current
    val state by vm.state.collectAsStateWithLifecycle()
    ToldOutcomes(vm)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::open) }
    SegmentedListItem(
        onClick = {
            try {
                open.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                settings.say(R.string.settings_no_app)
            }
        },
        enabled = state == BackupViewModel.State.Idle,
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + RESTORE_ROW),
        supportingContent = { Text(stringResource(R.string.backup_restore_summary)) },
        trailingContent = if (state == BackupViewModel.State.Reading) ({ LoadingIndicator(Modifier.size(24.dp)) }) else null,
        colors = rowColors(highlighted),
    ) { Text(stringResource(R.string.backup_restore)) }
    when (val current = state) {
        is BackupViewModel.State.Confirm -> RestoreDialog(current.restore.summary, running = false, onConfirm = vm::confirm, onDismiss = vm::dismiss)
        is BackupViewModel.State.Restoring -> RestoreDialog(current.restore.summary, running = true, onConfirm = {}, onDismiss = {})
        else -> Unit
    }
}

/**
 * The restore's confirmation (L2): when the backup was made, what it brings back, what it leaves out (apps and widgets
 * not installed here, items of a work profile this phone lacks), and that it replaces home, the panel's cards and the
 * settings, after a snapshot. While it runs, its buttons wait.
 */
@Composable
private fun RestoreDialog(summary: RestoreSummary, running: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val made = remember(summary.createdAt) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(summary.createdAt)) }
    val list = remember { ListFormatter.getInstance() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_restore_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.backup_restore_made, made, summary.appVersionName))
                Text(
                    stringResource(
                        R.string.backup_restore_counts,
                        pluralStringResource(R.plurals.backup_pages, summary.pages, summary.pages),
                        pluralStringResource(R.plurals.backup_apps, summary.apps, summary.apps),
                        pluralStringResource(R.plurals.backup_widgets, summary.widgets, summary.widgets),
                    ),
                )
                if (summary.widgets > 0) Text(stringResource(R.string.backup_restore_widgets_note))
                if (summary.appsLeftOut.isNotEmpty()) {
                    Text(stringResource(R.string.backup_restore_apps_left_out, list.format(summary.appsLeftOut)))
                }
                if (summary.widgetsLeftOut.isNotEmpty()) {
                    Text(stringResource(R.string.backup_restore_widgets_left_out, list.format(summary.widgetsLeftOut)))
                }
                if (summary.fromMissingProfile > 0) {
                    Text(pluralStringResource(R.plurals.backup_restore_no_work_profile, summary.fromMissingProfile, summary.fromMissingProfile))
                }
                Text(stringResource(R.string.backup_restore_replaces))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !running) {
                if (running) LoadingIndicator(Modifier.size(24.dp)) else Text(stringResource(R.string.backup_restore_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !running) { Text(stringResource(R.string.settings_cancel)) }
        },
    )
}
