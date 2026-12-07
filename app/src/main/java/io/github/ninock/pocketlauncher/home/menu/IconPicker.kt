package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.icons.IconRef
import io.github.ninock.pocketlauncher.core.icons.customIconFor
import io.github.ninock.pocketlauncher.core.icons.drawableLabel
import io.github.ninock.pocketlauncher.core.icons.pickerIcons
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.icons.IconPacks
import io.github.ninock.pocketlauncher.icons.InstalledIconPack
import io.github.ninock.pocketlauncher.icons.rememberPackPreview
import io.github.ninock.pocketlauncher.icons.rememberPackageIcon
import io.github.ninock.pocketlauncher.prefs.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tag of the icon picker's card. */
const val ICON_PICKER_TAG = "icon_picker"

/** Test tag of an icon in the picker's grid: this prefix plus the drawable's name. */
const val ICON_PICKER_ICON_TAG_PREFIX = "icon_picker:"

/** Test tag of a pack's chip in the picker: this prefix plus the pack's package. */
const val ICON_PICKER_PACK_TAG_PREFIX = "icon_picker_pack:"

/** The icon picker's width, within the window's margins, like the weather's card. */
internal val IconPickerWidth = 360.dp

/** What the icon picker (L4) chooses an icon for. */
@Immutable
sealed interface IconTarget {
    /** An app, wherever it shows (home, the dock, folders, the drawer): its custom icon is per app. */
    data class App(val key: AppKey) : IconTarget

    /**
     * A placed shortcut or folder [id], with its custom icon now ([current]); its icon is its own. [owner] is the
     * shortcut's app, whose icons in a pack are offered first; null for a folder.
     */
    data class Item(val id: String, val current: IconRef?, val owner: String?) : IconTarget
}

/** A pack's icons as the picker offers them: all of them in the pack's order, and those for the item first. */
private class PackIcons(val all: List<String>, val suggested: List<String>)

/**
 * The icon picker (L4), an in-tree card where the item's menu was: the installed icon packs as chips (the pack of the
 * item's custom icon first selected, else the chosen icon pack, else the first), a search over the selected pack's
 * icons by name, and the icons in a grid, the pack's icons for this app first. Tapping one sets it; Default icon goes
 * back to the item's own. With no pack installed it says so. Packs are read off the main thread.
 */
@Composable
fun MenuScope.IconPicker(controller: HomeController, target: IconTarget) {
    val graph = (LocalContext.current.applicationContext as PocketLauncherApp).graph
    val packs by produceState<List<InstalledIconPack>?>(null) { value = withContext(Dispatchers.IO) { graph.iconPacks.installed() } }
    val appIcons by graph.settings.flow(Prefs.AppIcons).collectAsStateWithLifecycle(initialValue = emptyMap())
    val chosenPack by graph.settings.flow(Prefs.IconPack).collectAsStateWithLifecycle(initialValue = "")
    val current = when (target) {
        is IconTarget.App -> customIconFor(appIcons, target.key)
        is IconTarget.Item -> target.current
    }
    var picked by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val installed = packs
    val pack = installed?.let { list ->
        val names = list.map { it.packageName }
        picked?.takeIf { it in names } ?: current?.pack?.takeIf { it in names } ?: chosenPack.takeIf { it in names } ?: names.firstOrNull()
    }
    val choose = { icon: IconRef? ->
        controller.setCustomIcon(target, icon)
        dismiss()
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.icon_picker_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            when {
                installed == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
                pack == null -> Text(
                    stringResource(R.string.icon_picker_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                else -> {
                    if (installed.size > 1) PackChips(installed, pack) { picked = it }
                    SearchField(query) { query = it }
                    PackGrid(graph.iconPacks, pack, target, query, current, Modifier.weight(1f, fill = false)) { choose(IconRef(pack, it)) }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { choose(null) },
                    enabled = current != null,
                    modifier = Modifier.testTag(MENU_ITEM_TAG_PREFIX + "default_icon"),
                ) { Text(stringResource(R.string.icon_picker_default)) }
                TextButton(onClick = { dismiss() }) { Text(stringResource(R.string.menu_cancel)) }
            }
        }
    }
}

/** The installed packs, one chip each with its icon; the [selected] one shows its icons. */
@Composable
private fun PackChips(packs: List<InstalledIconPack>, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        packs.forEach { pack ->
            FilterChip(
                selected = pack.packageName == selected,
                onClick = { onSelect(pack.packageName) },
                label = { Text(pack.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = {
                    val icon = rememberPackageIcon(pack.packageName)
                    if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                modifier = Modifier.testTag(ICON_PICKER_PACK_TAG_PREFIX + pack.packageName),
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    TextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.icon_picker_search)) },
        leadingIcon = { Icon(rememberVectorPainter(Icons.Rounded.Search), contentDescription = null) },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { onQuery("") }) {
                    Icon(rememberVectorPainter(Icons.Rounded.Close), contentDescription = stringResource(R.string.icon_picker_clear))
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag(ICON_PICKER_TAG + ":search"),
    )
}

/**
 * The [pack]'s icons matching [query] in a grid ([pickerIcons]: with no query, the pack's icons for the item first),
 * read and filtered off the main thread; [current], when it is one of them, marked as chosen.
 */
@Composable
private fun PackGrid(
    packs: IconPacks,
    pack: String,
    target: IconTarget,
    query: String,
    current: IconRef?,
    modifier: Modifier,
    onPick: (String) -> Unit,
) {
    val icons by produceState<PackIcons?>(null, pack) {
        value = null
        value = withContext(Dispatchers.IO) {
            val stamp = packs.stampOf(pack) ?: return@withContext PackIcons(emptyList(), emptyList())
            val suggested = when (target) {
                is IconTarget.App -> packs.index(stamp).suggestionsFor(target.key.packageName, target.key.activityName)
                is IconTarget.Item -> target.owner?.let { packs.index(stamp).suggestionsFor(it, null) }.orEmpty()
            }
            PackIcons(packs.drawables(stamp), suggested)
        }
    }
    val loaded = icons
    val shown by produceState<List<String>?>(null, loaded, query) {
        value = loaded?.let { withContext(Dispatchers.Default) { pickerIcons(it.all, it.suggested, query) } }
    }
    val list = shown
    when {
        loaded == null || list == null -> Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
        list.isEmpty() -> Text(
            if (loaded.all.isEmpty()) stringResource(R.string.icon_picker_empty_pack) else stringResource(R.string.icon_picker_no_match, query),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.padding(horizontal = 20.dp),
        )
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(IconCell),
            modifier = modifier.fillMaxWidth().heightIn(max = GridMaxHeight).selectableGroup(),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            items(list, key = { it }) { name ->
                PackIcon(pack, name, selected = current == IconRef(pack, name)) { onPick(name) }
            }
        }
    }
}

/** One icon of the grid, named for screen readers by its drawable's name in words. */
@Composable
private fun PackIcon(pack: String, name: String, selected: Boolean, onClick: () -> Unit) {
    val preview = rememberPackPreview(pack, name)
    val label = remember(name) { drawableLabel(name) }
    Box(
        Modifier
            .size(IconCell)
            .clip(MaterialTheme.shapes.large)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(ICON_PICKER_ICON_TAG_PREFIX + name)
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (preview != null) Image(preview, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

private val IconCell = 56.dp
private val GridMaxHeight = 280.dp
