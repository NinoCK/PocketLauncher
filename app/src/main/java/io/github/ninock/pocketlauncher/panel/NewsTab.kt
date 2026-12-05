package io.github.ninock.pocketlauncher.panel

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ninock.pocketlauncher.R
import io.github.ninock.pocketlauncher.core.news.Headline
import io.github.ninock.pocketlauncher.core.news.RelativeTime
import io.github.ninock.pocketlauncher.core.news.Topic
import io.github.ninock.pocketlauncher.core.news.ageTickDelay
import io.github.ninock.pocketlauncher.core.news.ownAllChip
import io.github.ninock.pocketlauncher.core.news.relativeTime
import io.github.ninock.pocketlauncher.core.panel.FeedStatus
import io.github.ninock.pocketlauncher.news.NewsSource
import io.github.ninock.pocketlauncher.news.NewsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val PANEL_NEWS_TAG = "panel_news"
const val NEWS_TOPICS_TAG = "news_topics"

/** Test tag of the button that opens the topic picker. */
const val NEWS_CHOOSE_TOPICS_TAG = "news_choose_topics"

/** Test tag of a headline's row: this prefix plus its id. */
const val NEWS_HEADLINE_TAG_PREFIX = "headline:"

/** Test tag of the News tab's state message (PocketNews missing, too old, without permission, no headlines). */
const val NEWS_MESSAGE_TAG = "news_message"

/**
 * The News tab (spec §5.4, §6.9), drawn by the launcher from what PocketNews shares: tab chips, then the chosen tab's
 * headlines with their thumbnail, title, source and how long ago. With PocketNews 1.4.0 (contract version 2) the chips
 * are exactly PocketNews's own tabs, in its order and with its labels (All included), and each holds what that tab
 * shows in PocketNews, its top story first; with 1.3.0 (version 1) they are the launcher's All, then PocketNews's
 * switched-on topics. With 1.6.0 (version 4) a button beside them chooses the topics and their order. Pull to refresh asks PocketNews to refresh, with the Expressive loading indicator; a tap opens
 * the story in PocketNews's reader; a long press offers Save for later and Share. When PocketNews is missing, too old,
 * or hasn't let the launcher in (installed after it), the tab says what to do instead. The source connects only while
 * [active].
 */
@Composable
fun NewsTab(controller: PanelController, active: Boolean) {
    val news = controller.sources.news
    ConnectWhileShown(active, news, news::connect, news::disconnect)
    val state by news.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().testTag(PANEL_NEWS_TAG)) {
        when (state.status) {
            FeedStatus.MISSING -> NewsMessage(R.string.news_missing_title, R.string.news_missing_text)
            FeedStatus.TOO_OLD -> NewsMessage(R.string.news_too_old_title, R.string.news_too_old_text)
            FeedStatus.NO_PERMISSION -> NewsMessage(R.string.news_no_permission_title, R.string.news_no_permission_text)
            null -> Loading(active)
            FeedStatus.READY -> Feed(controller, news, state, active)
        }
    }
}

@Composable
private fun Feed(controller: PanelController, news: NewsSource, state: NewsState, active: Boolean) {
    val pkg = state.packageName ?: return Loading(active)
    // The clock the headlines' ages are worked out from: read afresh whenever the panel shows (and each time the tab
    // connects again, after home's window was stopped), then on every minute while it shows; never per row (the panel
    // stays composed, parked, between openings). It stops by itself once the window stops: composition is paused then.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by produceState(System.currentTimeMillis(), active, state.connection) {
        while (active && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            value = System.currentTimeMillis()
            delay(ageTickDelay(value))
        }
    }
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    val refresh = rememberPullToRefreshState()
    // Only while shown: the panel stays composed, parked, and an indicator animating there would keep home drawing.
    val refreshing = active && (pulling || state.refreshing)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Topics(state.topics, state.topic, ownAllChip(state.contract), state.uiLocale, news::selectTopic, Modifier.weight(1f))
        if (state.choices.isNotEmpty()) ChooseTopics(controller)
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            pulling = true
            scope.launch {
                controller.pullToRefresh()
                // Long enough to be seen; a running refresh keeps it up through the state.
                delay(MIN_INDICATOR_MS)
                pulling = false
            }
        },
        state = refresh,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(state = refresh, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter))
        },
    ) {
        val headlines = state.headlines
        val list = rememberLazyListState()
        // A new topic starts at its top.
        LaunchedEffect(state.topic) { list.scrollToItem(0) }
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = PanelSidePadding, end = PanelSidePadding, top = 4.dp, bottom = bottom + 24.dp),
        ) {
            when {
                headlines == null -> item(key = "loading") { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Spinner(active) } }
                headlines.isEmpty() -> item(key = "empty") { NewsMessage(R.string.news_empty_title, R.string.news_empty_text) }
                else -> items(headlines, key = { it.id }) { headline -> HeadlineRow(controller, news, pkg, headline, now, active, state.connection) }
            }
        }
    }
}

/**
 * The tabs as Expressive filter chips: PocketNews's own (version 2), or, with [ownAll] (version 1), the launcher's All
 * before its topics. PocketNews's labels are marked as being in its language [uiLocale] (when known), so TalkBack reads
 * them in that language and they are laid out as such when it differs from the launcher's.
 */
