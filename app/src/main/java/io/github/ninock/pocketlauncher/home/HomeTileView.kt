package io.github.ninock.pocketlauncher.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.icons.IconRef
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.home.drag.dragIcon
import io.github.ninock.pocketlauncher.home.drag.itemGestures
import io.github.ninock.pocketlauncher.home.folder.LargeFolderCard
import io.github.ninock.pocketlauncher.home.widget.StackTileView
import io.github.ninock.pocketlauncher.home.widget.WidgetPlaceholder
import io.github.ninock.pocketlauncher.home.widget.WidgetTileView
import io.github.ninock.pocketlauncher.icons.CustomIcon
import io.github.ninock.pocketlauncher.icons.rememberAppIcon
import io.github.ninock.pocketlauncher.icons.rememberCustomIcon
import io.github.ninock.pocketlauncher.icons.rememberShortcutIcon
import io.github.ninock.pocketlauncher.icons.rememberWorkBadge
import io.github.ninock.pocketlauncher.notifications.notificationDot
import io.github.ninock.pocketlauncher.notifications.rememberNotificationDot
import io.github.ninock.pocketlauncher.ui.theme.Motion
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** Test tag of a home tile: this prefix plus the item id. */
const val HOME_TILE_TAG_PREFIX = "home:"

/**
 * How large app names are drawn on home and in the drawer, relative to the theme's label style (Settings › Home ›
 * App name size, spec §5.6). Provided by the home window and the settings preview.
 */
val LocalLabelScale = staticCompositionLocalOf { 1f }

/** The style of an app name under an icon: the theme's medium label, at [LocalLabelScale]. */
@Composable
fun appLabelStyle(): TextStyle {
    val base = MaterialTheme.typography.labelMedium
    val scale = LocalLabelScale.current
    return if (scale == 1f) base else base.copy(fontSize = base.fontSize * scale, lineHeight = base.lineHeight * scale)
}

/** How labels draw over the wallpaper: dark text where the wallpaper supports it, otherwise light text with a shadow. */
@Immutable
data class HomeLabelStyle(val color: Color, val shadow: Shadow?) {
    companion object {
        fun forWallpaper(darkText: Boolean) = if (darkText) {
            HomeLabelStyle(Color(0xDE000000), null)
        } else {
            HomeLabelStyle(Color.White, Shadow(Color(0x99000000), Offset(0f, 1.5f), 6f))
        }

        /** Labels on a surface of the theme (an open folder), not on the wallpaper. */
        fun onSurface(color: Color) = HomeLabelStyle(color, null)
    }
}

/**
 * One app, shortcut or folder on home, in the dock or in an open folder: the icon at [iconSize] and, with [showLabel],
 * a one-line label that fades at the overflow. Suspended, disabled, missing and paused apps draw greyed.
 *
 * Inside the home window (a [LocalHomeController] is provided) a tap opens it and a long press opens its menu, and a
 * drag from there moves it; it also carries its label, an Open and a menu action, and the custom accessibility
 * actions that stand in for dragging. Elsewhere (the settings preview, tests) a tap passes the tile's root bounds to
 * [onClick]. [labelAlpha], when given, fades the label while drawing (J1: the full-screen folder's labels appear as
 * their icons land). With [labelWidth] (J1, the full-screen folder, given a tile as wide as its icon), the label may be
 * up to that wide, centred under the icon past the tile's sides: a tap lands on the app only on its icon or its label,
 * never on the space beside the icon.
 */
