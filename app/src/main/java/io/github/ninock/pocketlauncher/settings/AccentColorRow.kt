package io.github.ninock.pocketlauncher.settings

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.look.AccentColor
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.colorSchemeFor
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme

/** Test tag of an option of the colours picker: this prefix plus the [AccentColor] name. */
const val ACCENT_COLOR_TAG_PREFIX = "accent_color:"

/**
 * Settings › Icons & look › Colours: the wallpaper's own colours (Android 12 and later) and each seed colour as a
 * swatch of its primary, in one radio group. Picking one stores it at once; the whole app, the home preview above it
 * and the themed icons follow. Below Android 12 there is no wallpaper option, and the stored Wallpaper reads as the
 * launcher's blue-violet, which is then the swatch that shows as chosen.
 */
@Composable
internal fun AccentColorPicker(shapes: ListItemShapes, highlighted: Boolean) {
    val vm = LocalSettingsViewModel.current
    val stored = rememberStored(Prefs.AccentColor)
    val shown = stored?.let { if (wallpaperAvailable) it else it.withoutWallpaper() }
    SegmentedListItem(
        shapes = shapes,
        modifier = Modifier.testTag(SETTING_TAG_PREFIX + "accent_color"),
        colors = rowColors(highlighted),
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_accent_color_summary))
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    maxItemsInEachRow = PER_ROW,
                ) {
                    AccentColor.entries.filter { wallpaperAvailable || it != AccentColor.WALLPAPER }.forEach { accent ->
                        AccentOption(
                            accent = accent,
                            selected = shown == accent,
                            enabled = stored != null,
                            onSelect = { vm.set(Prefs.AccentColor, accent) },
                        )
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_accent_color)) }
}

/** The wallpaper's colours exist from Android 12. */
private val wallpaperAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
private fun AccentOption(accent: AccentColor, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val dark = rememberUserTheme().dark
    // The swatch is the primary colour the theme would get, in the theme's light or dark.
    val swatchScheme = remember(accent, dark, context) { colorSchemeFor(context, dark, accent) }
    val swatch = swatchScheme.primary
    val onSwatch = swatchScheme.onPrimary
    val container by animateColorAsState(
        if (selected) scheme.secondaryContainer else scheme.surfaceBright,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "accentOption",
    )
    Column(
        Modifier
            .width(OptionWidth)
            .clip(MaterialTheme.shapes.large)
            .background(container)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .testTag(ACCENT_COLOR_TAG_PREFIX + accent.name)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(SwatchSize).clip(CircleShape).background(swatch), contentAlignment = Alignment.Center) {
            if (selected) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = onSwatch, modifier = Modifier.size(22.dp))
            }
        }
        Text(
            stringResource(accentLabel(accent)),
            style = if (selected) MaterialTheme.typography.labelMediumEmphasized else MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@StringRes
internal fun accentLabel(accent: AccentColor): Int = when (accent) {
    AccentColor.WALLPAPER -> R.string.settings_accent_wallpaper
    AccentColor.INDIGO -> R.string.settings_accent_indigo
    AccentColor.BLUE -> R.string.settings_accent_blue
    AccentColor.TEAL -> R.string.settings_accent_teal
    AccentColor.GREEN -> R.string.settings_accent_green
    AccentColor.AMBER -> R.string.settings_accent_amber
    AccentColor.RED -> R.string.settings_accent_red
    AccentColor.PINK -> R.string.settings_accent_pink
    AccentColor.PURPLE -> R.string.settings_accent_purple
}

private const val PER_ROW = 4
private val OptionWidth = 72.dp
private val SwatchSize = 40.dp
