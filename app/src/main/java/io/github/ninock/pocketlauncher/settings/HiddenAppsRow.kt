package io.github.ninock.pocketlauncher.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.hiddenKeys
import io.github.ninock.pocketlauncher.icons.rememberAppIcon
import io.github.ninock.pocketlauncher.prefs.Prefs
import java.text.Collator
import java.util.Locale

/** Test tag of a hidden app's Unhide button: this prefix plus the flattened app key. */
const val UNHIDE_TAG_PREFIX = "unhide:"

/** One hidden app as the list shows it. */
private class HiddenApp(val key: AppKey, val label: String)

/**
 * Settings › Hidden apps: one list item per hidden app, with its icon, its label (the user's override first) and an
 * Unhide button; a single explanatory item when nothing is hidden. Apps that are no longer installed are listed by
 * package name, so they can still be unhidden.
 */
@Composable
internal fun hiddenAppCells(): List<CustomCell> {
    val vm = LocalSettingsViewModel.current
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val hidden = rememberStored(Prefs.HiddenApps) ?: return emptyList()
    val labels = rememberStored(Prefs.AppLabels).orEmpty()
    val catalog by graph.catalog.state.collectAsStateWithLifecycle()
    val apps = remember(hidden, labels, catalog) {
        val byKey = catalog.apps.associateBy { it.key }
        val order = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
        hiddenKeys(hidden)
            .map { key -> HiddenApp(key, labels[key.flatten()] ?: byKey[key]?.label ?: key.packageName) }
            .sortedWith { a, b -> order.compare(a.label, b.label) }
    }
    if (apps.isEmpty()) {
        return listOf(
            CustomCell("none") { shapes, highlighted ->
                SegmentedListItem(
                    shapes = shapes,
                    colors = rowColors(highlighted),
                    supportingContent = { Text(stringResource(R.string.settings_hidden_none_hint)) },
                ) { Text(stringResource(R.string.settings_hidden_none)) }
            },
        )
    }
    return apps.map { app ->
        CustomCell(app.key.flatten()) { shapes, highlighted ->
            SegmentedListItem(
                shapes = shapes,
                colors = rowColors(highlighted),
                leadingContent = { HiddenAppIcon(app.key) },
                trailingContent = {
                    FilledTonalButton(
                        onClick = { vm.update(Prefs.HiddenApps) { it - app.key.flatten() } },
                        modifier = Modifier.testTag(UNHIDE_TAG_PREFIX + app.key.flatten()),
                    ) {
                        Icon(painterResource(R.drawable.ic_visibility), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.settings_hidden_unhide), Modifier.padding(start = 8.dp))
                    }
                },
            ) { Text(app.label) }
        }
    }
}

@Composable
private fun HiddenAppIcon(key: AppKey) {
    val icon = rememberAppIcon(key)
    val modifier = Modifier.size(40.dp)
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = modifier)
    } else {
        Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
    }
}
