package io.github.ninock.pocketlauncher.news

import android.annotation.SuppressLint
import android.content.ContentProviderClient
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.compose.runtime.Immutable
import io.github.ninock.pocketlauncher.core.news.FeedContract
import io.github.ninock.pocketlauncher.core.news.Headline
import io.github.ninock.pocketlauncher.core.news.Topic
import io.github.ninock.pocketlauncher.core.news.needsRefresh
import io.github.ninock.pocketlauncher.core.panel.FeedSeen
import io.github.ninock.pocketlauncher.core.panel.FeedStatus
import io.github.ninock.pocketlauncher.core.panel.mergePresence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the News tab shows: PocketNews's [status] (null until checked) and build ([packageName]), its [topics], the
 * chosen [topic] (null: All), the [headlines] of that topic (null while they load), and whether a refresh is running.
 * [statusFromInfo] is true when [status] is what the provider's own `info` (or a read) said. [connection] counts the
 * tab's connections, so what the tab asks for while shown (thumbnails, its clock) starts afresh after each one.
 */
@Immutable
data class NewsState(
    val status: FeedStatus? = null,
    val packageName: String? = null,
    val topics: List<Topic> = emptyList(),
    val topic: String? = null,
    val headlines: List<Headline>? = null,
    val refreshing: Boolean = false,
    val lastRefreshedAt: Long = 0L,
    val statusFromInfo: Boolean = false,
    val connection: Int = 0,
)

/** What a pull to refresh got from PocketNews. */
enum class RefreshAsked {
    /** PocketNews started a refresh (or one was running): its end comes as a change notice. */
    STARTED,

    /** PocketNews answered, and started nothing: its headlines are under 15 minutes old. */
    UP_TO_DATE,

    /** PocketNews couldn't be asked: the call failed, or the tab isn't connected to a ready PocketNews. */
    UNAVAILABLE,
}

