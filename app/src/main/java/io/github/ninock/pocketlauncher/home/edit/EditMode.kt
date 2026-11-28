package io.github.ninock.pocketlauncher.home.edit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.actions.SettingsSection

const val EDIT_BAR_TAG = "edit_bar"
const val ADD_PAGE_TAG = "add_page"

/** Test tag of an edit-mode button: this prefix plus "widgets", "wallpaper" or "settings". */
const val EDIT_BUTTON_TAG_PREFIX = "edit:"

/**
 * Edit mode's bar, where the search pill was (spec §5.1): an Expressive button group with *Widgets* (only once the
 * runner supports the widget picker, Milestone D), *Wallpaper* (the system picker) and *Home settings*. Every button
 * has a weight, so the group never needs its overflow menu (which would open a window).
 */
@Composable
fun EditModeBar(runner: ActionRunner, onFailed: () -> Unit, modifier: Modifier = Modifier) {
    val widgets = runner.supports(Action.OpenWidgetPicker)
    val widgetsLabel = stringResource(R.string.edit_widgets)
    val wallpaperLabel = stringResource(R.string.edit_wallpaper)
    val settingsLabel = stringResource(R.string.edit_home_settings)
    val widgetsIcon = painterResource(R.drawable.ic_widgets)
    val wallpaperIcon = painterResource(R.drawable.ic_wallpaper)
    val settingsIcon = rememberVectorPainter(Icons.Rounded.Settings)
    val run: (Action) -> Unit = { if (!runner.run(it)) onFailed() }
    ButtonGroup(
        overflowIndicator = {},
        modifier = modifier.fillMaxWidth().testTag(EDIT_BAR_TAG),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (widgets) {
            customItem(
                buttonGroupContent = { BarButton(widgetsLabel, widgetsIcon, "widgets", Modifier.weight(1f)) { run(Action.OpenWidgetPicker) } },
                menuContent = {},
            )
        }
        customItem(
            buttonGroupContent = { BarButton(wallpaperLabel, wallpaperIcon, "wallpaper", Modifier.weight(1f)) { run(Action.OpenWallpaperPicker) } },
            menuContent = {},
        )
        customItem(
            buttonGroupContent = { BarButton(settingsLabel, settingsIcon, "settings", Modifier.weight(1f)) { run(Action.OpenSettings(SettingsSection.HOME)) } },
            menuContent = {},
        )
    }
}

@Composable
private fun BarButton(label: String, icon: Painter, tag: String, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier.height(56.dp).testTag(EDIT_BUTTON_TAG_PREFIX + tag),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
    }
}

/**
 * The add-page slot after the last page in edit mode: an outlined empty page with a button that adds a page. A drag
 * can also drop straight onto it.
 */
@Composable
fun AddPageSlot(onAdd: () -> Unit, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .border(BorderStroke(2.dp, color.copy(alpha = 0.6f)), MaterialTheme.shapes.extraLarge),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalIconButton(
                onClick = onAdd,
                modifier = Modifier.size(72.dp).testTag(ADD_PAGE_TAG),
            ) {
                Icon(rememberVectorPainter(Icons.Rounded.Add), contentDescription = stringResource(R.string.edit_add_page), modifier = Modifier.size(32.dp))
            }
            Text(stringResource(R.string.edit_add_page), style = MaterialTheme.typography.titleMedium, color = color)
        }
    }
}

/** While dragging (outside edit mode): the empty page after the last one, a faint outline the drag can drop on. */
@Composable
fun NewPageOutline(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .border(BorderStroke(1.5.dp, color.copy(alpha = 0.4f)), MaterialTheme.shapes.extraLarge),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.edit_new_page), style = MaterialTheme.typography.titleMedium, color = color.copy(alpha = 0.7f))
    }
}