@Composable
fun HomeTileView(
    tile: HomeTile,
    iconSize: Dp,
    showLabel: Boolean,
    labelStyle: HomeLabelStyle,
    onClick: (HomeTile, IntRect) -> Unit,
    modifier: Modifier = Modifier,
    labelAlpha: (() -> Float)? = null,
    labelWidth: Dp? = null,
) {
    if (tile.kind == ItemKind.WIDGET) {
        WidgetTileView(tile, modifier)
        return
    }
    if (tile.kind == ItemKind.STACK) {
        StackTileView(tile, modifier)
        return
    }
    val controller = LocalHomeController.current
    // A large folder (2×2) is a card of its apps with the label under it; everything else is an icon.
    val large = tile.kind == ItemKind.FOLDER && tile.folderStyle.isLarge
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) (if (large) LARGE_PRESSED_SCALE else PRESSED_SCALE) else 1f,
        animationSpec = Motion.press(),
        label = "press",
    )
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val icon = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val description = tileDescription(tile)
    val openLabel = stringResource(R.string.a11y_open)
    val menuLabel = stringResource(R.string.a11y_show_menu)
    val picture: @Composable () -> Unit = { ItemIcon(tile, Modifier.fillMaxSize()) }
    val dot = rememberNotificationDot(dotApps(tile))
    val longPress: ((Offset) -> Unit)? = controller?.let { c -> { at -> icon[0]?.let { c.onTileLongPress(tile, it, at, picture) } } }
    val interactions = if (controller != null) {
        Modifier
            // L6: an icon with swipe actions of its own tells home's arbiter a gesture began on it.
            .then(
                if (tile.swipes.isEmpty) {
                    Modifier
                } else {
                    Modifier.pointerInput(tile.id, tile.swipes) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            controller.onIconPressed(tile.swipes, icon[0], down.id)
                        }
                    }
                },
            )
            .itemGestures(
                interactionSource = interaction,
                onTap = { controller.onTileTap(tile, icon[0]) },
                onLongPress = longPress,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                onClick(label = openLabel) {
                    controller.onTileTap(tile, icon[0])
                    true
                }
                onLongClick(label = menuLabel) {
                    icon[0]?.let { controller.showMenu(tile, it) }
                    true
                }
                customActions = controller.tileActions(tile) { icon[0] }
            }
    } else {
        Modifier
            .semantics(mergeDescendants = true) { contentDescription = description }
            .clickable(interactionSource = interaction, indication = null, enabled = tile.kind != ItemKind.FOLDER) {
                val bounds = coordinates[0]?.takeIf { it.isAttached }?.boundsInRoot()?.roundToIntRect()
                onClick(tile, bounds ?: IntRect.Zero)
            }
    }
    Column(
        modifier
            .testTag(HOME_TILE_TAG_PREFIX + tile.id)
            .onPlaced { coordinates[0] = it }
            .then(interactions),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val iconModifier = Modifier
            .then(
                if (large) {
                    // A large folder's card: as much of the space above the label as a square allows, a little in
                    // from the cells' edges.
                    Modifier.weight(1f, fill = false).padding(horizontal = 6.dp, vertical = 4.dp).aspectRatio(1f, matchHeightConstraintsFirst = true)
                } else {
                    Modifier.size(iconSize)
                },
            )
            .onPlaced { icon[0] = it }
            .then(if (controller != null) Modifier.dragIcon(controller.drag, tile.id) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .notificationDot(dot)
        if (large) {
            LargeFolderCard(
                tile,
                iconModifier,
                labelStyle = labelStyle,
                iconCap = iconSize,
                interactive = true,
                onLongPress = longPress,
                // The overflow slot opens the folder full screen, as a tap on the card around the apps does.
                onOpen = {
                    if (controller != null) {
                        controller.onTileTap(tile, icon[0])
                    } else {
                        onClick(tile, coordinates[0]?.takeIf { it.isAttached }?.boundsInRoot()?.roundToIntRect() ?: IntRect.Zero)
                    }
                },
            )
        } else {
            ItemIcon(tile, iconModifier)
        }
        if (showLabel) {
            Spacer(Modifier.height(LabelGap))
            FadingLabel(
                text = tile.label.ifEmpty { if (tile.kind == ItemKind.FOLDER) stringResource(R.string.folder_unnamed) else "" },
                style = appLabelStyle().copy(color = labelStyle.color, shadow = labelStyle.shadow),
                greyed = tile.greyed,
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .then(if (labelAlpha != null) Modifier.graphicsLayer { alpha = labelAlpha() } else Modifier)
                    .then(if (labelWidth != null) Modifier.wrapContentWidth(unbounded = true).widthIn(max = labelWidth) else Modifier),
            )
        }
    }
}

/**
 * L1: the apps whose notifications [tile]'s icon dots: an app's own, or all a small folder's. A large folder dots its
 * apps and its overflow slot instead, and a shortcut has no dot.
 */
private fun dotApps(tile: HomeTile): List<AppKey> = when (tile.kind) {
    ItemKind.APP -> listOfNotNull(tile.app)
    ItemKind.FOLDER -> if (tile.folderStyle.isLarge) emptyList() else tile.folderApps
    ItemKind.SHORTCUT, ItemKind.WIDGET, ItemKind.STACK -> emptyList()
}

/** What a screen reader says for [tile]: its label, and for a folder that it is one and how many apps it holds. */
@Composable
private fun tileDescription(tile: HomeTile): String {
    val name = tile.label.ifEmpty { stringResource(R.string.folder_unnamed) }
    val base = when (tile.kind) {
        ItemKind.FOLDER -> pluralStringResource(R.plurals.a11y_folder, tile.folderSize, name, tile.folderSize)
        else -> tile.label
    }
    return if (tile.greyed) stringResource(R.string.a11y_unavailable, base) else base
}

/**
 * The icon of [tile] alone: the app's or shortcut's icon, or a folder's 2×2 preview. Also what a drag shows under the
 * finger. L4: a shortcut, or a small folder, with a custom icon draws it instead, while its pack can draw it.
 */
