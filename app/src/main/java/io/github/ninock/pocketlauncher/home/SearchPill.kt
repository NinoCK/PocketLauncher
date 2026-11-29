package io.github.ninock.pocketlauncher.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import kotlin.math.roundToInt

const val SEARCH_PILL_TAG = "search_pill"

/** Height of the pill itself; the workspace adds its padding around it. */
val SearchPillHeight = 56.dp

/**
 * The search pill, under the dock or at the top. Tap searches, long-press opens settings. Pressing it morphs the pill's
 * corners tighter and spins the cookie-shaped badge, both on the Expressive fast spatial spring.
 *
 * [items] (batch I) are the bar's own buttons and chips, at its end, opposite the hint; each takes its own taps. They
 * get the pill's bounds in the root (read when asked, never in composition), for what opens anchored to the bar.
 */
@Composable
fun SearchPill(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    items: (@Composable RowScope.(bar: () -> Rect) -> Unit)? = null,
) {
    val bounds = remember { arrayOf(Rect.Zero) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val corner by animateFloatAsState(if (pressed) PRESSED_CORNER else RESTING_CORNER, spring, label = "pillCorner")
    val spin by animateFloatAsState(if (pressed) PRESSED_SPIN else 0f, spring, label = "badgeSpin")
    val squash by animateFloatAsState(if (pressed) PRESSED_SQUASH else 1f, spring, label = "pillSquash")
    val badgeShape = MaterialShapes.Cookie4Sided.toShape()
    val label = stringResource(R.string.search_pill_hint)
    Box(
        modifier
            .testTag(SEARCH_PILL_TAG)
            .fillMaxWidth()
            .height(SearchPillHeight)
            .then(if (items != null) Modifier.onGloballyPositioned { bounds[0] = it.boundsInRoot() } else Modifier)
            .graphicsLayer {
                scaleX = squash
                scaleY = squash
                shape = RoundedCornerShape(percent = corner.roundToInt().coerceIn(0, 50))
                clip = true
            }
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.Button,
                onClickLabel = label,
                onLongClickLabel = stringResource(R.string.search_pill_settings),
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(Modifier.padding(start = 8.dp, end = if (items != null) 8.dp else 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .graphicsLayer { rotationZ = spin }
                    .clip(badgeShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = -spin },
                )
            }
            Spacer(Modifier.width(12.dp))
            if (items == null) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                items { bounds[0] }
            }
        }
    }
}

private const val RESTING_CORNER = 50f
private const val PRESSED_CORNER = 30f
private const val PRESSED_SPIN = 45f
private const val PRESSED_SQUASH = 0.97f
