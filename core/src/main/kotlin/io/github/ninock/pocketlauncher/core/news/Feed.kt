package io.github.ninock.pocketlauncher.core.news

/**
 * The launcher's constants for PocketNews's feed contract, versions 1 to 4 (spec §6.9;
 * `docs/contracts/pocketnews-feed.md`). Each app keeps its own copy of these names; there is no shared library. They
 * follow PocketNews's implementation (version 2: PocketNews 1.4.0, its `feed-v2` branch), including its per-build
 * permission names.
 */
object FeedContract {
    /** The contract version this launcher needs (`info`'s `contract_version`): below it, PocketNews is too old. */
    const val VERSION = 1

    /**
     * The newest version this launcher speaks. Version 2 mirrors PocketNews's Headlines screen: its own tabs (All
     * included) with its labels, and each tab's stories as it shows them. With a version 1 PocketNews the launcher
     * speaks version 1 (its own All chip, then the topics). Version 4 (PocketNews 1.6.0) also lets the launcher choose
     * and order the topics, PocketNews's own or the panel's.
     */
    const val LATEST = 4

    const val RELEASE_PACKAGE = "com.pocketnews.app"
    const val DEBUG_PACKAGE = "com.pocketnews.app.debug"

    /** PocketNews's packages, in the order they are looked for: release first, then debug. */
    val PACKAGES: List<String> = listOf(RELEASE_PACKAGE, DEBUG_PACKAGE)

    const val RELEASE_PERMISSION = "com.pocketnews.permission.READ_FEED"
    const val DEBUG_PERMISSION = "com.pocketnews.debug.permission.READ_FEED"

    /** The feed provider's authority of the PocketNews build [packageName]: the package name plus `.feed`. */
    fun authority(packageName: String): String = "$packageName.feed"

    /** The `READ_FEED` permission the PocketNews build [packageName] declares and enforces (each build its own). */
    fun permission(packageName: String): String = if (packageName == DEBUG_PACKAGE) DEBUG_PERMISSION else RELEASE_PERMISSION

    const val PATH_TOPICS = "topics"
    const val PATH_HEADLINES = "headlines"
    const val PATH_THUMBNAILS = "thumbnails"

    /** Version 3: every topic PocketNews has, switched on or not. */
    const val PATH_TOPIC_CHOICES = "topic_choices"

    /** Headlines' query parameters: a topic id (left out for All), and how many rows (1–500; 100 when left out). */
    const val PARAM_TOPIC = "topic"
    const val PARAM_LIMIT = "limit"

    /** Version 2: the topics and headlines URIs answer version 2's rows to `contract=2`, version 1's without it. */
    const val PARAM_CONTRACT = "contract"

    const val METHOD_INFO = "info"
    const val METHOD_REFRESH = "refresh"
    const val METHOD_SAVE = "save"

    /** Version 3: switches the topic in `arg` on or off ([KEY_ENABLED]); answers [KEY_CHANGED]. */
    const val METHOD_SET_TOPIC = "set_topic"
    const val KEY_ENABLED = "enabled"
    const val KEY_CHANGED = "changed"

    /** Version 4: puts the topics in the order of the ids in `arg`, comma-separated; answers [KEY_CHANGED]. */
    const val METHOD_SET_TOPIC_ORDER = "set_topic_order"

    /**
     * Version 4: whether the panel shows PocketNews's own topics ([KEY_ENABLED] true) or has its own choice and order,
     * kept by PocketNews; answers [KEY_CHANGED]. `info` says which it is now ([KEY_TOPICS_SYNCED]).
     */
    const val METHOD_SET_TOPICS_SYNCED = "set_topics_synced"
    const val KEY_TOPICS_SYNCED = "topics_synced"

    const val KEY_CONTRACT_VERSION = "contract_version"
    const val KEY_LAST_REFRESHED_AT = "last_refreshed_at"
    const val KEY_REFRESHING = "refreshing"
    const val KEY_SAVED = "saved"

    /** Version 2 `info` key: the language of PocketNews's UI, and so of its tab labels (`en`, `el` or `fr`). */
    const val KEY_UI_LOCALE = "ui_locale"

