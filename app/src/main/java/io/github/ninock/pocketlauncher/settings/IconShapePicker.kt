package io.github.ninock.pocketlauncher.settings

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.icons.IconShape
import io.github.ninock.pocketlauncher.icons.IconShapes
import io.github.ninock.pocketlauncher.icons.rememberShapeSample
import io.github.ninock.pocketlauncher.prefs.Prefs

/** Test tag of an option of the icon-shape picker: this prefix plus the [IconShape] name. */
const val ICON_SHAPE_TAG_PREFIX = "icon_shape:"

/**
 * Settings › Icons & look › Icon shape: every shape as a real app icon drawn in it (by the icon cache's own renderer,
 * so it is exactly what home will show), in one radio group. Picking one stores it at once; the home preview above
 * and home itself follow as their icons render again.
 */
@Composable
internal fun IconShapePicker(shapes: ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    val stored = rememberStored(Prefs.IconShape)
    val sample by vm.sampleApp.collectAsStateWithLifecycle()
    SegmentedListItem(
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + "icon_shape"),
        colors = rowColors(highlighted),
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_icon_shape_summary))
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = PER_ROW,
                ) {
                    IconShape.entries.forEach { shape ->
                        ShapeOption(
                            shape = shape,
                            selected = stored == shape,
                            enabled = stored != null,
                            sample = sample,
                            onSelect = { vm.set(Prefs.IconShape, shape) },
                        )
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_icon_shape)) }
}

@Composable
private fun ShapeOption(shape: IconShape, selected: Boolean, enabled: Boolean, sample: AppKey?, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val container by animateColorAsState(if (selected) scheme.secondaryContainer else scheme.surfaceBright, motion.fastEffectsSpec(), label = "shapeOption")
    Column(
        Modifier
            .width(OptionWidth)
            .clip(MaterialTheme.shapes.large)
            .background(container)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .testTag(ICON_SHAPE_TAG_PREFIX + shape.name)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(SampleSize + 8.dp)) {
            val icon = rememberShapeSample(sample, shape)
            val iconModifier = Modifier.align(Alignment.Center).size(SampleSize)
            if (icon != null) {
                Image(icon, contentDescription = null, modifier = iconModifier)
            } else {
                Box(iconModifier.clip(placeholderShape(shape)).background(scheme.primaryContainer))
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(scheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(14.dp))
                }
            }
        }
        Text(
            stringResource(shapeLabel(shape)),
            style = if (selected) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
        )
    }
}

/** The shape itself, while no app icon is there to show in it. */
@Composable
private fun placeholderShape(shape: IconShape): Shape = IconShapes.polygon(shape)?.toShape() ?: CircleShape

@StringRes
internal fun shapeLabel(shape: IconShape): Int = when (shape) {
    IconShape.SYSTEM -> R.string.settings_icon_shape_system
    IconShape.CIRCLE -> R.string.settings_icon_shape_circle
    IconShape.SQUIRCLE -> R.string.settings_icon_shape_squircle
    IconShape.ROUNDED_SQUARE -> R.string.settings_icon_shape_rounded_square
    IconShape.COOKIE_4 -> R.string.settings_icon_shape_cookie_4
    IconShape.COOKIE_9 -> R.string.settings_icon_shape_cookie_9
    IconShape.CLOVER -> R.string.settings_icon_shape_clover
    IconShape.SUNNY -> R.string.settings_icon_shape_sunny
}

private const val PER_ROW = 4
private val OptionWidth = 72.dp
private val SampleSize = 48.dp
