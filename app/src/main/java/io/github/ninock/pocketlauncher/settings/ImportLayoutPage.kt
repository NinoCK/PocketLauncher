package io.github.ninock.pocketlauncher.settings

import android.icu.text.ListFormatter
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import io.github.ninock.pocketlauncher.core.importing.ImportPlan
import io.github.ninock.pocketlauncher.core.importing.SourceLauncher
import io.github.ninock.pocketlauncher.importing.ImportState
import io.github.ninock.pocketlauncher.importing.LayoutImportModel

/**
 * L3: Settings › Home › Import from another launcher. The user picks a Nova Launcher or Lawnchair backup; the page
 * shows what it holds and what comes over (pages, apps, folders), what doesn't (apps not installed here, widgets to add
 * again, anything left out), and only then offers to replace home with it.
 */
@Composable
internal fun ImportLayoutPage(padding: PaddingValues) {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val settings = LocalSettingsViewModel.current
    val model = viewModel { LayoutImportModel(graph) }
    val state by model.state.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.read(uri, settings.previewGeometry.value)
    }
    val importing = (state as? ImportState.Ready)?.importing == true
    LazyColumn(
        modifier = Modifier.testTag(SETTINGS_LIST_TAG),
        contentPadding = listPadding(padding),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        item(key = "intro") { Note(stringResource(R.string.import_intro), Modifier.padding(bottom = 12.dp)) }
        item(key = "choose") {
            SegmentedListItem(
                // Backups have extensions no MIME type stands for, so every file is offered and the reader decides.
                onClick = { pick.launch(arrayOf("*/*")) },
                enabled = !importing,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                supportingContent = { Text(stringResource(R.string.import_choose_summary)) },
                colors = rowColors(highlighted = false),
            ) { Text(stringResource(R.string.import_choose)) }
        }
        when (val now = state) {
            ImportState.Idle -> Unit
            ImportState.Reading -> item(key = "reading") {
                SegmentedListItem(
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                    leadingContent = { LoadingIndicator(Modifier.size(24.dp)) },
                    colors = rowColors(highlighted = false),
                ) { Text(stringResource(R.string.import_reading)) }
            }
            is ImportState.Failed -> item(key = "failed") { Outcome(stringResource(now.message), error = true) }
            is ImportState.Ready -> {
                item(key = "preview") { Preview(now.plan) }
                item(key = "replace") { Replace(now, onReplace = model::import) }
            }
            ImportState.Done -> item(key = "done") { Outcome(stringResource(R.string.import_done), error = false) }
        }
    }
}

/** The preview: where the backup comes from, then what comes over and what doesn't, as one group of rows. */
@Composable
private fun Preview(plan: ImportPlan) {
    val source = stringResource(
        when (plan.source) {
            SourceLauncher.NOVA -> R.string.import_source_nova
            SourceLauncher.LAWNCHAIR -> R.string.import_source_lawnchair
        },
    )
    val grid = plan.metadata.grid
    val rows = buildList {
        add(Fact(R.string.import_from, if (grid == null) source else stringResource(R.string.import_from_grid, source, grid.columns, grid.rows)))
        add(Fact(R.string.import_pages, plan.pages.toString()))
        add(Fact(R.string.import_apps, plan.apps.toString()))
        if (plan.folders > 0) add(Fact(R.string.import_folders, plan.folders.toString()))
        if (plan.notInstalled.isNotEmpty()) add(Fact(R.string.import_not_installed, namesOf(plan.notInstalled), R.string.import_not_installed_note))
        if (plan.widgets.isNotEmpty()) add(Fact(R.string.import_widgets, namesOf(plan.widgets), R.string.import_widgets_note))
        if (plan.leftOut.isNotEmpty()) add(Fact(R.string.import_left_out, namesOf(plan.leftOut), R.string.import_left_out_note))
    }
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        GroupHeader(R.string.import_preview, first = false)
        rows.forEachIndexed { index, fact ->
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = index, count = rows.size),
                supportingContent = {
                    Column {
                        Text(fact.value)
                        fact.note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                    }
                },
                colors = rowColors(highlighted = false),
            ) { Text(stringResource(fact.title)) }
        }
    }
}

/** One row of the preview: [title] over [value], with a [note] below when it needs explaining. */
private class Fact(@param:StringRes val title: Int, val value: String, @param:StringRes val note: Int? = null)

/** The button that replaces home, what it does, and why it didn't when it was refused. */
@Composable
private fun Replace(ready: ImportState.Ready, onReplace: () -> Unit) {
    val possible = ready.plan.hasItems
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!possible) Note(stringResource(R.string.import_nothing))
        Button(onClick = onReplace, enabled = possible && !ready.importing, modifier = Modifier.fillMaxWidth()) {
            if (ready.importing) LoadingIndicator(Modifier.size(24.dp)) else Text(stringResource(R.string.import_replace))
        }
        Note(stringResource(R.string.import_replace_note))
        if (ready.failed) Text(stringResource(R.string.import_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp))
    }
}

/** How reading or importing ended: a single row, in the error colour when it failed. */
@Composable
private fun Outcome(text: String, error: Boolean) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        colors = rowColors(highlighted = false),
    ) { Text(text, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 16.dp),
    )
}

/** [names] as a list in the language's own way ("A, B and C"), the first [MAX_NAMES] of them, then how many more. */
@Composable
private fun namesOf(names: List<String>): String {
    val shown = names.take(MAX_NAMES)
    val more = names.size - shown.size
    val parts = if (more > 0) shown + pluralStringResource(R.plurals.import_more, more, more) else shown
    return remember(parts) { ListFormatter.getInstance().format(parts) }
}

/** The most names a preview row lists. */
private const val MAX_NAMES = 20