@Composable
private fun Topics(topics: List<Topic>, selected: String?, ownAll: Boolean, uiLocale: String?, onSelect: (String?) -> Unit, modifier: Modifier) {
    LazyRow(
        modifier.testTag(NEWS_TOPICS_TAG),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (ownAll) {
            item(key = "\u0000all") {
                FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(stringResource(R.string.news_topic_all)) })
            }
        }
        items(topics, key = { it.id }) { topic ->
            FilterChip(
                selected = selected == topic.id,
                onClick = { onSelect(topic.id) },
                label = { Text(remember(topic.label, uiLocale) { inLanguage(topic.label, uiLocale) }) },
            )
        }
    }
}

/** Opens the topic picker, as the sliders tab at the end of PocketNews's own tabs does. */
@Composable
private fun ChooseTopics(controller: PanelController) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    IconButton(
        onClick = {
            coordinates[0]?.takeIf { it.isAttached }?.let { at ->
                controller.state.openMenu(controller.topicsMenu(at.findRootCoordinates().localBoundingBoxOf(at, clipBounds = false)))
            }
        },
        modifier = Modifier
            .padding(end = 8.dp)
            .onPlaced { coordinates[0] = it }
            .testTag(NEWS_CHOOSE_TOPICS_TAG),
    ) {
        Icon(painterResource(R.drawable.ic_tune), contentDescription = stringResource(R.string.news_choose_topics), modifier = Modifier.size(20.dp))
    }
}

/** [text] marked as being in [languageTag] (as is when null or unreadable). */
private fun inLanguage(text: String, languageTag: String?): AnnotatedString {
    val locales = languageTag?.let { runCatching { LocaleList(it) }.getOrNull() } ?: return AnnotatedString(text)
    return buildAnnotatedString { withStyle(SpanStyle(localeList = locales)) { append(text) } }
}

/**
 * A headline: its title, then its source and how long ago (as of [now]); its thumbnail is asked for only while
 * [active], again for each [connection] of the tab.
 */
@Composable
private fun HeadlineRow(
    controller: PanelController,
    news: NewsSource,
    packageName: String,
    headline: Headline,
    now: Long,
    active: Boolean,
    connection: Int,
) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val resources = LocalResources.current
    val context = LocalContext.current
    val ago = headline.publishedAt?.let { agoText(relativeTime(it, now), resources, context) }
    val line = listOfNotNull(headline.source.takeIf { it.isNotEmpty() }, ago).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(NEWS_HEADLINE_TAG_PREFIX + headline.id)
            .onPlaced { coordinates[0] = it }
            .clip(MaterialTheme.shapes.large)
            .combinedClickable(
                onClickLabel = stringResource(R.string.news_open),
                onLongClickLabel = stringResource(R.string.a11y_headline_options),
                onLongClick = {
                    coordinates[0]?.takeIf { it.isAttached }?.let { at ->
                        controller.state.openMenu(controller.headlineMenu(headline, at.findRootCoordinates().localBoundingBoxOf(at, clipBounds = false)))
                    }
                },
                onClick = { controller.openArticle(packageName, headline) },
            )
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            // PocketNews's top story (version 2) comes first, as its screen's large card does: said so, or it would
            // read as out of date order.
            if (headline.featured) {
                Text(
                    stringResource(R.string.news_top_story),
                    style = MaterialTheme.typography.labelMediumEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Text(headline.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) {
                Text(
                    line,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (headline.hasImage) Thumbnail(news, packageName, headline, active, connection)
    }
}

/**
 * The headline's thumbnail, decoded off the main thread at its shown size; a quiet plate meanwhile, or without one.
 * It is asked for only while the panel shows and home's window is started ([active]): hiding the panel cancels the
 * load, and the tab disconnecting (hidden, or the window stopped) ends any read in flight ([NewsSource]'s thumbnail
 * gate), so nothing is read from PocketNews meanwhile. Each new [connection] asks again for one not yet loaded.
 */
@Composable
private fun Thumbnail(news: NewsSource, packageName: String, headline: Headline, active: Boolean, connection: Int) {
    val side = with(LocalDensity.current) { ThumbnailSize.roundToPx() }
    val image by produceState(news.thumbnails.cached(packageName, headline.id), packageName, headline.id, active, connection) {
        if (value == null && active) value = news.thumbnails.load(packageName, headline.id, side)
    }
    val bitmap = image
    Box(
        Modifier
            .padding(start = 12.dp)
            .size(ThumbnailSize)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(painterResource(R.drawable.ic_newspaper), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
        }
    }
}

private fun agoText(time: RelativeTime, resources: android.content.res.Resources, context: android.content.Context): String = when (time) {
    RelativeTime.JustNow -> resources.getString(R.string.news_just_now)
    is RelativeTime.Minutes -> resources.getQuantityString(R.plurals.news_minutes_ago, time.count, time.count)
    is RelativeTime.Hours -> resources.getQuantityString(R.plurals.news_hours_ago, time.count, time.count)
    is RelativeTime.Days -> resources.getQuantityString(R.plurals.news_days_ago, time.count, time.count)
    is RelativeTime.OnDate -> DateUtils.formatDateTime(context, time.epochMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
}

@Composable
private fun Loading(active: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(active) }
}

/** The Expressive loading indicator, only while the tab is shown: parked, it would animate unseen on every frame. */
@Composable
private fun Spinner(active: Boolean) {
    if (active) LoadingIndicator()
}

@Composable
private fun NewsMessage(title: Int, detail: Int) {
    Box(Modifier.fillMaxWidth().padding(top = 48.dp).testTag(NEWS_MESSAGE_TAG), contentAlignment = Alignment.TopCenter) {
        PanelMessage(title, detail)
    }
}

private val ThumbnailSize = 72.dp
private const val MIN_INDICATOR_MS = 600L
