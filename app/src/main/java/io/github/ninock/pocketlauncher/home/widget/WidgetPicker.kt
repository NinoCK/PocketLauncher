package io.github.ninock.pocketlauncher.home.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.widgets.WidgetGroup
import io.github.ninock.pocketlauncher.core.widgets.filterWidgets
import io.github.ninock.pocketlauncher.core.widgets.groupWidgets
import io.github.ninock.pocketlauncher.home.AppIcon
import io.github.ninock.pocketlauncher.home.HomeController
import io.github.ninock.pocketlauncher.home.PickerTarget
import io.github.ninock.pocketlauncher.home.drag.itemGestures
import io.github.ninock.pocketlauncher.widgets.WidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator

const val WIDGET_PICKER_TAG = "widget_picker"
const val WIDGET_PICKER_SEARCH_TAG = "widget_picker_search"

/** Test tag of a widget in the picker: this prefix plus its provider (a flattened ComponentName). */
const val WIDGET_CHOICE_TAG_PREFIX = "widget:"

/**
 * The widget picker (spec §5.1), an in-tree sheet in home's own window, never a bottom-sheet window: it slides up as
 * its own layer ([io.github.ninock.pocketlauncher.core.home.Layer.WIDGET_PICKER], in the layer stack exactly while it
 * is up), follows a drag on its handle, and closes on Back, HOME, a tap on the scrim or a drag down.
 *
 * It lists every widget of the personal and work profiles, grouped by app and searchable, each with its preview and
 * its size in cells. A tap adds a widget at the page in view's first fitting spot (or, from the panel, as a card, or
 * to a stack, which lists only the widgets that fit it); a long press picks it up and drags it, at its size on home,
 * to place it exactly.
 */
@Composable
fun WidgetPickerLayer(controller: HomeController) {
    val state = controller.state
    val visible by remember(state) { derivedStateOf { state.pickerProgress > 0f } }
    if (visible) WidgetPickerSheet(controller)
}

@Composable
private fun WidgetPickerSheet(controller: HomeController) {
    val state = controller.state
    val host = controller.widgets.host
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(host) { host.providersChanged.collect { version++ } }
    // The last list at once when nothing changed since (no loading, no binder calls); otherwise loaded off the main thread.
    val providers by produceState(host.cachedProviders(), version) {
        value = withContext(Dispatchers.IO) { host.providers() }
    }
    var query by remember { mutableStateOf("") }
    val collator = remember { Collator.getInstance().apply { strength = Collator.PRIMARY } }
    // Adding to a stack lists only the widgets that fit its span.
    val target = state.pickerTarget
    val all = remember(providers, target) {
        providers?.let { list -> groupWidgets(list.filter(controller::pickerLists).map { it.choice }, collator::compare) }
    }
    val groups = remember(all, query) { all?.let { filterWidgets(it, query) } }
    val byChoice = remember(providers) { providers.orEmpty().associateBy { it.choice.provider to it.choice.userSerial } }
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetHeight = maxHeight * SHEET_FRACTION
        val heightPx = with(density) { sheetHeight.toPx() }.coerceAtLeast(1f)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = SCRIM_ALPHA * state.pickerProgress }
                .background(scheme.scrim)
                .pointerInput(state) { detectTapGestures { state.closeWidgetPicker() } },
        )
        val token = remember { IntArray(1) }
        val drag = rememberDraggableState { dy -> state.dragPickerBy(-dy / heightPx, token[0]) }
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetHeight)
                .graphicsLayer { translationY = (1f - state.pickerProgress) * heightPx }
                .testTag(WIDGET_PICKER_TAG),
            shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerZero, bottomEnd = CornerZero),
            color = scheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            shadowElevation = 8.dp,
        ) {
            Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
                // The handle and the title: drag them down to close.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = drag,
                            orientation = Orientation.Vertical,
                            onDragStarted = {
                                keyboard?.hide()
                                token[0] = state.beginDrag()
                            },
                            onDragStopped = { velocity -> state.settlePicker(-velocity / heightPx, token[0]) },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BottomSheetDefaults.DragHandle()
                    Text(
                        stringResource(if (target is PickerTarget.Stack) R.string.menu_widget_add_to_stack else R.string.widget_picker_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = scheme.onSurface,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                SearchField(query, onQuery = { query = it }, onDone = { keyboard?.hide() })
                val list = groups
                when {
                    list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    list.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (query.isBlank()) stringResource(R.string.widget_picker_none) else stringResource(R.string.widget_picker_no_match, query),
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    else -> WidgetList(controller, list, byChoice)
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, onDone: () -> Unit) {
    TextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.widget_picker_search)) },
        leadingIcon = { Icon(rememberVectorPainter(Icons.Rounded.Search), contentDescription = null) },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { onQuery("") }) {
                    Icon(rememberVectorPainter(Icons.Rounded.Close), contentDescription = stringResource(R.string.widget_picker_clear))
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp)
            .testTag(WIDGET_PICKER_SEARCH_TAG),
    )
}

