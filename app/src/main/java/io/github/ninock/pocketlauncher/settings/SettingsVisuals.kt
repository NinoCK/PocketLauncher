package io.github.ninock.pocketlauncher.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.graphics.shapes.RoundedPolygon
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.actions.SettingsSection
import io.github.ninock.pocketlauncher.core.settings.reflowParagraphs
import io.github.ninock.pocketlauncher.home.HomeLabelStyle
import io.github.ninock.pocketlauncher.home.HomeMiniature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val HOME_PREVIEW_TAG = "settings_home_preview"

/**
 * The icon of each section on the root, in its own Expressive shape and container colour. The icon is a core
 * Material icon or, for the ones the core set lacks, one of the app's Material Icons drawables.
 */
private class SectionLook(val icon: @Composable () -> ImageVector, val shape: RoundedPolygon, val tone: Int)

private fun res(id: Int): @Composable () -> ImageVector = { ImageVector.vectorResource(id) }

private fun lookOf(section: SettingsSection): SectionLook = when (section) {
    SettingsSection.HOME -> SectionLook({ Icons.Rounded.Home }, MaterialShapes.Cookie4Sided, 0)
    SettingsSection.DOCK -> SectionLook(res(R.drawable.ic_dock), MaterialShapes.Pill, 1)
    SettingsSection.DRAWER -> SectionLook(res(R.drawable.ic_apps), MaterialShapes.Clover4Leaf, 2)
    SettingsSection.SEARCH -> SectionLook({ Icons.Rounded.Search }, MaterialShapes.Cookie6Sided, 0)
    SettingsSection.PANEL -> SectionLook(res(R.drawable.ic_dashboard), MaterialShapes.Square, 1)
    SettingsSection.ICONS_AND_LOOK -> SectionLook(res(R.drawable.ic_palette), MaterialShapes.Flower, 2)
    SettingsSection.GESTURES -> SectionLook(res(R.drawable.ic_gesture), MaterialShapes.Sunny, 0)
    SettingsSection.HIDDEN_APPS -> SectionLook(res(R.drawable.ic_visibility_off), MaterialShapes.Pentagon, 1)
    SettingsSection.ABOUT -> SectionLook({ Icons.Rounded.Info }, MaterialShapes.Cookie9Sided, 2)
    SettingsSection.SEARCH_BAR -> SectionLook(res(R.drawable.ic_manage_search), MaterialShapes.Slanted, 2)
    SettingsSection.FOCUS -> SectionLook(res(R.drawable.ic_focus), MaterialShapes.Cookie12Sided, 0)
    SettingsSection.BACKUP -> SectionLook(res(R.drawable.ic_settings_backup_restore), MaterialShapes.Cookie7Sided, 2)
}

/** A section's icon on its shaped badge. */
@Composable
internal fun SectionBadge(section: SettingsSection) {
    val look = lookOf(section)
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (look.tone) {
        0 -> scheme.primaryContainer to scheme.onPrimaryContainer
        1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    val shape = look.shape.toShape()
    Box(Modifier.size(40.dp).clip(shape).background(container), contentAlignment = Alignment.Center) {
        Icon(look.icon(), contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
    }
}

/**
 * The pinned preview at the top of the Home and Dock sections: a miniature of home's default page and dock, with
 * real icons, on a backdrop in the wallpaper's colours (drawing the wallpaper itself would need a translucent window
 * and storage access). It follows the sliders while they are dragged, before anything is stored.
 */
@Composable
internal fun HomePreviewHeader() {
    val vm = LocalSettingsViewModel.current
    val model by vm.previewModel.collectAsStateWithLifecycle()
    val look by vm.previewLook.collectAsStateWithLifecycle()
    val area by vm.area.collectAsStateWithLifecycle()
    val backdrop by vm.backdrop.collectAsStateWithLifecycle()
    val barPosition by vm.previewBarPosition.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme
    val top = backdrop?.let { Color(it.top) } ?: scheme.primaryContainer
    val bottom = backdrop?.let { Color(it.bottom) } ?: scheme.tertiaryContainer
    val darkText = backdrop?.darkText ?: (top.luminance() > DARK_TEXT_LUMINANCE)
    val labelStyle = remember(darkText) { HomeLabelStyle.forWallpaper(darkText) }
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val description = stringResource(R.string.settings_preview_description)
    Box(
        Modifier
            .fillMaxWidth()
            .height((windowHeight * PREVIEW_HEIGHT_FRACTION).coerceIn(180.dp, 320.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag(HOME_PREVIEW_TAG)
            .clearAndSetSemantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val m = model
        val l = look
        val a = area
        if (m != null && l != null && a != null) {
            val page = l.defaultPage.coerceIn(0, (m.pages.size - 1).coerceAtLeast(0))
            HomeMiniature(
                model = m,
                look = l,
                pageIndex = page,
                area = a,
                labelStyle = labelStyle,
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.verticalGradient(listOf(top, bottom))),
                barPosition = barPosition,
            )
        } else {
            LoadingIndicator()
        }
    }
}

/** The libraries PocketLauncher ships, each opening its license text. */
@Composable
internal fun OpenSourcePage(padding: PaddingValues) {
    val host = LocalSettingsHost.current
    LazyColumn(
        modifier = Modifier.testTag(SETTINGS_LIST_TAG),
        contentPadding = listPadding(padding),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        item(key = "intro") {
            Text(
                stringResource(R.string.settings_open_source_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        }
        itemsIndexed(OpenSourceLibraries, key = { _, library -> library.name }) { index, library ->
            SegmentedListItem(
                onClick = { host.open(SettingsTarget.Page(library.license.pageId)) },
                shapes = ListItemDefaults.segmentedShapes(index = index, count = OpenSourceLibraries.size),
                supportingContent = { Text(stringResource(library.license.title)) },
                colors = rowColors(highlighted = false),
            ) { Text(stringResource(library.name)) }
        }
    }
}

/** The full text of [license], read off the main thread and reflowed into paragraphs that wrap to the screen. */
@Composable
internal fun LicenseTextPage(license: License, padding: PaddingValues) {
    val resources = LocalResources.current
    val paragraphs by produceState<List<String>?>(initialValue = null, license, resources) {
        value = withContext(Dispatchers.IO) {
            resources.openRawResource(license.text).bufferedReader().use { reflowParagraphs(it.readText()) }
        }
    }
    val text = paragraphs ?: return PageLoading(padding)
    LazyColumn(
        modifier = Modifier.testTag(SETTINGS_LIST_TAG),
        contentPadding = PaddingValues(
            start = 24.dp,
            end = 24.dp,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 32.dp,
        ),
    ) {
        itemsIndexed(text) { _, paragraph ->
            Text(
                paragraph,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }
}

private const val PREVIEW_HEIGHT_FRACTION = 0.34f
private const val DARK_TEXT_LUMINANCE = 0.5f