@Composable
fun ItemIcon(tile: HomeTile, modifier: Modifier) {
    when (tile.kind) {
        ItemKind.APP -> TileIcon(tile.app?.let { rememberAppIcon(it) }, tile.greyed, modifier, tile.app?.userSerial?.takeIf { tile.work })
        ItemKind.SHORTCUT -> CustomOrOwn(tile.customIcon, tile.greyed, modifier, tile.shortcut?.userSerial?.takeIf { tile.work }) {
            TileIcon(
                tile.shortcut?.let { rememberShortcutIcon(it.packageName, it.shortcutId, it.userSerial) },
                tile.greyed,
                modifier,
                tile.shortcut?.userSerial?.takeIf { tile.work },
            )
        }
        ItemKind.FOLDER -> if (tile.folderStyle.isLarge) {
            LargeFolderCard(tile, modifier)
        } else {
            CustomOrOwn(tile.customIcon, greyed = false, modifier, badgeSerial = null) { FolderIcon(tile.folderPreview, modifier) }
        }
        ItemKind.WIDGET, ItemKind.STACK -> WidgetPlaceholder(tile.label, unavailable = false, modifier = modifier)
    }
}

/**
 * L4: the [custom] icon when one is set and its pack can draw it (the placeholder while it loads, so the item's own
 * icon never flashes first); otherwise the item's [own] icon.
 */
@Composable
private fun CustomOrOwn(custom: IconRef?, greyed: Boolean, modifier: Modifier, badgeSerial: Long?, own: @Composable () -> Unit) {
    when (val shown = custom?.let { rememberCustomIcon(it) }) {
        is CustomIcon.Ready -> TileIcon(shown.bitmap, greyed, modifier, badgeSerial)
        CustomIcon.Loading -> TileIcon(null, greyed, modifier)
        CustomIcon.Unavailable, null -> own()
    }
}

/**
 * An app icon alone (a drag that starts in the drawer, a search result, a list of apps). With [work], the work badge
 * is drawn over it, as everywhere outside the drawer's Work tab.
 */
@Composable
fun AppIcon(key: AppKey, greyed: Boolean, modifier: Modifier, work: Boolean = false) =
    TileIcon(rememberAppIcon(key), greyed, modifier, key.userSerial.takeIf { work })

/**
 * An icon, greyed for an app that can't be opened; with [badgeSerial] (a work profile's serial) the platform's work
 * badge is drawn over it, never baked in, so the same cached icon serves the Work tab without one.
 */
@Composable
private fun TileIcon(icon: ImageBitmap?, greyed: Boolean, modifier: Modifier, badgeSerial: Long? = null) {
    if (icon != null) {
        val badge = badgeSerial?.let { rememberWorkBadge(it) }
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = modifier
                .graphicsLayer { alpha = if (greyed) GREY_ALPHA else 1f }
                .then(if (badge != null) Modifier.workBadge(badge, if (greyed) GreyFilter else null) else Modifier),
            colorFilter = if (greyed) GreyFilter else null,
        )
    } else {
        // Until the icon is rendered, or for an app that is gone: a quiet placeholder.
        Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)))
    }
}

/**
 * Draws [badge] (an icon-sized picture with the badge in its corner) over the icon, through [colorFilter]: the icon's
 * own grey filter when it is greyed, so a paused or suspended work app's badge is grey too.
 */
fun Modifier.workBadge(badge: ImageBitmap, colorFilter: ColorFilter? = null): Modifier = drawWithContent {
    drawContent()
    drawImage(
        badge,
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        colorFilter = colorFilter,
        filterQuality = FilterQuality.Medium,
    )
}

/** A 2×2 preview of the folder's first apps on a rounded plate; a drawer folder's tile shows one too (L11). */
@Composable
internal fun FolderIcon(preview: List<AppKey>, modifier: Modifier) {
    Box(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f))
            .padding(6.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in 0 until 2) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (column in 0 until 2) {
                        val key = preview.getOrNull(row * 2 + column)
                        Box(Modifier.weight(1f).fillMaxSize()) {
                            if (key != null) {
                                val icon = rememberAppIcon(key)
                                if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One line of text; when it doesn't fit, the end fades out instead of being cut off with an ellipsis. */
@Composable
internal fun FadingLabel(text: String, style: TextStyle, greyed: Boolean, modifier: Modifier = Modifier) {
    var overflows by remember(text) { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Text(
        text = text,
        style = style,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        textAlign = TextAlign.Center,
        onTextLayout = { overflows = it.hasVisualOverflow },
        modifier = modifier
            .graphicsLayer {
                alpha = if (greyed) GREY_LABEL_ALPHA else 1f
                compositingStrategy = if (overflows) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                if (overflows) {
                    val fade = if (rtl) {
                        Brush.horizontalGradient(0f to Color.Transparent, FADE_START to Color.Black)
                    } else {
                        Brush.horizontalGradient(1f - FADE_START to Color.Black, 1f to Color.Transparent)
                    }
                    drawRect(fade, blendMode = BlendMode.DstIn)
                }
            },
    )
}

private const val PRESSED_SCALE = 0.88f
private const val LARGE_PRESSED_SCALE = 0.96f
private const val GREY_ALPHA = 0.5f
private const val GREY_LABEL_ALPHA = 0.6f
private const val FADE_START = 0.2f

private val GreyFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
