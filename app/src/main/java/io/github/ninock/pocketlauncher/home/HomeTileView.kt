package io.github.ninock.pocketlauncher.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.icons.rememberAppIcon
import io.github.ninock.pocketlauncher.icons.rememberShortcutIcon

/** Test tag of a home tile: this prefix plus the item id. */
const val HOME_TILE_TAG_PREFIX = "home:"

/** How labels draw over the wallpaper: dark text where the wallpaper supports it, otherwise light text with a shadow. */
@Immutable
data class HomeLabelStyle(val color: Color, val shadow: Shadow?) {
    companion object {
        fun forWallpaper(darkText: Boolean) = if (darkText) {
            HomeLabelStyle(Color(0xDE000000), null)
        } else {
            HomeLabelStyle(Color.White, Shadow(Color(0x99000000), Offset(0f, 1.5f), 6f))
        }
    }
}

/**
 * One app, shortcut or folder on home: the icon at [iconSize] and, with [showLabel], a one-line label that fades at
 * the overflow. Suspended, disabled, missing and paused apps draw greyed. A tap passes the tile's root bounds on.
 */
@Composable
fun HomeTileView(
    tile: HomeTile,
    iconSize: Dp,
    showLabel: Boolean,
    labelStyle: HomeLabelStyle,
    onClick: (HomeTile, IntRect) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (tile.kind == ItemKind.WIDGET) {
        // Widgets are hosted from milestone D on; until then the cells they cover stay empty.
        Box(modifier)
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) PRESSED_SCALE else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "press",
    )
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val clickable = tile.kind == ItemKind.APP || tile.kind == ItemKind.SHORTCUT
    Column(
        modifier
            .testTag(HOME_TILE_TAG_PREFIX + tile.id)
            .onPlaced { coordinates[0] = it }
            .then(
                if (clickable) {
                    Modifier.clickable(interactionSource = interaction, indication = null) {
                        val bounds = coordinates[0]?.takeIf { it.isAttached }?.boundsInRoot()?.roundToIntRect()
                        onClick(tile, bounds ?: IntRect.Zero)
                    }
                } else {
                    Modifier
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val iconModifier = Modifier
            .size(iconSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
        when (tile.kind) {
            ItemKind.APP -> {
                val key = tile.app
                TileIcon(key?.let { rememberAppIcon(it) }, tile.greyed, if (showLabel) null else tile.label, iconModifier)
            }
            ItemKind.SHORTCUT -> {
                val ref = tile.shortcut
                TileIcon(ref?.let { rememberShortcutIcon(it.packageName, it.shortcutId, it.userSerial) }, tile.greyed, if (showLabel) null else tile.label, iconModifier)
            }
            ItemKind.FOLDER -> FolderIcon(tile.folderPreview, iconModifier)
            ItemKind.WIDGET -> Unit
        }
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            FadingLabel(
                text = tile.label,
                style = MaterialTheme.typography.labelMedium.copy(color = labelStyle.color, shadow = labelStyle.shadow),
                greyed = tile.greyed,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
private fun TileIcon(icon: ImageBitmap?, greyed: Boolean, description: String?, modifier: Modifier) {
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = description,
            modifier = modifier.graphicsLayer { alpha = if (greyed) GREY_ALPHA else 1f },
            colorFilter = if (greyed) GreyFilter else null,
        )
    } else {
        // Until the icon is rendered, or for an app that is gone: a quiet placeholder.
        Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)))
    }
}

/** A 2×2 preview of the folder's first apps on a rounded plate. Milestone B opens folders. */
@Composable
private fun FolderIcon(preview: List<AppKey>, modifier: Modifier) {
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
private fun FadingLabel(text: String, style: TextStyle, greyed: Boolean, modifier: Modifier = Modifier) {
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
private const val GREY_ALPHA = 0.5f
private const val GREY_LABEL_ALPHA = 0.6f
private const val FADE_START = 0.2f

private val GreyFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
