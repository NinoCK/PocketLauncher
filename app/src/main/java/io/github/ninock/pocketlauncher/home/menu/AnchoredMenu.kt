package io.github.ninock.pocketlauncher.home.menu

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.TransformResult
import androidx.graphics.shapes.rectangle
import io.github.ninock.pocketlauncher.home.HomeState
import io.github.ninock.pocketlauncher.ui.theme.Motion
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The menu showing in [state], if any: drawn over everything else in home's own tree. */
@Composable
fun MenuLayer(state: HomeState) {
    val request = state.menu ?: return
    androidx.compose.runtime.key(request) { AnchoredMenu(request, onDismiss = { state.closeMenu(request) }) }
}

/**
 * [request]'s menu: a column of [MenuGroup]s next to its anchor, over a transparent scrim that takes the next tap
 * outside (closing the menu, so that tap can't also open what lies under it). It enters growing out of the anchor
 * with an Expressive shape morph, a soft cookie opening into the menu's own outline, on [Motion.menuOpen].
 */
@Composable
private fun AnchoredMenu(request: MenuRequest, onDismiss: () -> Unit) {
    val shown = remember { mutableStateOf(request.content) }
    val scope = remember(onDismiss) {
        object : MenuScope {
            override fun dismiss() = onDismiss()

            override fun replace(content: @Composable MenuScope.() -> Unit) {
                shown.value = content
            }
        }
    }
    // Set by the layout: true when the menu sits above its anchor, so it grows from its bottom edge.
    val placedAbove = remember { booleanArrayOf(true) }
    val progress = remember { Animatable(0f) }
    val spec = Motion.menuOpen<Float>()
    LaunchedEffect(Unit) { progress.animateTo(1f, spec) }
    val reveal = remember { RevealShapes() }
    val anchor = request.anchor
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(request) {
                detectTapGestures {
                    onDismiss()
                    request.onOutsideTap?.invoke()
                }
            }
            // The rename field's keyboard pushes the menu up instead of covering it.
            .imePadding(),
    ) {
        Layout(
            content = {
                Column(
                    Modifier
                        .testTag(request.tag)
                        .then(
                            request.width?.let { Modifier.width(it) }
                                ?: Modifier.width(IntrinsicSize.Max).widthIn(min = MenuMinWidth, max = request.maxWidth ?: MenuMaxWidth),
                        )
                        .graphicsLayer {
                            val p = progress.value
                            val s = lerp(ENTER_SCALE, 1f, p.coerceIn(0f, 1.2f))
                            scaleX = s
                            scaleY = s
                            alpha = (p * 1.6f).coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(0.5f, if (placedAbove[0]) 1f else 0f)
                            shape = reveal.at(p.coerceIn(0f, 1f))
                            clip = p < 1f
                        }
                        // A tap on the menu itself is the menu's, not the scrim's.
                        .pointerInput(Unit) { detectTapGestures { } }
                        .animateContentSize(Motion.menuResize()),
                    verticalArrangement = Arrangement.spacedBy(MenuGroupGap),
                ) { shown.value(scope) }
            },
        ) { measurables, constraints ->
            val margin = Margin.roundToPx()
            val gap = AnchorGap.roundToPx()
            val placeable = measurables.single().measure(
                Constraints(maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(0), maxHeight = (constraints.maxHeight - 2 * margin).coerceAtLeast(0)),
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                val x = (anchor.center.x - placeable.width / 2f).roundToInt().coerceIn(margin, (constraints.maxWidth - margin - placeable.width).coerceAtLeast(margin))
                val above = anchor.top - gap - placeable.height
                val below = anchor.bottom + gap
                val y = when {
                    above >= margin -> above
                    below + placeable.height <= constraints.maxHeight - margin -> below
                    else -> (constraints.maxHeight - margin - placeable.height).toFloat()
                }.roundToInt().coerceAtLeast(margin)
                placedAbove[0] = y + placeable.height <= anchor.top
                placeable.place(x, y)
            }
        }
    }
}

/**
 * The shapes of the menu's entrance: a soft cookie (as tall and wide as the menu's shorter side, centred) morphing
 * into the menu's outline, a plain rectangle, so the groups' own rounded corners show once it has opened. One morph per
 * menu size, kept. It is made with the menu's longer side as 1 and its path scaled up: past about 1000 px, floats are too
 * coarse for the shapes library, which refuses the cookie as not contiguous (a tall menu crashed).
 */
private class RevealShapes {
    private var size = Size.Unspecified
    private var morph: Morph? = null

    fun at(progress: Float): Shape = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
            if (size.width <= 0f || size.height <= 0f) return Outline.Rectangle(Rect(0f, 0f, 0f, 0f))
            val scale = max(size.width, size.height)
            return Outline.Generic(morphFor(size / scale).toPath(progress, Path()).apply { transform(Matrix().apply { scale(scale, scale) }) })
        }
    }

    private fun morphFor(size: Size): Morph {
        morph?.takeIf { this.size == size }?.let { return it }
        val side = min(size.width, size.height)
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val start = MaterialShapes.Cookie9Sided.transformed { x, y -> TransformResult(left + x * side, top + y * side) }
        val end = RoundedPolygon.rectangle(
            width = size.width,
            height = size.height,
            rounding = CornerRounding(side * 0.02f),
            centerX = size.width / 2f,
            centerY = size.height / 2f,
        )
        return Morph(start, end).also {
            this.size = size
            morph = it
        }
    }
}

/** One rounded group of a menu: its items on a raised surface. Menus stack groups with a small gap. */
@Composable
fun MenuGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
}

/** A menu row: [icon], [label] and an optional [trailing] control. */
@Composable
fun MenuItem(
    label: String,
    icon: Painter?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = MenuItemHeight)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = MenuRowInset, end = if (trailing != null) 4.dp else MenuRowInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            leading != null -> Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { leading() }
            icon != null -> Icon(icon, contentDescription = null, tint = if (enabled) scheme.onSurfaceVariant else color, modifier = Modifier.size(24.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

private val MenuMinWidth = 200.dp
private val MenuMaxWidth = 280.dp
/** A menu row's least height; other controls in a menu (the folder size group's segments) match it. */
internal val MenuItemHeight = 48.dp

/** Where a menu row's content starts (and ends) inside its group; a group's header and controls line up with it. */
internal val MenuRowInset = 16.dp
private val MenuGroupGap = 4.dp
private val Margin = 12.dp
private val AnchorGap = 8.dp
private const val ENTER_SCALE = 0.7f
