package io.github.ninock.pocketlauncher.lab

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.ninock.pocketlauncher.home.homeGestures
import io.github.ninock.pocketlauncher.core.gestures.SwipeDirection
import io.github.ninock.pocketlauncher.ui.theme.PocketLauncherTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Debug-only throwaway spike: how does a Compose root gesture modifier coexist with a real
 * AppWidgetHostView inside a HorizontalPager? Findings go in docs/notes/2026-11-28-gesture-lab.md.
 *
 * Configure activities: providers that have one are NOT skipped; the configure activity runs via
 * AppWidgetHost.startAppWidgetConfigureActivityForResult before the widget is shown.
 */
class GestureLabActivity : ComponentActivity() {

    private val lab = LabState()
    private val widgetManager by lazy { AppWidgetManager.getInstance(this) }
    private val host by lazy {
        LabHost(applicationContext) { disallow -> lab.onDisallowCalled(disallow) }
    }

    private val bindLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = lab.pendingId
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return@registerForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            lab.log("bind permission granted id=$id")
            afterBind(id)
        } else {
            lab.log("bind cancelled, deleting id=$id")
            cancelPending()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Lab-only: reset every widget id under host 0x1AB so ids orphaned by recreation or process death don't leak.
        host.deleteHost()
        setContent {
            PocketLauncherTheme {
                LabScreen(
                    lab = lab,
                    providers = widgetManager.installedProviders,
                    onPick = ::startBind,
                    onClear = ::clearWidget,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        host.startListening()
    }

    override fun onStop() {
        host.stopListening()
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) clearWidget()
        super.onDestroy()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CONFIGURE) return
        val id = lab.pendingId
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        if (resultCode == RESULT_OK) {
            lab.log("configured id=$id")
            showWidget(id)
        } else {
            lab.log("configure cancelled, deleting id=$id")
            cancelPending()
        }
    }

    private fun startBind(info: AppWidgetProviderInfo) {
        clearWidget()
        val id = host.allocateAppWidgetId()
        lab.pendingId = id
        lab.pendingInfo = info
        lab.log("allocated id=$id for ${info.provider.flattenToShortString()}")
        if (widgetManager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)) {
            lab.log("bound without prompt")
            afterBind(id)
        } else {
            lab.log("asking for bind permission")
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            bindLauncher.launch(intent)
        }
    }

    private fun afterBind(id: Int) {
        val info = lab.pendingInfo ?: return cancelPending()
        if (info.configure != null) {
            lab.log("running configure activity ${info.configure.flattenToShortString()}")
            host.startAppWidgetConfigureActivityForResult(this, id, 0, REQUEST_CONFIGURE, null)
        } else {
            showWidget(id)
        }
    }

    private fun showWidget(id: Int) {
        val info = widgetManager.getAppWidgetInfo(id) ?: return cancelPending()
        lab.shown = LabWidget(id, host.createView(applicationContext, id, info))
        lab.pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
        lab.pendingInfo = null
        lab.log("showing widget id=$id")
    }

    private fun cancelPending() {
        val id = lab.pendingId
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) host.deleteAppWidgetId(id)
        lab.pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
        lab.pendingInfo = null
    }

    private fun clearWidget() {
        cancelPending()
        lab.shown?.let { host.deleteAppWidgetId(it.id) }
        lab.shown = null
    }

    private companion object {
        const val REQUEST_CONFIGURE = 0x1AC
    }
}

private class LabHost(context: Context, private val onDisallow: (Boolean) -> Unit) :
    AppWidgetHost(context, 0x1AB) {
    override fun onCreateView(
        context: Context,
        appWidgetId: Int,
        appWidget: AppWidgetProviderInfo?,
    ): AppWidgetHostView = LabHostView(context, onDisallow)
}

private class LabHostView(context: Context, private val onDisallow: (Boolean) -> Unit) :
    AppWidgetHostView(context) {
    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        onDisallow(disallowIntercept)
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }
}

private class LabWidget(val id: Int, val view: AppWidgetHostView)

/** Event log plus the per-gesture counters used to answer "does the root still see moves?". */
private class LabState {
    val events = mutableStateListOf<String>()
    var shown by mutableStateOf<LabWidget?>(null)
    var pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    var pendingInfo: AppWidgetProviderInfo? = null

