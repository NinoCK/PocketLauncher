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
import io.github.ninock.pocketlauncher.core.news.TopicChoice
import io.github.ninock.pocketlauncher.core.news.canChooseTopics
import io.github.ninock.pocketlauncher.core.news.inOrder
import io.github.ninock.pocketlauncher.core.news.needsRefresh
import io.github.ninock.pocketlauncher.core.news.shownTopic
import io.github.ninock.pocketlauncher.core.news.spokenContract
import io.github.ninock.pocketlauncher.core.news.withTopic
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
 * chosen [topic], the [headlines] of that topic (null while they load), and whether a refresh is running.
 * [contract] is the contract version spoken with it (`:core`'s `spokenContract`): in version 2 [topics] are
 * PocketNews's whole tab row, its All tab first, and [topic] is one of their ids once loaded; in version 1 they are its
 * topics after the launcher's own All, which [topic] null stands for. [uiLocale] is the language of PocketNews's labels
 * (version 2; null when unknown). [choices] are all the topics PocketNews has, with whether each is on (version 4;
 * empty before it, when the launcher can't choose them), and [synced] whether they are PocketNews's own or the panel's. [statusFromInfo] is true when [status] is what the provider's own `info` (or a read)
 * said. [connection] counts the tab's connections, so what the tab asks for while shown (thumbnails, its clock) starts
 * afresh after each one.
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
    val contract: Int = FeedContract.VERSION,
    val uiLocale: String? = null,
    val choices: List<TopicChoice> = emptyList(),
    val synced: Boolean = true,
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
            // Nothing watches the refresh any more: a stale true would keep the hidden tab's indicator animating
            // (and home drawing every frame). The next session reads the real state from `info`.
            _state.update { it.copy(refreshing = false) }
        }
    }

    /** Shows the headlines of the tab [id] (version 1: the launcher's own All when null). */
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

    /** Switches the topic [id] on or off; true when it is done. */
    suspend fun setTopic(id: String, enabled: Boolean): Boolean =
        change({ PocketNews.setTopic(app, it, id, enabled) }) { it.copy(choices = withTopic(it.choices, id, enabled)) }

    /** Puts the topics in the order [ids]; true when it is done. */
    suspend fun setTopicOrder(ids: List<String>): Boolean {
        // Shown at once, where the row was let go; a load puts the old order back if PocketNews refuses.
        _state.update { it.copy(choices = inOrder(it.choices, ids)) }
        return change({ PocketNews.setTopicOrder(app, it, ids) }) { it }
    }

    /** Whether the tab shows PocketNews's own topics, or has its own choice and order; true when it is done. */
    suspend fun setTopicsSynced(synced: Boolean): Boolean =
        change({ PocketNews.setTopicsSynced(app, it, synced) }) { it.copy(synced = synced) }

    /** Changes the topics where they are kept, in PocketNews. The tabs follow with the next load. */
    private suspend fun change(call: (String) -> Boolean, done: (NewsState) -> NewsState): Boolean {
        val pkg = _state.value.packageName ?: return false
        val changed = withContext(io) { call(pkg) }
        if (changed) _state.update(done)
        notices.trySend(Unit)
        return changed
    }

    // The keep-alive client is acquired and closed inside the session's try/finally, off the main thread; lint can't
    // follow it there.
    @SuppressLint("Recycle")
    private suspend fun runSession() {
        val found = withContext(io) { PocketNews.check(app) }
        _state.update {
            val contract = if (found.status == FeedStatus.READY) spokenContract(found.contractVersion) else it.contract
            // Another build, or another version: what was shown belongs to the other one.
            val same = found.status == FeedStatus.READY && it.packageName == found.packageName && it.contract == contract
            it.copy(
                status = found.status,
                packageName = found.packageName,
                statusFromInfo = found.fromInfo,
                refreshing = found.refreshing,
                lastRefreshedAt = found.lastRefreshedAt,
                contract = contract,
                uiLocale = if (found.status == FeedStatus.READY) found.uiLocale else it.uiLocale,
                topics = if (same) it.topics else emptyList(),
                choices = if (same) it.choices else emptyList(),
                topic = if (same) it.topic else null,
                headlines = if (same) it.headlines else null,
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
     * Loads the topics, the chosen topic's headlines and the refresh state, in the contract version `info` gives now.
     * False, with the state set to what went wrong, when PocketNews couldn't be read.
     */
    private suspend fun load(pkg: String): Boolean {
        val topic = _state.value.topic
        val result = withContext(io) {
            try {
                PocketNews.withClient(app, pkg) { client ->
                    // First: the version to ask in (PocketNews may have been updated since the tab connected).
                    val info = client.call(FeedContract.METHOD_INFO, null, null)
                    val version = info?.getInt(FeedContract.KEY_CONTRACT_VERSION, 0) ?: 0
                    val contract = if (version >= FeedContract.VERSION) spokenContract(version) else _state.value.contract
                    val topics = client.query(PocketNews.topicsUri(pkg, contract), null, null, null, null)?.use(::readTopics).orEmpty()
                    val choices = if (canChooseTopics(contract)) {
                        client.query(PocketNews.uri(pkg, FeedContract.PATH_TOPIC_CHOICES), null, null, null, null)?.use(::readTopicChoices).orEmpty()
                    } else {
                        emptyList()
                    }
                    // A topic switched off in PocketNews meanwhile: back to All (version 2: PocketNews's first tab).
                    val shown = shownTopic(topics, topic, contract)
                    val headlines = client.query(PocketNews.headlinesUri(pkg, shown, contract), null, null, null, null)?.use { readHeadlines(it) }.orEmpty()
                    Loaded(
                        topics,
                        choices,
                        info?.getBoolean(FeedContract.KEY_TOPICS_SYNCED, true) ?: true,
                        shown,
                        headlines,
                        refreshing = info?.getBoolean(FeedContract.KEY_REFRESHING, false) ?: false,
                        lastRefreshedAt = info?.getLong(FeedContract.KEY_LAST_REFRESHED_AT, 0L) ?: 0L,
                        contract = contract,
                        uiLocale = info?.getString(FeedContract.KEY_UI_LOCALE)?.takeIf { it.isNotBlank() },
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
                    // The topics go with the version they were read in, so they always stay together.
                    if (it.topic != topic) {
                        it.copy(
                            topics = result.topics,
                            choices = result.choices,
                            synced = result.synced,
                            contract = result.contract,
                            uiLocale = result.uiLocale,
                            refreshing = result.refreshing,
                            lastRefreshedAt = result.lastRefreshedAt,
                        )
                    } else {
                        it.copy(
                            status = FeedStatus.READY,
                            statusFromInfo = true,
                            topics = result.topics,
                            choices = result.choices,
                            synced = result.synced,
                            topic = result.topic,
                            headlines = result.headlines,
                            refreshing = result.refreshing,
                            lastRefreshedAt = result.lastRefreshedAt,
                            contract = result.contract,
                            uiLocale = result.uiLocale,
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
        val choices: List<TopicChoice>,
        val synced: Boolean,
        val topic: String?,
        val headlines: List<Headline>,
        val refreshing: Boolean,
        val lastRefreshedAt: Long,
        val contract: Int,
        val uiLocale: String?,
    )

    private companion object {
        const val TAG = "NewsSource"
        const val NOTICE_DEBOUNCE_MS = 250L
        const val REFRESH_WATCH_MS = 45_000L
    }
}
