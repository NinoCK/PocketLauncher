package io.github.ninock.pocketlauncher.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.prefs.Setting

/** Test tag of a row's main list item: this prefix plus the row id. A choice's options add ":<index>". */
const val SETTING_TAG_PREFIX = "setting:"

/** Test tag of a slider row's slider: this prefix plus the row id. */
const val SLIDER_TAG_PREFIX = "slider:"

/** What a row can ask of the screen around it. */
class SettingsHost(val open: (SettingsTarget) -> Unit)

val LocalSettingsHost = staticCompositionLocalOf<SettingsHost> { error("No SettingsHost provided") }

/**
 * One entry of a section's list: a row takes one, or two for a choice (its title, then its options). An entry draws
 * [items] grouped list items (a choice's options are several, in one radio group); [content] gets the shape of each,
 * by its index within the entry, so the group's rounded corners fall right.
 */
internal class RowCell(
    val key: String,
    val rowId: String,
    val items: Int = 1,
    val content: @Composable (shapeOf: @Composable (Int) -> ListItemShapes) -> Unit,
)

/**
 * The list items [row] is drawn as. [highlighted] marks the row a search result led to. A row's stored value is read
 * inside its items' content, so a change recomposes that item, not the section.
 */
@Composable
internal fun cellsOf(row: SettingRow, highlighted: Boolean): List<RowCell> = when (row) {
    is SwitchRow -> listOf(RowCell(row.id, row.id) { SwitchCell(row, it(0), highlighted) })
    is SliderRow -> listOf(RowCell(row.id, row.id) { SliderCell(row, it(0), highlighted) })
    is ChoiceRow<*> -> choiceCells(row, highlighted)
    is NavRow -> listOf(RowCell(row.id, row.id) { NavCell(row, it(0), highlighted) })
    is InfoRow -> listOf(RowCell(row.id, row.id) { InfoCell(row, it(0), highlighted) })
    is CustomRow -> row.cells().map { cell -> RowCell("${row.id}:${cell.key}", row.id) { cell.content(it(0), highlighted) } }
}

/** The stored value of [setting], or null until it has loaded. */
@Composable
internal fun <T> rememberStored(setting: Setting<T>): T? {
    val vm = LocalSettingsViewModel.current
    val flow = remember(vm, setting) { vm.store.flow(setting) }
    val value by flow.collectAsStateWithLifecycle(initialValue = null)
    return value
}

/** Row colours: the grouped-card surface, tinted for a moment when a search result led here. */
@Composable
internal fun rowColors(highlighted: Boolean): ListItemColors {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (highlighted) scheme.secondaryContainer else scheme.surfaceBright,
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "rowHighlight",
    )
    return ListItemDefaults.segmentedColors(containerColor = container)
}

@Composable
private fun SwitchCell(row: SwitchRow, shapes: ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    val stored = rememberStored(row.setting)
    val checked = stored ?: row.setting.default
    SegmentedListItem(
        checked = checked,
        onCheckedChange = { vm.set(row.setting, it) },
        shapes = shapes,
        enabled = stored != null,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + row.id),
        supportingContent = row.summary?.let { { Text(stringResource(it)) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = stored != null) },
        colors = rowColors(highlighted),
    ) { Text(stringResource(row.title)) }
}

/**
 * A slider row. A setting with an Auto value (the home grid's columns and rows, the dock's slots) doesn't put Auto on
 * the slider, where its left end read as the smallest value (I4): the slider runs over the values alone, smallest on
 * the left, its thumb on what Auto stands for now while Auto is on, and an Auto chip beside the value turns it on
 * (moving the slider picks a value of its own and turns it off).
 */
@Composable
private fun SliderCell(row: SliderRow, shapes: ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    val stored = rememberStored(row.setting)
    val drafts by vm.drafts.collectAsStateWithLifecycle()
    val value = drafts[row.setting.key] ?: stored ?: row.setting.default
    // One scale (and so one slider state) per row: IntScale compares by identity.
    val scale = remember(row.scale) { row.scale.withoutAuto() }
    val hasAuto = row.scale.auto != null
    val resolved = row.resolved?.invoke()
    val shown = scale.positionOf(row.scale.shownValue(value, resolved)).toFloat()
    val slider = remember(scale) {
        SliderState(value = shown, steps = scale.steps, trackRange = 0f..scale.lastPosition.toFloat())
    }
    // While the finger is down the slider follows it; otherwise it follows the stored (or drafted) value.
    var dragging by remember { mutableStateOf(false) }
    SideEffect { if (!dragging && slider.value != shown) slider.value = shown }
    val label = row.valueLabel(value)
    SegmentedListItem(
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + row.id),
        colors = rowColors(highlighted),
        supportingContent = {
            Column {
                row.summary?.let { Text(stringResource(it)) }
                Slider(
                    state = slider,
                    onValueChange = { position ->
                        dragging = true
                        slider.value = position
                        // Each stop the finger passes is a draft: shown and previewed, not stored.
                        vm.draft(row.setting, scale.valueAt(position))
                    },
                    onValueChangeFinished = {
                        dragging = false
                        vm.commit(row.setting)
                    },
                    enabled = stored != null,
                    modifier = Modifier
                        .testTag(SLIDER_TAG_PREFIX + row.id)
                        .semantics { stateDescription = label },
                )
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(row.title), Modifier.weight(1f))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            val auto = row.scale.auto
            if (hasAuto && auto != null) {
                val isAuto = row.scale.isAuto(value)
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = isAuto,
                    // Auto on; tapped again, it keeps the value Auto stands for now as a value of its own.
                    onClick = { vm.set(row.setting, if (isAuto) scale.valueAt(shown) else auto) },
                    label = { Text(stringResource(R.string.settings_value_auto)) },
                    enabled = stored != null,
                    modifier = Modifier.testTag(SLIDER_AUTO_TAG_PREFIX + row.id),
                )
            }
        }
    }
}

