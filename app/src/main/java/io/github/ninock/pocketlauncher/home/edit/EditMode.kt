package io.github.ninock.pocketlauncher.home.edit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.ActionRunner
import io.github.ninock.pocketlauncher.core.home.editFade
import io.github.ninock.pocketlauncher.core.home.staggered

const val EDIT_BAR_TAG = "edit_bar"
const val ADD_PAGE_TAG = "add_page"

/** Test tag of an edit-mode button: this prefix plus "widgets", "wallpaper" or "settings". */
const val EDIT_BUTTON_TAG_PREFIX = "edit:"

/** Test tag of an edit-mode button's label: this prefix plus "widgets", "wallpaper" or "settings". */
const val EDIT_LABEL_TAG_PREFIX = "edit_label:"

/** The shortest an edit-mode button is: its icon over one line of label, the touch target well past 48 dp. */
val EditBarButtonMinHeight = 64.dp

/**
 * Edit mode's bar, where the search pill was (spec §5.1): *Widgets* (only once the runner supports the widget
 * picker, Milestone D), *Wallpaper* (the system picker) and *Settings* (the whole app's, at its root: batch I), as
 * equal-width tonal buttons, each with its icon over its label. Labels take up to two lines and are never cut short at
 * the normal font size, in every language the app speaks; at the largest font sizes a label that still won't fit in
 * two lines is set smaller instead. All the buttons are as tall as the tallest, so the bar may stand taller than the
 * pill's slot; the workspace makes room for it.
 *
 * It comes in with edit mode's [progress] (read only while drawing): each button rises from below and fades in, one
 * after the other (or, [fromTop] for a bar at the top, comes down from above), and leaving they go the same way in
 * reverse.
 */
@Composable
fun EditModeBar(
    runner: ActionRunner,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
    progress: () -> Float = { 1f },
    fromTop: Boolean = false,
) {
    val widgets = runner.supports(Action.OpenWidgetPicker)
    val widgetsLabel = stringResource(R.string.edit_widgets)
    val wallpaperLabel = stringResource(R.string.edit_wallpaper)
    val settingsLabel = stringResource(R.string.settings_title)
    val widgetsIcon = painterResource(R.drawable.ic_widgets)
    val wallpaperIcon = painterResource(R.drawable.ic_wallpaper)
    val settingsIcon = rememberVectorPainter(Icons.Rounded.Settings)
    val run: (Action) -> Unit = { if (!runner.run(it)) onFailed() }
    val buttons = buildList {
        if (widgets) add(BarAction(widgetsLabel, widgetsIcon, "widgets") { run(Action.OpenWidgetPicker) })
        add(BarAction(wallpaperLabel, wallpaperIcon, "wallpaper") { run(Action.OpenWallpaperPicker) })
        // The whole app's settings, at their root, not only home's section (the owner's ask, batch I).
        add(BarAction(settingsLabel, settingsIcon, "settings") { run(Action.OpenSettings()) })
    }
    // A plain row rather than a ButtonGroup: equal widths that never change on press, and no overflow menu (a window).
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Max).testTag(EDIT_BAR_TAG),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        buttons.forEachIndexed { index, button ->
            BarButton(
                button,
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .graphicsLayer {
                        // Its own turn of the one progress: up from below the screen's edge (down from above it, at
                        // the top), fading in.
                        val shown = staggered(progress(), index)
                        alpha = editFade(shown)
                        translationY = (1f - shown) * (size.height + BarRise.toPx()) * if (fromTop) -1f else 1f
                    },
            )
        }
    }
}

private class BarAction(val label: String, val icon: Painter, val tag: String, val onClick: () -> Unit)

/**
 * One of the bar's buttons: a tonal surface whose corners tighten while it is pressed (the Expressive press morph),
 * with the icon centred over the label.
 */
@Composable
private fun BarButton(action: BarAction, modifier: Modifier) {
    val label = MaterialTheme.typography.labelMedium
    FilledTonalButton(
        onClick = action.onClick,
        shapes = ButtonDefaults.shapes(shape = MaterialTheme.shapes.extraLarge, pressedShape = MaterialTheme.shapes.medium),
        contentPadding = BarButtonPadding,
        modifier = modifier.heightIn(min = EditBarButtonMinHeight).testTag(EDIT_BUTTON_TAG_PREFIX + action.tag),
    ) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(action.icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Text(
                action.label,
                style = label,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                // Never larger than the label style; smaller only when two lines at that size can't hold the label.
                autoSize = TextAutoSize.StepBased(minFontSize = MinLabelSize, maxFontSize = label.fontSize, stepSize = 0.5.sp),
                modifier = Modifier.testTag(EDIT_LABEL_TAG_PREFIX + action.tag),
            )
        }
    }
}

private val BarButtonPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)

/** How far below its place a button starts as edit mode comes in, past its own height. */
private val BarRise = 24.dp

/** The smallest a label is set, at the largest font sizes only. */
private val MinLabelSize = 9.sp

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
