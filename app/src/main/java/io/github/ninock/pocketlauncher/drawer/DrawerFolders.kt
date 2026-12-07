package io.github.ninock.pocketlauncher.drawer

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.drag.folderColumns
import io.github.ninock.pocketlauncher.core.drag.folderRows
import io.github.ninock.pocketlauncher.core.drawer.DrawerItem
import io.github.ninock.pocketlauncher.core.drawer.DrawerPage
import io.github.ninock.pocketlauncher.core.home.HomeAction
import io.github.ninock.pocketlauncher.core.layout.PackageUser
import io.github.ninock.pocketlauncher.home.FadingLabel
import io.github.ninock.pocketlauncher.home.FolderIcon
import io.github.ninock.pocketlauncher.home.HomeInsets
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.home.LabelGap
import io.github.ninock.pocketlauncher.home.LocalHomeController
import io.github.ninock.pocketlauncher.home.LocalLabelScale
import io.github.ninock.pocketlauncher.home.OpenFolder
import io.github.ninock.pocketlauncher.home.appLabelStyle
import io.github.ninock.pocketlauncher.home.drag.itemGestures
import io.github.ninock.pocketlauncher.home.folder.CardCorner
import io.github.ninock.pocketlauncher.home.folder.CardMargin
import io.github.ninock.pocketlauncher.home.folder.GrowShape
import io.github.ninock.pocketlauncher.home.folder.PlateCorner
import io.github.ninock.pocketlauncher.home.folder.SlotPadding
import io.github.ninock.pocketlauncher.home.folder.contentAlpha
import io.github.ninock.pocketlauncher.home.labelHeight
import io.github.ninock.pocketlauncher.ui.theme.Motion
import kotlin.math.roundToInt

/** Test tag of a drawer folder's tile: this prefix plus the folder's id. */
const val DRAWER_FOLDER_TAG_PREFIX = "drawer_folder:"

/** Test tags of the open drawer folder's card, and of its name. */
const val DRAWER_FOLDER_CARD_TAG = "drawer_folder_card"
const val DRAWER_FOLDER_TITLE_TAG = "drawer_folder_title"

/**
 * A drawer folder's tile in the All grid (L11): a 2×2 preview of its first apps, as home draws a folder, and its name. A
 * tap opens it in place ([DrawerFolderLayer]); a long press shows its menu (Rename, Remove folder). Outside the home
 * window (no [LocalHomeController]) it only shows.
 */
@Composable
internal fun DrawerFolderTile(folder: DrawerItem.Folder, modifier: Modifier = Modifier) {
    val controller = LocalHomeController.current
    val icon = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val description = pluralStringResource(R.plurals.a11y_folder, folder.apps.size, folder.name, folder.apps.size)
    val openLabel = stringResource(R.string.a11y_open)
    val menuLabel = stringResource(R.string.a11y_show_menu)
    val interactions = if (controller != null) {
        val actions = controller.drawerFolders
        val interaction = remember { MutableInteractionSource() }
        Modifier
            .indication(interaction, ripple())
            .itemGestures(
                interactionSource = interaction,
                onTap = { icon[0]?.let { actions.open(folder, it) } },
                onLongPress = { _ -> icon[0]?.let { actions.showMenu(folder, it) } },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                onClick(label = openLabel) {
                    icon[0]?.let { actions.open(folder, it) }
                    true
                }
                onLongClick(label = menuLabel) {
                    icon[0]?.let { actions.showMenu(folder, it) }
                    true
                }
            }
    } else {
        Modifier.semantics(mergeDescendants = true) { contentDescription = description }
    }
    Column(
        modifier
            .testTag(DRAWER_FOLDER_TAG_PREFIX + folder.id)
            .clip(MaterialTheme.shapes.large)
            .then(interactions)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FolderIcon(folder.apps.take(4).map { it.key }, Modifier.size(DrawerIconSize).onPlaced { icon[0] = it })
        FadingLabel(
            text = folder.name,
            style = appLabelStyle().copy(color = MaterialTheme.colorScheme.onSurface),
            greyed = false,
            modifier = Modifier.padding(top = LabelGap),
        )
    }
}