    const val TOPIC_ID = "id"
    const val TOPIC_LABEL = "label"
    const val TOPIC_POSITION = "position"

    /** Version 3, topic choices only: 1 when the topic is switched on. */
    const val TOPIC_ENABLED = "enabled"

    const val HEADLINE_ID = "id"
    const val HEADLINE_TITLE = "title"
    const val HEADLINE_SOURCE = "source_name"
    const val HEADLINE_LANGUAGE = "language"
    const val HEADLINE_PUBLISHED_AT = "published_at"
    const val HEADLINE_LINK = "link"
    const val HEADLINE_HAS_IMAGE = "has_image"

    /** Version 2: 1 for the tab's top story (PocketNews's large card), always the first row. */
    const val HEADLINE_FEATURED = "featured"

    /** Opens an article in PocketNews's reader: an explicit intent with this action, to the detected package. */
    const val ACTION_OPEN_ARTICLE = "com.pocketnews.app.action.OPEN_ARTICLE"
    const val EXTRA_ARTICLE_ID = "article_id"
    const val EXTRA_LINK = "link"

    /** How many headlines the News tab asks for. */
    const val HEADLINES_LIMIT = 50

    /** Headlines older than this are refreshed when the News tab opens (the contract's own 15-minute rule). */
    const val STALE_AFTER_MS = 15 * 60_000L
}

/**
 * A tab of PocketNews's: [id] is what `headlines?topic=` takes (`WORLD`, `TECH`…, and in version 2 `ALL` for its All
 * tab), its [label] as PocketNews shows it, in PocketNews's language, and its [position].
 */
data class Topic(val id: String, val label: String, val position: Int)

/** A topic PocketNews can show (version 3), and whether it is switched on there: what the topic picker lists. */
data class TopicChoice(val topic: Topic, val enabled: Boolean)

/** [choices] with the topic [id] switched on or off. */
fun withTopic(choices: List<TopicChoice>, id: String, enabled: Boolean): List<TopicChoice> =
    choices.map { if (it.topic.id == id) it.copy(enabled = enabled) else it }

/** [choices] in the order of [ids]; any left out come last. */
fun inOrder(choices: List<TopicChoice>, ids: List<String>): List<TopicChoice> =
    choices.sortedBy { choice -> ids.indexOf(choice.topic.id).let { if (it < 0) Int.MAX_VALUE else it } }

/**
 * A headline from PocketNews's feed: [publishedAt] in epoch ms (null when the feed gave no date), [hasImage] when a
 * thumbnail can be asked for, and [featured] for the tab's top story (version 2; the first row).
 */
data class Headline(
    val id: String,
    val title: String,
    val source: String,
    val language: String?,
    val publishedAt: Long?,
    val link: String,
    val hasImage: Boolean,
    val featured: Boolean = false,
)

/**
 * A headline from one row of the feed's cursor, or null for a row the News tab can't show: no id, no title, or no
 * web link (the reader and Share both need it). [hasImage] and [featured] are the `has_image` and `featured` INTEGERs
 * (1 = yes; `featured` is absent in version 1).
 */
fun headlineOf(
    id: String?,
    title: String?,
    source: String?,
    language: String?,
    publishedAt: Long?,
    link: String?,
    hasImage: Long?,
    featured: Long? = null,
): Headline? {
    if (id.isNullOrBlank() || title.isNullOrBlank() || link.isNullOrBlank()) return null
    if (!isWebLink(link)) return null
    return Headline(
        id = id,
        title = title.trim(),
        source = source?.trim().orEmpty(),
        language = language?.takeIf { it.isNotBlank() },
        publishedAt = publishedAt?.takeIf { it > 0 },
        link = link,
        hasImage = hasImage == 1L,
        featured = featured == 1L,
    )
}

/**
 * The contract version the launcher speaks with a PocketNews whose `info` says [providerVersion]: the lower of that
 * and [FeedContract.LATEST]. Version 1 (PocketNews 1.3.0) keeps today's tab; 2 and later mirror PocketNews's screen, and 4 can choose its topics.
 */
fun spokenContract(providerVersion: Int): Int = providerVersion.coerceIn(FeedContract.VERSION, FeedContract.LATEST)

