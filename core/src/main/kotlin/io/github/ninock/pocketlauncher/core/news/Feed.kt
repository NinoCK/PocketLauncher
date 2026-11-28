package io.github.ninock.pocketlauncher.core.news

/**
 * The launcher's constants for PocketNews's feed contract, version 1 (spec §6.9; `docs/contracts/pocketnews-feed.md`).
 * Each app keeps its own copy of these names; there is no shared library. They follow PocketNews's implementation on
 * its `launcher-feed` branch, including its per-build permission names.
 */
object FeedContract {
    /** The contract version this launcher needs (`info`'s `contract_version`). */
    const val VERSION = 1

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

    /** Headlines' query parameters: a topic id (left out for All), and how many rows (1–500; 100 when left out). */
    const val PARAM_TOPIC = "topic"
    const val PARAM_LIMIT = "limit"

    const val METHOD_INFO = "info"
    const val METHOD_REFRESH = "refresh"
    const val METHOD_SAVE = "save"

    const val KEY_CONTRACT_VERSION = "contract_version"
    const val KEY_LAST_REFRESHED_AT = "last_refreshed_at"
    const val KEY_REFRESHING = "refreshing"
    const val KEY_SAVED = "saved"

    const val TOPIC_ID = "id"
    const val TOPIC_LABEL = "label"
    const val TOPIC_POSITION = "position"

    const val HEADLINE_ID = "id"
    const val HEADLINE_TITLE = "title"
    const val HEADLINE_SOURCE = "source_name"
    const val HEADLINE_LANGUAGE = "language"
    const val HEADLINE_PUBLISHED_AT = "published_at"
    const val HEADLINE_LINK = "link"
    const val HEADLINE_HAS_IMAGE = "has_image"

    /** Opens an article in PocketNews's reader: an explicit intent with this action, to the detected package. */
    const val ACTION_OPEN_ARTICLE = "com.pocketnews.app.action.OPEN_ARTICLE"
    const val EXTRA_ARTICLE_ID = "article_id"
    const val EXTRA_LINK = "link"

    /** How many headlines the News tab asks for. */
    const val HEADLINES_LIMIT = 50

    /** Headlines older than this are refreshed when the News tab opens (the contract's own 15-minute rule). */
    const val STALE_AFTER_MS = 15 * 60_000L
}

/** A topic PocketNews has switched on: [id] (`WORLD`, `TECH`…), its [label] in PocketNews's language, its [position]. */
data class Topic(val id: String, val label: String, val position: Int)

/**
 * A headline from PocketNews's feed: [publishedAt] in epoch ms (null when the feed gave no date), and [hasImage] when a
 * thumbnail can be asked for.
 */
data class Headline(
    val id: String,
    val title: String,
    val source: String,
    val language: String?,
    val publishedAt: Long?,
    val link: String,
    val hasImage: Boolean,
)

/**
 * A headline from one row of the feed's cursor, or null for a row the News tab can't show: no id, no title, or no
 * web link (the reader and Share both need it). [hasImage] is the `has_image` INTEGER (1 = yes).
 */
fun headlineOf(
    id: String?,
    title: String?,
    source: String?,
    language: String?,
    publishedAt: Long?,
    link: String?,
    hasImage: Long?,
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
    )
}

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