/**
 * The News tab's source (spec §5.4, §6.9), over [PocketNews]:
 * - **Presence** is checked on every home resume ([checkPresence]: `resolveContentProvider`, release first, then
 *   debug, the build's permission, and without a provider whether PocketNews is installed at all), without calling
 *   the provider, so PocketNews isn't started for it. `:core`'s [mergePresence] says what it changes.
 * - **While the tab is shown** ([connect] … [disconnect]) it holds an unstable client of the provider (which keeps
 *   PocketNews's process at the launcher's priority while a refresh runs, as the contract suggests), checks `info`'s
 *   contract version, loads the topics and the chosen topic's headlines, watches the headlines URI with a
 *   `ContentObserver` and loads again on each change notice, and asks for a refresh when the headlines are older than
 *   15 minutes (opening the tab).
 * - Every call is caught: a provider that throws reads as missing, one that refuses the launcher as the permission
 *   missing. Nothing here throws.
 *
 * Dormant while hidden: nothing is held, observed or read between a [disconnect] and the next [connect].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NewsSource(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    /** One provider call at a time, in order, off the main thread. */
    private val io = Dispatchers.IO.limitedParallelism(1)

    private val _state = MutableStateFlow(NewsState())
    val state: StateFlow<NewsState> = _state.asStateFlow()

    val thumbnails = Thumbnails(app)

    private var users = 0
    private var session: Job? = null
    private var refreshWatch: Job? = null

    /** Change notices from PocketNews (and a topic chosen), merged: the session loads again for each burst. */
    private val notices = Channel<Unit>(Channel.CONFLATED)

    /** Checks again whether PocketNews is there and permitted (home's resume); the provider isn't called. */
    @MainThread
    fun checkPresence() {
        scope.launch {
            val found = withContext(Dispatchers.IO) { PocketNews.presence(app) }
            _state.update { current ->
                val known = FeedSeen(current.status, current.packageName, current.statusFromInfo)
                val merged = mergePresence(known, FeedSeen(found.status, found.packageName), connected = users > 0)
                when {
                    merged == known -> current
                    // Found and permitted: the version is checked when the tab connects.
                    merged.status == null -> current.copy(status = null, packageName = merged.packageName, statusFromInfo = false)
                    else -> current.copy(
                        status = merged.status,
                        packageName = merged.packageName,
                        statusFromInfo = false,
                        headlines = null,
                        topics = emptyList(),
                        refreshing = false,
                    )
                }
            }
        }
    }

    /** The tab is shown: connect to PocketNews and load (refreshing when stale). */
    @MainThread
    fun connect() {
        if (users++ != 0) return
        thumbnails.open()
        _state.update { it.copy(connection = it.connection + 1) }
        session = scope.launch { runSession() }
    }

    /** The tab is gone or hidden: let PocketNews go. */
    @MainThread
    fun disconnect() {
        if (users == 0) return
        if (--users == 0) {
            // No thumbnail is read while the tab is hidden or home's window stopped: reads in flight stop now.
            thumbnails.close()
            session?.cancel()
            session = null
            refreshWatch?.cancel()
            refreshWatch = null
        }
    }

    /** Shows the headlines of topic [id] (All when null). */
    @MainThread
    fun selectTopic(id: String?) {
        if (_state.value.topic == id) return
        _state.update { it.copy(topic = id, headlines = null) }
        notices.trySend(Unit)
    }

    /** Pull to refresh: asks PocketNews to refresh (it does when its headlines are stale), and says what came of it. */
    suspend fun pullToRefresh(): RefreshAsked {
        val pkg = _state.value.packageName
        if (pkg == null || _state.value.status != FeedStatus.READY || users == 0) return RefreshAsked.UNAVAILABLE
        val answer = withContext(io) { PocketNews.refresh(app, pkg) } ?: return RefreshAsked.UNAVAILABLE
        _state.update { it.copy(refreshing = answer.refreshing, lastRefreshedAt = answer.lastRefreshedAt) }
        if (!answer.refreshing) return RefreshAsked.UP_TO_DATE
        watchRefresh(pkg)
        return RefreshAsked.STARTED
    }

    /** Saves [headline] for later in PocketNews; true when it is saved. */
    suspend fun save(headline: Headline): Boolean {
        val pkg = _state.value.packageName ?: return false
        return withContext(Dispatchers.IO) { PocketNews.save(app, pkg, headline.id) }
    }

    // The keep-alive client is acquired and closed inside the session's try/finally, off the main thread; lint can't
    // follow it there.
    @SuppressLint("Recycle")
    private suspend fun runSession() {
        val found = withContext(io) { PocketNews.check(app) }
        _state.update {
            it.copy(
                status = found.status,
                packageName = found.packageName,
                statusFromInfo = found.fromInfo,
                refreshing = found.refreshing,
                lastRefreshedAt = found.lastRefreshedAt,
                headlines = if (found.status == FeedStatus.READY && it.packageName == found.packageName) it.headlines else null,
            )
        }
        val pkg = found.packageName
        if (found.status != FeedStatus.READY || pkg == null) return
        // This session's own observer: a later session's registration is never the one this session's end removes.
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                notices.trySend(Unit)
            }
        }
        var keepAlive: ContentProviderClient? = null
        var observing = false
        try {
            // Held while the tab is shown: PocketNews keeps the launcher's priority while a refresh runs. Assigned
            // inside the block, so a session cancelled just as it is acquired still closes it below.
            withContext(Dispatchers.IO) {
                keepAlive = try {
                    app.contentResolver.acquireUnstableContentProviderClient(FeedContract.authority(pkg))
                } catch (e: RuntimeException) {
                    Log.w(TAG, "PocketNews's provider can't be held", e)
                    null
                }
            }
            try {
                app.contentResolver.registerContentObserver(PocketNews.uri(pkg, FeedContract.PATH_HEADLINES), true, observer)
                observing = true
            } catch (e: RuntimeException) {
                Log.w(TAG, "PocketNews's change notices can't be watched", e)
            }
            // Notices from before this session are covered by the first load; any that come during it load again.
            notices.tryReceive()
            if (!load(pkg)) return
            // Opening the tab: refresh when the last refresh is older than 15 minutes.
            if (needsRefresh(found.lastRefreshedAt, System.currentTimeMillis()) && !found.refreshing) {
                withContext(io) { PocketNews.refresh(app, pkg) }?.let { answer ->
                    _state.update { it.copy(refreshing = answer.refreshing, lastRefreshedAt = answer.lastRefreshedAt) }
                    if (answer.refreshing) watchRefresh(pkg)
                }
            } else if (found.refreshing) {
                watchRefresh(pkg)
            }
            // Load again for every burst of change notices (and a topic chosen meanwhile).
            while (true) {
                notices.receive()
                delay(NOTICE_DEBOUNCE_MS)
                notices.tryReceive()
                if (!load(pkg)) return
            }
        } finally {
            if (observing) app.contentResolver.unregisterContentObserver(observer)
            val held = keepAlive
            if (held != null) withContext(NonCancellable + Dispatchers.IO) { held.close() }
        }
    }

    /**
     * Loads the topics, the chosen topic's headlines and the refresh state. False, with the state set to what went
     * wrong, when PocketNews couldn't be read.
     */
    private suspend fun load(pkg: String): Boolean {
        val topic = _state.value.topic
        val result = withContext(io) {
            try {
                PocketNews.withClient(app, pkg) { client ->
                    val topics = client.query(PocketNews.uri(pkg, FeedContract.PATH_TOPICS), null, null, null, null)?.use(::readTopics).orEmpty()
                    // A topic switched off in PocketNews meanwhile: back to All.
                    val shown = topic?.takeIf { id -> topics.any { it.id == id } }
                    val headlines = client.query(PocketNews.headlinesUri(pkg, shown), null, null, null, null)?.use { readHeadlines(it) }.orEmpty()
                    val info = client.call(FeedContract.METHOD_INFO, null, null)
                    Loaded(
                        topics,
                        shown,
                        headlines,
                        refreshing = info?.getBoolean(FeedContract.KEY_REFRESHING, false) ?: false,
                        lastRefreshedAt = info?.getLong(FeedContract.KEY_LAST_REFRESHED_AT, 0L) ?: 0L,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                Log.i(TAG, "PocketNews refused the launcher", e)
                FeedStatus.NO_PERMISSION
            } catch (e: Exception) {
                Log.w(TAG, "PocketNews's feed couldn't be read", e)
                FeedStatus.MISSING
            }
        }
        return when (result) {
            is Loaded -> {
                _state.update {
                    // The chosen topic may have changed while this loaded: its headlines come with the next notice.
                    if (it.topic != topic) {
                        it.copy(topics = result.topics, refreshing = result.refreshing, lastRefreshedAt = result.lastRefreshedAt)
                    } else {
                        it.copy(
                            status = FeedStatus.READY,
                            statusFromInfo = true,
                            topics = result.topics,
                            topic = result.topic,
                            headlines = result.headlines,
                            refreshing = result.refreshing,
                            lastRefreshedAt = result.lastRefreshedAt,
                        )
                    }
                }
                if (!result.refreshing) refreshWatch?.cancel()
                true
            }
            is FeedStatus -> {
                _state.update { it.copy(status = result, statusFromInfo = true, headlines = null, topics = emptyList(), refreshing = false) }
                false
            }
            else -> false
        }
    }

    /**
     * A refresh is running: its end comes as a change notice. If none comes (PocketNews was frozen, say), the
     * indicator stops after [REFRESH_WATCH_MS] all the same, with the state `info` gives then.
     */
    private fun watchRefresh(pkg: String) {
        refreshWatch?.cancel()
        refreshWatch = scope.launch {
            delay(REFRESH_WATCH_MS)
            val answer = withContext(io) { PocketNews.info(app, pkg) }
            _state.update { it.copy(refreshing = false, lastRefreshedAt = maxOf(it.lastRefreshedAt, answer.lastRefreshedAt)) }
            notices.trySend(Unit)
        }
    }

    private class Loaded(
        val topics: List<Topic>,
        val topic: String?,
        val headlines: List<Headline>,
        val refreshing: Boolean,
        val lastRefreshedAt: Long,
    )

    private companion object {
        const val TAG = "NewsSource"
        const val NOTICE_DEBOUNCE_MS = 250L
        const val REFRESH_WATCH_MS = 45_000L
    }
}
