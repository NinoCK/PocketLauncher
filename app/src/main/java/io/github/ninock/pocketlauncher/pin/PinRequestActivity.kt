package io.github.ninock.pocketlauncher.pin

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Bundle
import android.os.Process
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import io.github.ninock.pocketlauncher.AppGraph
import io.github.ninock.pocketlauncher.PocketLauncherApp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.placeOnPage
import io.github.ninock.pocketlauncher.core.layout.removeItem
import io.github.ninock.pocketlauncher.core.layout.resolveGeometry
import io.github.ninock.pocketlauncher.core.widgets.HomeSpot
import io.github.ninock.pocketlauncher.core.widgets.WidgetChoice
import io.github.ninock.pocketlauncher.core.widgets.WidgetSpans
import io.github.ninock.pocketlauncher.core.widgets.hasRoomFor
import io.github.ninock.pocketlauncher.core.widgets.newWidgetItem
import io.github.ninock.pocketlauncher.core.widgets.placeWidget
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.home.GridArea
import io.github.ninock.pocketlauncher.home.gridAreaFor
import io.github.ninock.pocketlauncher.home.widget.WidgetPreview
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme
import io.github.ninock.pocketlauncher.widgets.WidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * "Add to home screen" from other apps (spec §6.4): a small transparent activity for `CONFIRM_PIN_SHORTCUT` and
 * `CONFIRM_PIN_APPWIDGET`. It is its own window (not home's), so it may draw a normal Compose card. A request from a
 * profile the launcher doesn't show (private space) is refused before any card shows.
 * - A shortcut request shows the shortcut; Add places it on the home page in view (its first free cell, else a later
 *   or new page), through the single layout writer, and only then accepts the request, which pins the shortcut. If
 *   accepting fails, the placed item is taken back off.
 * - A widget request shows the widget's preview and size; Add binds it under the launcher's own widget host (asking
 *   the user to allow it when needed), places it the same way, and only then accepts the request with the bound
 *   `EXTRA_APPWIDGET_ID`. Any failure on the way frees the widget id, and a refused accept takes the widget back off.
 */
class PinRequestActivity : ComponentActivity() {
    private val graph: AppGraph get() = (application as PocketLauncherApp).graph

    /** A widget id allocated for this request and not yet placed and accepted; freed if the window goes meanwhile. */
    private var pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var bindResult: CompletableDeferred<Boolean>? = null
    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        bindResult?.complete(it.resultCode == RESULT_OK)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PENDING_WIDGET, pendingWidgetId)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated while a widget was being bound (the bind screen was up): that add can't go on, so its id is freed.
        savedInstanceState?.getInt(KEY_PENDING_WIDGET, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?.takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
            ?.let { stale -> graph.widgets.release(setOf(stale)) }
        val launcherApps = getSystemService(LauncherApps::class.java)
        val request = try {
            launcherApps.getPinItemRequest(intent)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unreadable pin request", e)
            null
        }
        if (request == null || !request.isValid) {
            finish()
            return
        }
        when (request.requestType) {
            LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT -> showShortcutRequest(request)
            LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET -> showWidgetRequest(request)
            else -> finish()
        }
    }

    // Shortcuts.

    private fun showShortcutRequest(request: LauncherApps.PinItemRequest) {
        val shortcut = request.shortcutInfo
        if (shortcut == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            // Only the personal and work profiles: a request from private space is refused before anything shows,
            // and never stored.
            val serial = withContext(Dispatchers.IO) { graph.catalog.shownSerialOf(shortcut.userHandle ?: Process.myUserHandle()) }
            if (serial == null) {
                done(getString(R.string.pin_failed))
                return@launch
            }
            enableEdgeToEdge()
            setContent {
                val theme = rememberUserTheme()
                PocketLauncherTheme(darkTheme = theme.dark, dynamicColor = theme.dynamicColor) {
                    var adding by remember { mutableStateOf(false) }
                    ShortcutCard(
                        shortcut = shortcut,
                        adding = adding,
                        onAdd = {
                            adding = true
                            lifecycleScope.launch { addShortcut(request, shortcut, serial) }
                        },
                        onCancel = ::finish,
                    )
                }
            }
        }
    }

    /** Places [shortcut] (of the profile [serial]) on home, then accepts [request]; reports the outcome and closes. */
    private suspend fun addShortcut(request: LauncherApps.PinItemRequest, shortcut: ShortcutInfo, serial: Long) {
        awaitGeometry()
        val item = LayoutItem(
            id = UUID.randomUUID().toString(),
            kind = ItemKind.SHORTCUT,
            container = Container.Page(""),
            target = ItemTarget.shortcut(shortcut.`package`, shortcut.id, serial),
            label = (shortcut.shortLabel ?: shortcut.longLabel ?: shortcut.id).toString(),
        )
        val page = currentPageIndex()
        // The system pins the shortcut when the request is accepted, so the edit doesn't pin it itself.
        val result = graph.editor.edit(syncPins = false) { layout, geometry ->
            placeOnPage(layout, item, page.coerceIn(0, layout.pages.size), geometry.grid) { UUID.randomUUID().toString() }
        }
        if (result !is EditResult.Saved) {
            done(getString(R.string.pin_failed))
            return
        }
        if (!accept(request, null)) {
            takeBack(item.id)
            return
        }
        done(getString(R.string.pin_added, pageOf(result, item.id) + 1))
    }

    // Widgets.

    private fun showWidgetRequest(request: LauncherApps.PinItemRequest) {
        val info = try {
            request.getAppWidgetProviderInfo(this)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unreadable widget pin request", e)
            null
        }
        if (info == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            // Only the personal and work profiles: a widget from private space is refused before anything shows, and
            // never bound or stored.
            val serial = withContext(Dispatchers.IO) { graph.catalog.shownSerialOf(info.profile) }
            if (serial == null) {
                done(getString(R.string.pin_failed))
                return@launch
            }
            enableEdgeToEdge()
            setContent {
                val theme = rememberUserTheme()
                PocketLauncherTheme(darkTheme = theme.dark, dynamicColor = theme.dynamicColor) {
                    var adding by remember { mutableStateOf(false) }
                    WidgetCard(
                        info = info,
                        adding = adding,
                        onAdd = {
                            adding = true
                            lifecycleScope.launch { addWidget(request, info, serial) }
                        },
                        onCancel = ::finish,
                    )
                }
            }
        }
    }

    /** The spans [info]'s widget gets on home's grid: the widget host's, as for every other add. */
    private fun spansOf(info: AppWidgetProviderInfo): WidgetSpans = graph.widgets.spansFor(graph.widgets.sizeSpecOf(info))

    /**
     * Binds [info]'s widget (of the profile [serial]) under the launcher's host id, places it on the page home shows
     * (its first fitting spot, else a later or new page), then accepts [request] with the widget id; reports the
     * outcome and closes.
     */
    private suspend fun addWidget(request: LauncherApps.PinItemRequest, info: AppWidgetProviderInfo, serial: Long) {
        val widgets = graph.widgets
        awaitGeometry()
        val grid = graph.layout.geometry.value?.grid
        if (grid == null) {
            done(getString(R.string.pin_failed))
            return
        }
        val spans = spansOf(info)
        val page = currentPageIndex()
        val shown = graph.layout.fitted.value?.layout ?: graph.layout.awaitLoaded()
        // Room first, so a home with no room never costs a widget id.
        if (!hasRoomFor(shown, spans.span, spans.minSpan, HomeSpot.OnPage(page), grid)) {
            done(getString(R.string.home_no_room))
            return
        }
        val provider = info.provider.flattenToString()
        val widgetId = withContext(Dispatchers.IO) { runCatching { widgets.allocate() }.getOrNull() }
        if (widgetId == null) {
            done(getString(R.string.pin_failed))
            return
        }
        pendingWidgetId = widgetId
        val boundAtOnce = withContext(Dispatchers.IO) { runCatching { widgets.bindIfAllowed(widgetId, provider, serial, spans.span) }.getOrDefault(false) }
        if (!boundAtOnce && !askToBind(widgetId, info)) {
            abandon(widgetId, getString(R.string.pin_failed))
            return
        }
        val item = newWidgetItem(UUID.randomUUID().toString(), widgetId, provider, serial, spans.span, spans.minSpan)
        val result = graph.editor.edit(syncPins = false) { layout, geometry ->
            placeWidget(layout, item, HomeSpot.OnPage(page.coerceIn(0, layout.pages.size)), geometry.grid) { UUID.randomUUID().toString() }
        }
        if (result !is EditResult.Saved) {
            abandon(widgetId, getString(if (result is EditResult.Refused) R.string.home_save_failed else R.string.pin_failed))
            return
        }
        val accepted = accept(request, Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId) })
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        if (!accepted) {
            // Taking it back off frees its id too (an edit that removes a widget does).
            takeBack(item.id)
            return
        }
        done(getString(R.string.pin_added, pageOf(result, item.id) + 1))
    }

    /** Asks the user to allow binding [widgetId] (the system's screen); true when allowed. */
    private suspend fun askToBind(widgetId: Int, info: AppWidgetProviderInfo): Boolean {
        val answer = CompletableDeferred<Boolean>()
        bindResult = answer
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        try {
            bindWidget.launch(intent)
        } catch (_: ActivityNotFoundException) {
            return false
        }
        return answer.await()
    }

    /** Frees [widgetId], which was never placed, and closes with [message]. */
    private suspend fun abandon(widgetId: Int, message: String) {
        withContext(Dispatchers.IO) { graph.widgets.delete(widgetId) }
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        done(message)
    }

    // Shared.

    /** Accepts [request] (with [extras] for a widget); false when the system refused or it was no longer valid. */
    private suspend fun accept(request: LauncherApps.PinItemRequest, extras: Bundle?): Boolean = try {
        withContext(Dispatchers.IO) { request.isValid && (if (extras == null) request.accept() else request.accept(extras)) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        Log.w(TAG, "Pin request could not be accepted", e)
        false
    }

    /** The request wasn't accepted: the placed item [itemId] is taken back off. If even that can't be saved, say so. */
    private suspend fun takeBack(itemId: String) {
        val takenBack = graph.editor.edit(syncPins = false) { layout, _ -> removeItem(layout, itemId) }
        if (takenBack is EditResult.Saved || takenBack is EditResult.Unchanged) {
            done(getString(R.string.pin_failed))
        } else {
            Log.w(TAG, "Pin request refused, and its item couldn't be taken off home: $takenBack")
            done(getString(R.string.pin_failed_left_on_home))
        }
    }

    private fun pageOf(result: EditResult.Saved, itemId: String): Int =
        result.layout.pages.indexOfFirst { p -> result.layout.itemsOnPage(p.id).any { it.id == itemId } }

    private fun done(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    /** The page home shows (or its default page, when home hasn't shown one in this process). */
    private suspend fun currentPageIndex(): Int {
        val layout = graph.layout.awaitLoaded()
        graph.currentPageId.value?.let { id -> layout.pageIndex(id).takeIf { it >= 0 }?.let { return it } }
        return graph.settings.flow(Prefs.DefaultPage).first().coerceIn(0, (layout.pages.size - 1).coerceAtLeast(0))
    }

    /**
     * Home reports its grid when it lays out; when it hasn't in this process (the launcher was started for this
     * request), the grid is worked out from this window, exactly as home would.
     */
    private suspend fun awaitGeometry() {
        if (withTimeoutOrNull(GEOMETRY_WAIT_MS) { graph.layout.geometry.filterNotNull().first() } != null) return
        val area = graph.homeArea.value ?: windowArea ?: return
        val geometry = resolveGeometry(
            graph.settings.flow(Prefs.HomeColumns).first(),
            graph.settings.flow(Prefs.HomeRows).first(),
            graph.settings.flow(Prefs.DockSlots).first(),
            area.widthDp,
            area.heightDp,
        )
        if (graph.layout.geometry.value == null) graph.layout.setGeometry(geometry)
    }

    /** This window's estimate of home's grid area, measured by the card's layout. */
    private var windowArea: GridArea? = null

    @Composable
    private fun ShortcutCard(shortcut: ShortcutInfo, adding: Boolean, onAdd: () -> Unit, onCancel: () -> Unit) {
        val icon by produceState<ImageBitmap?>(null, shortcut) { value = withContext(Dispatchers.IO) { shortcutIcon(shortcut) } }
        val appLabel by produceState<String?>(null, shortcut) { value = withContext(Dispatchers.IO) { appLabel(shortcut) } }
        PinSheet(R.string.pin_title, adding, onAdd, onCancel) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val bitmap = icon
                if (bitmap != null) {
                    Image(bitmap, contentDescription = null, modifier = Modifier.size(48.dp))
                } else {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
                }
                Column(Modifier.weight(1f)) {
                    Text((shortcut.shortLabel ?: shortcut.longLabel ?: "").toString(), style = MaterialTheme.typography.titleMedium)
                    appLabel?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }

    /** A widget request's card: the widget's preview at its size on home, its name, its app and its size in cells. */
    @Composable
    private fun WidgetCard(info: AppWidgetProviderInfo, adding: Boolean, onAdd: () -> Unit, onCancel: () -> Unit) {
        val widgets = graph.widgets
        val spans = remember(info) { spansOf(info) }
        val cell = remember { widgets.cellSizeNow() }
        val labels by produceState<Pair<String, String>?>(null, info) {
            value = withContext(Dispatchers.IO) { widgetLabel(info) to widgetAppLabel(info) }
        }
        val provider = remember(info, labels) {
            val (label, app) = labels ?: ("" to "")
            WidgetProvider(WidgetChoice(info.provider.flattenToString(), 0, info.provider.packageName, label, app), info, widgets.sizeSpecOf(info))
        }
        PinSheet(R.string.pin_widget_title, adding, onAdd, onCancel) {
            WidgetPreview(widgets, provider, spans.span, cell, Modifier.fillMaxWidth().height(WidgetPreviewHeight))
            Column {
                labels?.let { (label, app) ->
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    Text(app, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    stringResource(R.string.widget_size, spans.span.w, spans.span.h),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    /** The request's card at the bottom, over a scrim: [title], [content], then Cancel and Add. A tap outside cancels. */
    @Composable
    private fun PinSheet(title: Int, adding: Boolean, onAdd: () -> Unit, onCancel: () -> Unit, content: @Composable () -> Unit) {
        val insets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        Box(
            Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    if (constraints.hasBoundedHeight && constraints.maxHeight > constraints.maxWidth) {
                        windowArea = gridAreaFor(constraints.maxWidth, constraints.maxHeight, insets.getTop(this), insets.getBottom(this))
                    }
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                .pointerInput(adding) { detectTapGestures { if (!adding) onCancel() } },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .fillMaxWidth()
                    .testTag(PIN_CARD_TAG)
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
                    content()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onCancel, enabled = !adding) { Text(stringResource(R.string.pin_cancel)) }
                        Button(onClick = onAdd, enabled = !adding, modifier = Modifier.testTag(PIN_ADD_TAG)) {
                            if (adding) LoadingIndicator(Modifier.size(24.dp)) else Text(stringResource(R.string.pin_add))
                        }
                    }
                }
            }
        }
    }

    private fun shortcutIcon(shortcut: ShortcutInfo): ImageBitmap? = try {
        val size = (48 * resources.displayMetrics.density).toInt()
        getSystemService(LauncherApps::class.java)
            .getShortcutIconDrawable(shortcut, resources.displayMetrics.densityDpi)
            ?.toBitmap(size, size)
            ?.asImageBitmap()
    } catch (e: RuntimeException) {
        Log.w(TAG, "No icon for the pinned shortcut", e)
        null
    }

    private fun appLabel(shortcut: ShortcutInfo): String? = try {
        val user = shortcut.userHandle ?: Process.myUserHandle()
        getSystemService(LauncherApps::class.java).getApplicationInfo(shortcut.`package`, 0, user).loadLabel(packageManager).toString()
    } catch (_: Exception) {
        null
    }

    private fun widgetLabel(info: AppWidgetProviderInfo): String = try {
        info.loadLabel(packageManager)
    } catch (_: RuntimeException) {
        null
    } ?: info.provider.className.substringAfterLast('.')

    private fun widgetAppLabel(info: AppWidgetProviderInfo): String = try {
        getSystemService(LauncherApps::class.java).getApplicationInfo(info.provider.packageName, 0, info.profile).loadLabel(packageManager).toString()
    } catch (_: Exception) {
        info.provider.packageName
    }

    companion object {
        private const val TAG = "PinRequest"
        private const val GEOMETRY_WAIT_MS = 1_500L
        private const val KEY_PENDING_WIDGET = "pending_widget_id"
        private val WidgetPreviewHeight = 140.dp
        const val PIN_CARD_TAG = "pin_card"
        const val PIN_ADD_TAG = "pin_add"
    }
}