/**
 * The drawer folder open now ([HomeState.drawerFolder], L11), over the drawer as home's small folders open over home: a
 * card that grows out of the folder's tile (home's [GrowShape]) and shrinks back into it, on a scrim whose tap closes
 * it; Back closes it too. Inside: its name, which a tap turns into a text field (Done, or a tap elsewhere in the card,
 * saves it; not while home is locked), and its apps in the drawer's sort, as drawer tiles: a tap opens one, and a long
 * press shows its menu (with Remove from folder) and, moving on, drags it to home. [all] is the All grid; when the folder
 * is no longer in it (its last app went, or it was removed) the card closes by itself.
 */
@Composable
internal fun DrawerFolderLayer(state: HomeState, all: DrawerPage?, newApps: Set<PackageUser>, onLaunchFailed: () -> Unit) {
    val open = state.drawerFolder
    var shown by remember { mutableStateOf<OpenFolder?>(null) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(open) {
        if (open != null) {
            shown = open
            progress.animateTo(1f, Motion.folderOpen())
        } else if (shown != null) {
            progress.animateTo(0f, Motion.folderClose())
            shown = null
        }
    }
    val current = shown ?: return
    val folder = all?.items?.firstOrNull { it is DrawerItem.Folder && it.id == current.folderId } as? DrawerItem.Folder
    if (folder == null) {
        LaunchedEffect(current) { if (state.drawerFolder?.folderId == current.folderId) state.closeDrawerFolder() }
        return
    }
    key(current) {
        FolderCard(state, current, folder, newApps, progress = { progress.value }, closing = open == null, onLaunchFailed = onLaunchFailed)
    }
}

@Composable
private fun FolderCard(
    state: HomeState,
    open: OpenFolder,
    folder: DrawerItem.Folder,
    newApps: Set<PackageUser>,
    progress: () -> Float,
    closing: Boolean,
    onLaunchFailed: () -> Unit,
) {
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    val launch = rememberTileLauncher(onLaunchFailed)
    val columns = folderColumns(folder.apps.size)
    val rows = folderRows(folder.apps.size)
    var renaming by remember { mutableStateOf(false) }
    // Where this layer sits in the window: the folder's bounds are the window's.
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            // A tap outside closes the folder (only that: it never reaches the drawer underneath).
            .then(if (closing) Modifier else Modifier.pointerInput(open) { detectTapGestures { state.closeDrawerFolder() } }),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress().coerceIn(0f, 1f) }
                .background(scheme.scrim.copy(alpha = SCRIM_ALPHA)),
        )
        val insets = HomeInsets
        val topMarginPx = with(density) { insets.getTop(this) + CardMargin.toPx() }
        val bottomMarginPx = with(density) { insets.getBottom(this) + CardMargin.toPx() }
        // A rename's keyboard lifts the card by the part of it above the navigation bar, as on home.
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.exclude(insets))) {
            val slotWidth = min(DrawerIconSize + SlotPadding * 2, (maxWidth - CardMargin * 2 - CardPadding * 2) / columns)
            val slotHeight = TilePadding * 2 + DrawerIconSize + labelHeight(LocalLabelScale.current)
            val cardWidth = slotWidth * columns + CardPadding * 2
            val usableHeight = with(density) { (constraints.maxHeight - topMarginPx - bottomMarginPx).coerceAtLeast(0f).toDp() }
            val maxGrid = (min(maxHeight * MAX_HEIGHT_FRACTION, usableHeight) - TitleHeight - CardPadding * 2).coerceAtLeast(slotHeight)
            val shownGrid = min(slotHeight * rows, maxGrid)
            val cardHeight = shownGrid + TitleHeight + CardPadding * 2
            val anchor = open.iconBounds.translate(-origin)
            val cardSize = with(density) { Size(cardWidth.toPx(), cardHeight.toPx()) }
            val bounds = with(density) {
                val m = CardMargin.toPx()
                val x = (anchor.center.x - cardSize.width / 2f).coerceIn(m, (constraints.maxWidth - m - cardSize.width).coerceAtLeast(m))
                val y = (anchor.center.y - cardSize.height / 2f)
                    .coerceIn(topMarginPx, (constraints.maxHeight - bottomMarginPx - cardSize.height).coerceAtLeast(topMarginPx))
                Rect(Offset(x, y), cardSize)
            }
            val iconInCard = anchor.translate(-bounds.topLeft)
            val cornerPx = with(density) { CardCorner.toPx() }
            val fromCornerPx = with(density) { PlateCorner.toPx() }
            Box(
                Modifier
                    .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                    .size(cardWidth, cardHeight)
                    .testTag(DRAWER_FOLDER_CARD_TAG)
                    .graphicsLayer {
                        val p = progress()
                        shape = GrowShape(iconInCard, fromCornerPx, cornerPx, p)
                        clip = true
                        shadowElevation = CardElevation.toPx() * p.coerceIn(0f, 1f)
                    }
                    .background(scheme.surfaceContainerHigh)
                    // Taps inside the card are the card's, never the scrim's.
                    .pointerInput(Unit) { detectTapGestures { if (renaming) renaming = false } },
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(CardPadding)
                        .graphicsLayer { alpha = contentAlpha(progress()) },
                ) {
                    FolderTitle(folder, renaming, onRenaming = { renaming = it })
                    Column(Modifier.fillMaxWidth().heightIn(max = shownGrid).verticalScroll(rememberScrollState())) {
                        folder.apps.chunked(columns).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { entry ->
                                    AppTile(
                                        entry = entry,
                                        greyed = false,
                                        tagPrefix = APP_TILE_TAG_PREFIX,
                                        onLaunch = launch,
                                        badge = false,
                                        isNew = PackageUser(entry.key.packageName, entry.key.userSerial) in newApps,
                                        modifier = Modifier.width(slotWidth),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The open folder's name; a tap turns it into a text field, and Done (or a tap elsewhere in the card, or the folder
 * closing) saves it, as home's folder title does. While home is locked it can't be tapped.
 */
@Composable
private fun FolderTitle(folder: DrawerItem.Folder, renaming: Boolean, onRenaming: (Boolean) -> Unit) {
    val actions = LocalHomeController.current?.drawerFolders
    val style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
    val canRename = actions != null && actions.allows(HomeAction.FOLDER_RENAME)
    Box(Modifier.fillMaxWidth().height(TitleHeight), contentAlignment = Alignment.Center) {
        if (renaming && actions != null) {
            val stored = remember(folder.id) { actions.storedName(folder.id) }
            val text = rememberTextFieldState(stored, TextRange(0, stored.length))
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            val saved = remember { booleanArrayOf(false) }
            val save = {
                if (!saved[0]) {
                    saved[0] = true
                    actions.rename(folder.id, text.text.toString())
                }
                onRenaming(false)
            }
            // Leaving the rename (a tap elsewhere in the card, the folder closing) keeps what was typed.
            DisposableEffect(Unit) { onDispose { if (!saved[0]) actions.rename(folder.id, text.text.toString()) } }
            BasicTextField(
                state = text,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = style,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                onKeyboardAction = { save() },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(DRAWER_FOLDER_TITLE_TAG),
                decorator = { inner ->
                    Box(contentAlignment = Alignment.Center) {
                        if (text.text.isEmpty()) Text(stringResource(R.string.folder_unnamed), style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
                        inner()
                    }
                },
            )
        } else {
            Text(
                folder.name,
                style = style,
                maxLines = 1,
                modifier = Modifier
                    .testTag(DRAWER_FOLDER_TITLE_TAG)
                    .clickable(enabled = canRename, onClickLabel = stringResource(R.string.menu_rename_folder)) { onRenaming(true) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

private const val SCRIM_ALPHA = 0.32f
private const val MAX_HEIGHT_FRACTION = 0.6f
private val CardPadding = 16.dp
private val TitleHeight = 56.dp
private val CardElevation = 8.dp

/** A drawer tile's own room above and below its icon and label. */
private val TilePadding = 8.dp