/** Whether the News tab adds its own *All* chip before PocketNews's topics: only in version 1, which has no All row. */
fun ownAllChip(contract: Int): Boolean = contract < 2

/** Whether the launcher can choose and order PocketNews's topics: from version 4 on. */
fun canChooseTopics(contract: Int): Boolean = contract >= 4

/** The topics URI's query parameters in [contract]: `contract` asks for PocketNews's whole tab row. */
fun topicsQuery(contract: Int): List<Pair<String, String>> =
    if (contract >= 2) listOf(FeedContract.PARAM_CONTRACT to contract.toString()) else emptyList()

/**
 * The headlines URI's query parameters for the tab [topic] in [contract]: version 2 asks for the tab as PocketNews
 * shows it (`contract`); [topic] null (version 1's own All) leaves `topic` out; always the News tab's limit.
 */
fun headlinesQuery(topic: String?, contract: Int): List<Pair<String, String>> =
    topicsQuery(contract) +
        listOfNotNull(topic?.let { FeedContract.PARAM_TOPIC to it }) +
        (FeedContract.PARAM_LIMIT to FeedContract.HEADLINES_LIMIT.toString())

/**
 * The tab the News tab shows among [topics]: the [chosen] one while PocketNews still has it; otherwise, in version 2,
 * PocketNews's first tab (its All, which its screen opens on and falls back to), and in version 1 null, the
 * launcher's own All.
 */
fun shownTopic(topics: List<Topic>, chosen: String?, contract: Int): String? =
    chosen?.takeIf { id -> topics.any { it.id == id } } ?: if (contract >= 2) topics.firstOrNull()?.id else null

/** A topic from one row of the topics cursor, or null without an id or a label. */
fun topicOf(id: String?, label: String?, position: Long?): Topic? {
    if (id.isNullOrBlank() || label.isNullOrBlank()) return null
    return Topic(id, label.trim(), position?.toInt() ?: Int.MAX_VALUE)
}

private fun isWebLink(link: String): Boolean {
    val scheme = link.substringBefore(':', missingDelimiterValue = "").lowercase()
    return (scheme == "http" || scheme == "https") && link.length > scheme.length + 3
}

/**
 * Whether the News tab, opening at [now], should ask PocketNews to refresh: when the last refresh finished more than
 * [FeedContract.STALE_AFTER_MS] ago, or never ([lastRefreshedAt] 0). A last refresh "in the future" (the clock went
 * back) counts as fresh; PocketNews applies its own rule anyway.
 */
fun needsRefresh(lastRefreshedAt: Long, now: Long): Boolean =
    lastRefreshedAt <= 0L || now - lastRefreshedAt > FeedContract.STALE_AFTER_MS

/** How long ago a headline was published, for its "2 h" line. */
sealed interface RelativeTime {
    /** Under a minute ago (or a date slightly in the future: clocks differ). */
    data object JustNow : RelativeTime

    data class Minutes(val count: Int) : RelativeTime

    data class Hours(val count: Int) : RelativeTime

    data class Days(val count: Int) : RelativeTime

    /** A week or more ago: shown as its date. */
    data class OnDate(val epochMs: Long) : RelativeTime
}

/** How long before [now] [publishedAt] was: minutes under an hour, hours under a day, days under a week, else a date. */
fun relativeTime(publishedAt: Long, now: Long): RelativeTime {
    val ago = now - publishedAt
    return when {
        ago < MINUTE -> RelativeTime.JustNow
        ago < HOUR -> RelativeTime.Minutes((ago / MINUTE).toInt())
        ago < DAY -> RelativeTime.Hours((ago / HOUR).toInt())
        ago < WEEK -> RelativeTime.Days((ago / DAY).toInt())
        else -> RelativeTime.OnDate(publishedAt)
    }
}

/**
 * How long the News tab's clock waits from [now] before its headlines' ages ("2 min", "3 h") are worked out again: to
 * the next whole minute, the smallest step they show (at least a moment, so it never spins).
 */
fun ageTickDelay(now: Long): Long = (MINUTE - Math.floorMod(now, MINUTE)).coerceAtLeast(MIN_TICK_MS)

private const val MIN_TICK_MS = 50L

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR
private const val WEEK = 7 * DAY
