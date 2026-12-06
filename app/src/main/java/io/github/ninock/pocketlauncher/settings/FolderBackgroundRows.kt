package io.github.ninock.pocketlauncher.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.home.FOLDER_TINT_OPACITY_RANGE
import io.github.ninock.pocketlauncher.core.home.FOLDER_TINT_OPACITY_STEP
import io.github.ninock.pocketlauncher.core.home.FolderBackground
import io.github.ninock.pocketlauncher.core.home.FolderTint
import io.github.ninock.pocketlauncher.home.folder.folderTintColor
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlin.math.roundToInt

/** Test tags of the colour row's swatches (this prefix plus the colour's name) and of its opacity slider. */
const val FOLDER_TINT_TAG_PREFIX = "folder_tint:"
const val FOLDER_TINT_OPACITY_TAG = "folder_tint_opacity"

private val SwatchSize = 40.dp

/**
 * Settings › Home › Full-screen folder background's colour: shown only while Colour is the background chosen, one item
 * with the colours to pick from (Black, White, the theme's surface, its accent) and how opaque the colour is.
 */
@Composable
internal fun folderTintCells(): List<CustomCell> {
    if (rememberStored(Prefs.FolderBackground) != FolderBackground.COLOR) return emptyList()
    return listOf(CustomCell("colour") { shapes, highlighted -> FolderTintItem(shapes, highlighted) })
}

@Composable
private fun FolderTintItem(shapes: androidx.compose.material3.ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    val tint = rememberStored(Prefs.FolderTint)
    val stored = rememberStored(Prefs.FolderTintOpacity)
    // While the finger is down the slider shows where it is; the value is stored on release.
    var dragging by remember { mutableStateOf<Float?>(null) }
    val opacity = dragging?.roundToInt() ?: stored ?: Prefs.FolderTintOpacity.default
    val percent = stringResource(R.string.settings_value_percent, opacity)
    val range = FOLDER_TINT_OPACITY_RANGE
    SegmentedListItem(
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + "folder_tint"),
        colors = rowColors(highlighted),
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_folder_tint_summary))
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    FolderTint.entries.forEach { option ->
                        Swatch(
                            tint = option,
                            selected = tint == option,
                            enabled = tint != null,
                            onSelect = { vm.set(Prefs.FolderTint, option) },
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.settings_folder_tint_opacity), Modifier.weight(1f))
                    Text(percent, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = opacity.toFloat(),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        val chosen = dragging?.let { snap(it) }
                        dragging = null
                        if (chosen != null) vm.set(Prefs.FolderTintOpacity, chosen)
                    },
                    valueRange = range.first.toFloat()..range.last.toFloat(),
                    steps = (range.last - range.first) / FOLDER_TINT_OPACITY_STEP - 1,
                    enabled = stored != null,
                    modifier = Modifier.testTag(FOLDER_TINT_OPACITY_TAG).semantics { stateDescription = percent },
                )
            }
        },
    ) { Text(stringResource(R.string.settings_folder_tint)) }
}

/** [value] on the slider's nearest step. */
private fun snap(value: Float): Int {
    val first = FOLDER_TINT_OPACITY_RANGE.first
    val steps = ((value - first) / FOLDER_TINT_OPACITY_STEP).roundToInt()
    return (first + steps * FOLDER_TINT_OPACITY_STEP).coerceIn(FOLDER_TINT_OPACITY_RANGE)
}

@Composable
private fun Swatch(tint: FolderTint, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = folderTintColor(tint, scheme)
    val label = stringResource(tint.label())
    Column(
        Modifier
            .clip(MaterialTheme.shapes.large)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .testTag(FOLDER_TINT_TAG_PREFIX + tint.name)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(SwatchSize)
                .clip(CircleShape)
                .background(color)
                .border(if (selected) 3.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private fun FolderTint.label(): Int = when (this) {
    FolderTint.BLACK -> R.string.settings_folder_tint_black
    FolderTint.WHITE -> R.string.settings_folder_tint_white
    FolderTint.THEME -> R.string.settings_folder_tint_theme
    FolderTint.ACCENT -> R.string.settings_folder_tint_accent
}
