package io.github.ninock.pocketlauncher.notifications

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.notifications.IconDot
import io.github.ninock.pocketlauncher.core.notifications.NotificationDots
import kotlin.math.max
import kotlin.math.min

/**
 * L1: where a window's icons read their notification dots from. The home window provides it (home, the dock, folders,
 * the drawer and its recents); elsewhere (the settings preview, tests) it is null and no icon has a dot.
 */
val LocalNotificationDots = staticCompositionLocalOf<NotificationDotSource?> { null }

/** The live [NotificationDots] of a window, and the one look all its dots share ([rememberNotificationDotSource]). */
@Stable
class NotificationDotSource internal constructor(internal val dots: State<NotificationDots>, internal val look: DotLook)

/**
 * How dots look (L1): the theme's primary colour, calm and the launcher's own, in a thin ring of the surface colour
 * that sets it off from the icon under it and from a wallpaper of any lightness; a count in the on-primary colour.
 */
@Immutable
internal class DotLook(val fill: Color, val ring: Color, val text: Color, val font: TextStyle, val measurer: TextMeasurer)

/**
 * The source of [dots] for [LocalNotificationDots], in the current theme's colours: one per window, so its icons share
 * one text measurer for the counts.
 */
@Composable
fun rememberNotificationDotSource(dots: State<NotificationDots>): NotificationDotSource {
    val scheme = MaterialTheme.colorScheme
    val font = MaterialTheme.typography.labelSmall
    val measurer = rememberTextMeasurer(cacheSize = COUNT_LAYOUTS)
    return remember(dots, scheme.primary, scheme.surface, scheme.onPrimary, font, measurer) {
        NotificationDotSource(dots, DotLook(scheme.primary, scheme.surface, scheme.onPrimary, font, measurer))
    }
}

/** What one icon draws for its notifications ([rememberNotificationDot]), and what a screen reader says for it. */
@Immutable
class NotificationDot internal constructor(internal val shown: IconDot, internal val look: DotLook, internal val description: String)

/**
 * The dot of an icon standing for [apps] (one app, or a small folder's apps), or null when it has none: no
 * notifications, dots off, or no [LocalNotificationDots] here. It follows the notifications live, and only an icon
 * whose own dot changes is composed again.
 */
@Composable
fun rememberNotificationDot(apps: List<AppKey>): NotificationDot? {
    val source = LocalNotificationDots.current
    if (source == null || apps.isEmpty()) return null
    val shown by remember(source, apps) { derivedStateOf { source.dots.value.dotOf(apps) } }
    val description = when (val dot = shown) {
        IconDot.None -> return null
        IconDot.Plain -> stringResource(R.string.a11y_notification_dot)
        is IconDot.Count -> pluralStringResource(R.plurals.a11y_notification_count, dot.count, dot.count)
    }
    return remember(shown, source, description) { NotificationDot(shown, source.look, description) }
}

/**
 * Draws [dot] over the icon this modifies, at its top end corner, scaled to the icon (spec §6.5: an overlay, never
 * baked into the cached icon); a screen reader hears it after the icon's name. Null draws nothing.
 *
 * A plain dot is about a fifth of the icon wide; a count is a pill nearly a third of the icon high, as wide as its
 * number needs, its end edge kept within the icon's. The count's text follows the icon's size, not the font scale, so it always
 * fits its pill.
 */
fun Modifier.notificationDot(dot: NotificationDot?): Modifier {
    if (dot == null) return this
    return drawWithContent {
        drawContent()
        drawDot(dot)
    }.semantics { stateDescription = dot.description }
}

private fun DrawScope.drawDot(dot: NotificationDot) {
    val side = min(size.width, size.height)
    val look = dot.look
    val ring = side * RING
    val inset = side * CORNER_INSET
    val rtl = layoutDirection == LayoutDirection.Rtl
    when (val shown = dot.shown) {
        IconDot.None -> Unit
        IconDot.Plain -> {
            val center = Offset(if (rtl) inset else size.width - inset, inset)
            val radius = side * PLAIN_DIAMETER / 2
            drawCircle(look.ring, radius + ring, center)
            drawCircle(look.fill, radius, center)
        }
        is IconDot.Count -> {
            val height = side * COUNT_HEIGHT
            val style = look.font.copy(color = look.text, fontSize = (height * COUNT_TEXT).toSp(), lineHeight = TextUnit.Unspecified, letterSpacing = 0.sp)
            val text = look.measurer.measure(shown.label, style, maxLines = 1, softWrap = false)
            val width = max(height, text.size.width + height * COUNT_PADDING)
            val centerX = if (rtl) max(inset, width / 2) else min(size.width - inset, size.width - width / 2)
            val topLeft = Offset(centerX - width / 2, inset - height / 2)
            drawRoundRect(look.ring, topLeft - Offset(ring, ring), Size(width + ring * 2, height + ring * 2), CornerRadius(height / 2 + ring))
            drawRoundRect(look.fill, topLeft, Size(width, height), CornerRadius(height / 2))
            drawText(text, topLeft = Offset(centerX - text.size.width / 2f, inset - text.size.height / 2f))
        }
    }
}

/** Where a dot's centre sits from the icon's top and end edges, as a share of the icon: on a round icon's outline. */
private const val CORNER_INSET = 0.15f

/** A plain dot's diameter, as a share of the icon. */
private const val PLAIN_DIAMETER = 0.22f

/** A count's pill height, as a share of the icon (about 17 dp on a 56 dp icon, Material's large badge). */
private const val COUNT_HEIGHT = 0.3f

/** A count's text size, as a share of its pill's height. */
private const val COUNT_TEXT = 0.62f

/** The room beside a count's text, both sides together, as a share of its pill's height. */
private const val COUNT_PADDING = 0.5f

/** The ring around a dot, as a share of the icon. */
private const val RING = 0.025f

/** Count layouts the window's measurer keeps: the few numbers on screen at once. */
private const val COUNT_LAYOUTS = 16
