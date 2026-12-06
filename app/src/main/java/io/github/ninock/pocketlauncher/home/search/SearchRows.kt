package io.github.ninock.pocketlauncher.home.search

import android.content.ClipData
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.Action
import io.github.ninock.pocketlauncher.actions.LocalActionRunner
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.search.Calculation
import io.github.ninock.pocketlauncher.core.search.Match
import io.github.ninock.pocketlauncher.core.search.ShortcutLabel
import io.github.ninock.pocketlauncher.home.LocalHomeController
import io.github.ninock.pocketlauncher.icons.rememberShortcutIcon
import kotlinx.coroutines.launch

const val SEARCH_CALC_TAG = "search_calc"
const val SEARCH_WEB_TAG = "search_web"
const val SEARCH_POCKETSEARCH_TAG = "search_pocketsearch"

/** Test tag of a shortcut row (search layer and drawer): this prefix plus the shortcut's package, id and profile. */
const val SEARCH_SHORTCUT_TAG_PREFIX = "search_shortcut:"

/** [label] with the matched [ranges] in the emphasised weight and the primary colour. */
@Composable
fun highlighted(label: String, ranges: List<IntRange>): AnnotatedString {
    val color = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        append(label)
        ranges.forEach { range ->
            val start = range.first.coerceIn(0, label.length)
            val end = (range.last + 1).coerceIn(start, label.length)
            if (end > start) addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color), start, end)
        }
    }
}

/**
 * One app shortcut found by search (L10): its icon, the label that matched with the matched parts highlighted, and its
 * app's name ([appName], "· Work" for a work app). A tap starts it, scaling up from the row; a long press offers Add to
 * home (in the home window, unless home is locked). A refused start runs [onLaunchFailed].
 */
@Composable
fun ShortcutRow(hit: Match<ShortcutLabel>, appName: String, onLaunchFailed: () -> Unit, modifier: Modifier = Modifier) {
    val entry = hit.item.entry
    val runner = LocalActionRunner.current
    val controller = LocalHomeController.current
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val icon = rememberShortcutIcon(entry.packageName, entry.id, entry.userSerial)
    val app = if (entry.profile == ProfileKind.WORK) stringResource(R.string.search_shortcut_work_app, appName) else appName
    ListItem(
        onClick = {
            val bounds = coordinates[0]?.takeIf { it.isAttached }?.boundsInRoot()?.roundToIntRect()
            if (!runner.run(Action.LaunchShortcut(entry.packageName, entry.id, entry.userSerial, bounds))) onLaunchFailed()
        },
        onLongClick = controller?.let { home -> { coordinates[0]?.let { home.showSearchShortcutMenu(entry, hit.item.text, it) } } },
        onLongClickLabel = stringResource(R.string.a11y_show_menu),
        modifier = modifier
            .testTag(SEARCH_SHORTCUT_TAG_PREFIX + entry.packageName + "/" + entry.id + "#" + entry.userSerial)
            .clip(MaterialTheme.shapes.large)
            .onPlaced { coordinates[0] = it },
        leadingContent = {
            if (icon != null) {
                Image(icon, contentDescription = null, modifier = Modifier.size(40.dp))
            } else {
                Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
            }
        },
        supportingContent = { Text(app, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Text(highlighted(hit.item.text, hit.ranges), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The calculator's row: the result, large, with the expression under it. A tap copies the result; Android 13 and
 * later confirm a copy themselves, so [onCopied] (a short message) runs only below that.
 */
@Composable
fun CalculationRow(expression: String, calculation: Calculation, onCopied: () -> Unit, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val result = calculation.formatted()
    val label = stringResource(R.string.search_calc_label)
    ListItem(
        onClick = {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, result)))
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) onCopied()
            }
        },
        modifier = modifier.testTag(SEARCH_CALC_TAG),
        leadingContent = { ShapeBadge(MaterialShapes.Sunny.toShape(), R.drawable.ic_calculate) },
        supportingContent = { Text(expression.trim(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Text(stringResource(R.string.search_calc_result, result), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "Search the web for “…”": hands the query to the app that handles web searches. */
@Composable
fun WebSearchRow(query: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ListItem(
        onClick = onClick,
        modifier = modifier.testTag(SEARCH_WEB_TAG),
        leadingContent = { ShapeBadge(MaterialShapes.Clover4Leaf.toShape(), R.drawable.ic_search_web) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Text(stringResource(R.string.search_web, query.trim()), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * "Search for “…” with PocketSearch": the end of the drawer's results while PocketSearch is installed and chosen, the
 * drawer's only way into it; it hands the typed text on.
 */
@Composable
fun PocketSearchRow(query: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ListItem(
        onClick = onClick,
        modifier = modifier.testTag(SEARCH_POCKETSEARCH_TAG),
        leadingContent = { ShapeBadge(MaterialShapes.Cookie4Sided.toShape(), R.drawable.ic_search) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Text(stringResource(R.string.drawer_search_pocketsearch, query.trim()), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** An icon on a tonal plate cut to an Expressive [shape]. */
@Composable
private fun ShapeBadge(shape: androidx.compose.ui.graphics.Shape, icon: Int) {
    Box(
        Modifier
            .size(40.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.tertiaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.size(22.dp))
    }
}
