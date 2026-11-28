package io.github.ninock.pocketlauncher.pin

import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import io.github.ninock.pocketlauncher.data.EditResult
import io.github.ninock.pocketlauncher.home.gridAreaFor
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import io.github.ninock.pocketlauncher.ui.theme.rememberUserTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * "Add to home screen" from other apps (spec §6.4): a small transparent activity for `CONFIRM_PIN_SHORTCUT` and
 * `CONFIRM_PIN_APPWIDGET`. It is its own window (not home's), so it may draw a normal Compose card.
 * - A shortcut request shows the shortcut; Add places it on the home page in view (its first free cell, else a later
 *   or new page), through the single layout writer, and only then accepts the request, which pins the shortcut. If
 *   accepting fails, the placed item is taken back off.
 * - A widget request is declined for now (the request is left unanswered, so the asking app gets nothing): binding
 *   widgets arrives with the widget host (Milestone D), which completes this path.
 */
class PinRequestActivity : ComponentActivity() {
    private val graph: AppGraph get() = (application as PocketLauncherApp).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        if (request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
            // Milestone D binds the widget and accepts it here.
            Log.i(TAG, "Widget pin requests are not handled yet; declined")
            finish()
            return
        }
        val shortcut = request.shortcutInfo
        if (shortcut == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            val theme = rememberUserTheme()
            PocketLauncherTheme(darkTheme = theme.dark, dynamicColor = theme.dynamicColor) {
                var adding by remember { mutableStateOf(false) }
                PinCard(
                    shortcut = shortcut,
                    adding = adding,
                    onAdd = {
                        adding = true
                        lifecycleScope.launch { add(request, shortcut) }
                    },
                    onCancel = ::finish,
                )
            }
        }
    }

    /** Places [shortcut] on home, then accepts [request]; reports the outcome and closes. */
    private suspend fun add(request: LauncherApps.PinItemRequest, shortcut: ShortcutInfo) {
        val serial = withContext(Dispatchers.IO) { userSerial(shortcut) }
        if (serial == null) {
            done(getString(R.string.pin_failed))
            return
        }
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
        val accepted = try {
            withContext(Dispatchers.IO) { request.isValid && request.accept() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w(TAG, "Pin request could not be accepted", e)
            false
        }
        if (!accepted) {
            // Take the placed item back off. If even that can't be saved, the unpinned item stays on home: say so.
            val takenBack = graph.editor.edit(syncPins = false) { layout, _ -> removeItem(layout, item.id) }
            if (takenBack is EditResult.Saved || takenBack is EditResult.Unchanged) {
                done(getString(R.string.pin_failed))
            } else {
                Log.w(TAG, "Pin request refused, and its item couldn't be taken off home: $takenBack")
                done(getString(R.string.pin_failed_left_on_home))
            }
            return
        }
        val index = result.layout.pages.indexOfFirst { p -> result.layout.itemsOnPage(p.id).any { it.id == item.id } }
        done(getString(R.string.pin_added, index + 1))
    }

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
    private var windowArea: io.github.ninock.pocketlauncher.home.GridArea? = null

    private fun userSerial(shortcut: ShortcutInfo): Long? {
        val users = getSystemService(UserManager::class.java)
        val user = shortcut.userHandle ?: Process.myUserHandle()
        return users.getSerialNumberForUser(user).takeIf { it >= 0 }
    }

    @Composable
    private fun PinCard(shortcut: ShortcutInfo, adding: Boolean, onAdd: () -> Unit, onCancel: () -> Unit) {
        val insets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        val icon by produceState<ImageBitmap?>(null, shortcut) { value = withContext(Dispatchers.IO) { shortcutIcon(shortcut) } }
        val appLabel by produceState<String?>(null, shortcut) { value = withContext(Dispatchers.IO) { appLabel(shortcut) } }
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
                    Text(stringResource(R.string.pin_title), style = MaterialTheme.typography.headlineSmall)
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
    } catch (e: Exception) {
        null
    }

    companion object {
        private const val TAG = "PinRequest"
        private const val GEOMETRY_WAIT_MS = 1_500L
        const val PIN_CARD_TAG = "pin_card"
        const val PIN_ADD_TAG = "pin_add"
    }
}