    private var disallowSeen = false
    var movesAfterDisallow = 0
    var disallowCalls = 0

    fun log(message: String) {
        events.add(0, "${SystemClock.uptimeMillis() % 100_000} $message")
        while (events.size > MAX_EVENTS) events.removeAt(events.lastIndex)
    }

    fun onGestureStart() {
        disallowSeen = false
        movesAfterDisallow = 0
        disallowCalls = 0
    }

    fun onDisallowCalled(disallow: Boolean) {
        disallowCalls++
        if (disallow) disallowSeen = true
        log("widget view requestDisallowIntercept($disallow)")
    }

    fun onRootMove() {
        if (disallowSeen) movesAfterDisallow++
    }

    private companion object {
        const val MAX_EVENTS = 20
    }
}

@Composable
private fun LabScreen(
    lab: LabState,
    providers: List<AppWidgetProviderInfo>,
    onPick: (AppWidgetProviderInfo) -> Unit,
    onClear: () -> Unit,
) {
    val pagerState = rememberPagerState { 2 }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { lab.log("page -> $it") }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .rootObserver(lab, pagerState)
                .homeGestures(
                    onClaim = { dir, _ ->
                        val claim = dir == SwipeDirection.UP || dir == SwipeDirection.DOWN
                        lab.log("claim $dir -> $claim (page ${pagerState.currentPage})")
                        claim
                    },
                    onDrag = {},
                    onRelease = { v -> lab.log("claimed gesture released vy=${v.y.toInt()}") },
                ),
        ) { page ->
            if (page == 0) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Page 0: plain. Swipe left to the widget page.")
                }
            } else {
                WidgetPage(lab, providers, onPick, onClear)
            }
        }
        LogPanel(lab)
    }
}

/** Observes every pointer event on the Initial pass without consuming, to log what the root sees. */
private fun Modifier.rootObserver(lab: LabState, pager: androidx.compose.foundation.pager.PagerState): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            lab.onGestureStart()
            val startPage = pager.currentPage
            var total = Offset.Zero
            var moves = 0
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.type == PointerEventType.Move) {
                    moves++
                    lab.onRootMove()
                    total += change.position - change.previousPosition
                }
                if (!change.pressed) {
                    val held = change.uptimeMillis - down.uptimeMillis
                    lab.log(
                        "gesture end: ${held}ms moves=$moves d=(${total.x.toInt()},${total.y.toInt()}) " +
                            "disallowCalls=${lab.disallowCalls} rootMovesAfterDisallow=${lab.movesAfterDisallow} " +
                            "page $startPage->${pager.currentPage}",
                    )
                    break
                }
            }
        }
    }

@Composable
private fun WidgetPage(
    lab: LabState,
    providers: List<AppWidgetProviderInfo>,
    onPick: (AppWidgetProviderInfo) -> Unit,
    onClear: () -> Unit,
) {
    val shown = lab.shown
    if (shown != null) {
        Column(Modifier.fillMaxSize()) {
            Button(onClick = onClear, modifier = Modifier.padding(4.dp)) { Text("Change widget") }
            AndroidView(
                factory = {
                    // The same cached view is re-added when the page recomposes; detach it from any old holder first.
                    (shown.view.parent as? ViewGroup)?.removeView(shown.view)
                    shown.view
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    } else {
        val pm = LocalContext.current.packageManager
        val labels by produceState(emptyList<Pair<AppWidgetProviderInfo, String>>(), providers) {
            // Label loading touches PackageManager, so keep it off the main thread.
            value = withContext(Dispatchers.IO) { providers.map { it to it.loadLabel(pm) } }
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(labels) { (info, label) ->
                val tag = if (info.configure != null) " [configure]" else ""
                Text(
                    "$label$tag\n${info.provider.packageName}",
                    fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(info) }.padding(8.dp),
                )
            }
        }
    }
}

@Composable
private fun LogPanel(lab: LabState) {
    Column(
        Modifier
            .fillMaxWidth()
            .height(230.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
    ) {
        lab.events.forEach { Text(it, fontSize = 9.sp, lineHeight = 11.sp) }
    }
}
