package io.github.ninock.pocketlauncher.home.widget

import android.os.Build
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.widgets.CellSize
import io.github.ninock.pocketlauncher.icons.rememberWidgetIcon
import io.github.ninock.pocketlauncher.widgets.WidgetHost
import io.github.ninock.pocketlauncher.widgets.WidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What a widget will look like, fitted into the available space (spec §5.1's picker): its preview layout on API 31+
 * when the provider has one (inflated at the widget's real size, [span] cells of [cell], then scaled down), else its
 * preview image, else its icon in the icon shape. The preview takes no touches; whatever holds it handles taps and
 * long presses.
 */
@Composable
fun WidgetPreview(host: WidgetHost, provider: WidgetProvider, span: Span, cell: CellSize, modifier: Modifier = Modifier) {
    val info = provider.info
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.previewLayout != 0) {
            val realW = cell.widthDp * span.w
            val realH = cell.heightDp * span.h
            val scale = min(1f, min(maxWidth.value / realW, maxHeight.value / realH))
            // The preview's RemoteViews are made off the main thread (package-manager work), once per provider.
            val views by produceState(host.cachedPreviewRemoteViews(info), info) {
                if (value == null) value = withContext(Dispatchers.IO) { host.previewRemoteViews(info) }
            }
            val prepared = views
            // Keyed on what it shows: a card slot that now holds another provider makes its own view.
            if (prepared != null) key(prepared) {
                AndroidView(
                    factory = { context -> host.previewView(info, prepared) ?: View(context) },
                    modifier = Modifier
                        .requiredSize(realW.dp, realH.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        },
                )
            }
        } else {
            val maxPx = with(LocalDensity.current) { maxOf(maxWidth, maxHeight).toPx() }.roundToInt().coerceIn(1, MAX_PREVIEW_PX)
            val image by produceState<ImageBitmap?>(null, info, maxPx) {
                value = withContext(Dispatchers.IO) { host.previewImage(info, maxPx) }?.asImageBitmap()
            }
            val bitmap = image
            // Without a preview: the provider's icon, in the icon shape like the app icons around it.
            val icon = if (bitmap == null) rememberWidgetIcon(info) else null
            when {
                bitmap != null -> Image(bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                icon != null -> Image(icon, contentDescription = null, modifier = Modifier.size(48.dp))
                else -> Box(Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant))
            }
        }
        // Over the preview: it never sees a touch (a preview layout may have clickable views).
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}

/** Preview images are loaded no larger than this on their longer side. */
private const val MAX_PREVIEW_PX = 720