/** Test tag of a slider row's Auto chip: this prefix plus the row id. */
const val SLIDER_AUTO_TAG_PREFIX = "slider_auto:"

@Suppress("UNCHECKED_CAST")
@Composable
private fun choiceCells(row: ChoiceRow<*>, highlighted: Boolean): List<RowCell> = typedChoiceCells(row as ChoiceRow<Any?>, highlighted)

@Composable
private fun <T> typedChoiceCells(row: ChoiceRow<T>, highlighted: Boolean): List<RowCell> {
    // The options decide how many items the row has; the stored value is read where it is drawn.
    val options = row.options()
    val title = RowCell(row.id, row.id) { shapeOf ->
        SegmentedListItem(
            shapes = shapeOf(0),
            modifier = Modifier.testTag(SETTING_TAG_PREFIX + row.id),
            supportingContent = row.summary?.let { { Text(stringResource(it)) } },
            colors = rowColors(highlighted),
        ) { Text(stringResource(row.title)) }
    }
    if (options.isEmpty()) return listOf(title)
    val group = RowCell("${row.id}:options", row.id, items = options.size) { shapeOf ->
        ChoiceOptions(row, options, highlighted, shapeOf)
    }
    return listOf(title, group)
}

/** A choice's options: one radio group (a screen reader hears them as one set), each option a grouped list item. */
@Composable
private fun <T> ChoiceOptions(
    row: ChoiceRow<T>,
    options: List<ChoiceOption<T>>,
    highlighted: Boolean,
    shapeOf: @Composable (Int) -> ListItemShapes,
) {
    val vm = LocalSettingsViewModel.current
    val host = LocalSettingsHost.current
    val stored = rememberStored(row.setting)
    val selected = stored?.let { row.shownAs(it, options) }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        options.forEachIndexed { index, option ->
            val isSelected = selected == option.value
            val enabled = stored != null && option.enabled
            // A disabled option says why it can't be chosen in place of its summary.
            val supporting = if (option.enabled) option.summary else option.disabledReason ?: option.summary
            SegmentedListItem(
                selected = isSelected,
                onClick = {
                    vm.set(row.setting, option.value)
                    row.onChosen(option.value)?.let(host.open)
                },
                shapes = shapeOf(index),
                enabled = enabled,
                modifier = Modifier.testTag("$SETTING_TAG_PREFIX${row.id}:$index"),
                leadingContent = { RadioButton(selected = isSelected, onClick = null, enabled = enabled) },
                trailingContent = option.icon,
                supportingContent = supporting?.let { { Text(it) } },
                colors = rowColors(highlighted),
            ) { Text(option.label) }
        }
    }
}

@Composable
private fun NavCell(row: NavRow, shapes: ListItemShapes, highlighted: Boolean) {
    val host = LocalSettingsHost.current
    val state = row.state?.invoke()
    SegmentedListItem(
        onClick = { host.open(row.target) },
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + row.id),
        supportingContent = row.summary?.let { { Text(stringResource(it)) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state != null) {
                    Text(state, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                when (row.target) {
                    is SettingsTarget.Page -> Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
                    is SettingsTarget.External -> Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null)
                    is SettingsTarget.Run, is SettingsTarget.Explain -> Unit
                }
            }
        },
        colors = rowColors(highlighted),
    ) { Text(stringResource(row.title)) }
}

/** A read-only fact: the title with its value below. The summary is only for the search. */
@Composable
private fun InfoCell(row: InfoRow, shapes: ListItemShapes, highlighted: Boolean) {
    SegmentedListItem(
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + row.id),
        supportingContent = { Text(row.value()) },
        colors = rowColors(highlighted),
    ) { Text(stringResource(row.title)) }
}

/** The title above a group of rows; a plain gap for an untitled group. */
@Composable
internal fun GroupHeader(title: Int?, first: Boolean) {
    if (title == null) {
        Spacer(Modifier.height(if (first) 0.dp else 12.dp))
        return
    }
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = if (first) 4.dp else 20.dp, bottom = 4.dp),
    )
}