@Composable
private fun WidgetList(controller: HomeController, groups: List<WidgetGroup>, byChoice: Map<Pair<String, Long>, WidgetProvider>) {
    val listState = rememberLazyListState()
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
        for (group in groups) {
            val key = "${group.packageName}/${group.userSerial}"
            item(key = "head:$key") { GroupHeader(controller, group) }
            item(key = "row:$key") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (choice in group.choices) {
                        val provider = byChoice[choice.provider to choice.userSerial] ?: continue
                        // By provider, not by position: filtering shifts the cards, and each keeps its own preview.
                        key(choice.provider, choice.userSerial) { WidgetCard(controller, provider) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(controller: HomeController, group: WidgetGroup) {
    val key = remember(group.packageName, group.userSerial) { controller.appKeyFor(group.packageName, group.userSerial) }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (key != null) {
            AppIcon(key, greyed = false, modifier = Modifier.size(32.dp))
        } else {
            Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
        }
        Text(
            group.appLabel,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (group.work) {
            Text(
                stringResource(R.string.widget_picker_work),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/** One widget: its preview, its name and its size in cells. A tap adds it; a long press (home only) drags it. */
@Composable
private fun WidgetCard(controller: HomeController, provider: WidgetProvider) {
    val host = controller.widgets.host
    val spans = remember(provider) { controller.widgets.spansFor(provider.size) }
    val cell = remember { controller.widgets.cellSizeNow() }
    val preview = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val dragToHome = controller.state.pickerTarget == PickerTarget.Home
    val sizeLabel = stringResource(R.string.widget_size, spans.span.w, spans.span.h)
    val description = stringResource(R.string.a11y_widget_choice, provider.choice.label, spans.span.w, spans.span.h)
    val addLabel = stringResource(R.string.widget_picker_add)
    Column(
        Modifier
            .width(CardWidth)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .testTag(WIDGET_CHOICE_TAG_PREFIX + provider.choice.provider)
            .itemGestures(
                interactionSource = null,
                onTap = { controller.addWidget(provider) },
                onLongPress = if (dragToHome) {
                    { at ->
                        preview[0]?.takeIf { it.isAttached }?.let { coordinates ->
                            controller.onPickerLongPress(provider, coordinates, at) {
                                WidgetPreview(host, provider, spans.span, cell, Modifier.fillMaxSize())
                            }
                        }
                    }
                } else {
                    null
                },
            )
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                onClick(label = addLabel) {
                    controller.addWidget(provider)
                    true
                }
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WidgetPreview(
            host,
            provider,
            spans.span,
            cell,
            Modifier
                .fillMaxWidth()
                .height(PreviewHeight)
                .onPlaced { preview[0] = it },
        )
        Text(
            provider.choice.label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(sizeLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val SHEET_FRACTION = 0.86f
private const val SCRIM_ALPHA = 0.32f
private val CardWidth = 168.dp
private val PreviewHeight = 112.dp
private val CornerZero = CornerSize(0.dp)
