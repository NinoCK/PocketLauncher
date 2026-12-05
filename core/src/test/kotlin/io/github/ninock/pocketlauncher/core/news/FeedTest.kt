package io.github.ninock.pocketlauncher.core.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedTest {
    /** The names PocketNews's contract doc gives (launcher-feed branch): a rename there must fail here. */
    @Test fun contractNames_matchPocketNewsDoc() {
        assertEquals(1, FeedContract.VERSION)
        assertEquals(listOf("com.pocketnews.app", "com.pocketnews.app.debug"), FeedContract.PACKAGES)
        assertEquals("com.pocketnews.app.feed", FeedContract.authority("com.pocketnews.app"))
        assertEquals("com.pocketnews.app.debug.feed", FeedContract.authority("com.pocketnews.app.debug"))
        // Each build declares and enforces its own permission, so debug and release install side by side.
        assertEquals("com.pocketnews.permission.READ_FEED", FeedContract.permission("com.pocketnews.app"))
        assertEquals("com.pocketnews.debug.permission.READ_FEED", FeedContract.permission("com.pocketnews.app.debug"))
        assertEquals(listOf("topics", "headlines", "thumbnails"), listOf(FeedContract.PATH_TOPICS, FeedContract.PATH_HEADLINES, FeedContract.PATH_THUMBNAILS))
        assertEquals(listOf("topic", "limit"), listOf(FeedContract.PARAM_TOPIC, FeedContract.PARAM_LIMIT))
        assertEquals(listOf("info", "refresh", "save"), listOf(FeedContract.METHOD_INFO, FeedContract.METHOD_REFRESH, FeedContract.METHOD_SAVE))
        assertEquals(
            listOf("contract_version", "last_refreshed_at", "refreshing", "saved"),
            listOf(FeedContract.KEY_CONTRACT_VERSION, FeedContract.KEY_LAST_REFRESHED_AT, FeedContract.KEY_REFRESHING, FeedContract.KEY_SAVED),
        )
        assertEquals(listOf("id", "label", "position"), listOf(FeedContract.TOPIC_ID, FeedContract.TOPIC_LABEL, FeedContract.TOPIC_POSITION))
        assertEquals(
            listOf("id", "title", "source_name", "language", "published_at", "link", "has_image"),
            listOf(
                FeedContract.HEADLINE_ID,
                FeedContract.HEADLINE_TITLE,
                FeedContract.HEADLINE_SOURCE,
                FeedContract.HEADLINE_LANGUAGE,
                FeedContract.HEADLINE_PUBLISHED_AT,
                FeedContract.HEADLINE_LINK,
                FeedContract.HEADLINE_HAS_IMAGE,
            ),
        )
        assertEquals("com.pocketnews.app.action.OPEN_ARTICLE", FeedContract.ACTION_OPEN_ARTICLE)
        assertEquals(listOf("article_id", "link"), listOf(FeedContract.EXTRA_ARTICLE_ID, FeedContract.EXTRA_LINK))
        assertTrue("within the provider's 1..500", FeedContract.HEADLINES_LIMIT in 1..500)
    }

    /** Version 2's names (PocketNews 1.4.0's doc, feed-v2 branch). */
    @Test fun contractTwoNames_matchPocketNewsDoc() {
        assertEquals("contract", FeedContract.PARAM_CONTRACT)
        assertEquals("ui_locale", FeedContract.KEY_UI_LOCALE)
        assertEquals("featured", FeedContract.HEADLINE_FEATURED)
    }

    /** Version 3's names (PocketNews 1.5.0's doc): choosing topics. */
    @Test fun contractThreeNames_matchPocketNewsDoc() {
        assertEquals("topic_choices", FeedContract.PATH_TOPIC_CHOICES)
        assertEquals("enabled", FeedContract.TOPIC_ENABLED)
        assertEquals(listOf("set_topic", "enabled", "changed"), listOf(FeedContract.METHOD_SET_TOPIC, FeedContract.KEY_ENABLED, FeedContract.KEY_CHANGED))
    }

    /** Version 4's names (PocketNews 1.6.0's doc): ordering and syncing topics. */
    @Test fun contractFourNames_matchPocketNewsDoc() {
        assertEquals(4, FeedContract.LATEST)
        assertEquals(
            listOf("set_topic_order", "set_topics_synced", "topics_synced"),
            listOf(FeedContract.METHOD_SET_TOPIC_ORDER, FeedContract.METHOD_SET_TOPICS_SYNCED, FeedContract.KEY_TOPICS_SYNCED),
        )
    }

    @Test fun topicsAreChosen_fromVersionFour() {
        assertFalse(canChooseTopics(3))
        assertTrue(canChooseTopics(4))
        val choices = listOf(TopicChoice(Topic("TOP", "Top stories", 0), true), TopicChoice(Topic("TECH", "Technology", 1), false))
        assertEquals(listOf(true, true), withTopic(choices, "TECH", true).map { it.enabled })
        assertEquals(listOf(false, false), withTopic(choices, "TOP", false).map { it.enabled })
        assertEquals("not one of them", choices, withTopic(choices, "SPORTS", true))
        assertEquals(listOf("TECH", "TOP"), inOrder(choices, listOf("TECH", "TOP")).map { it.topic.id })
        assertEquals("left out: last", listOf("TECH", "TOP"), inOrder(choices, listOf("TECH")).map { it.topic.id })
    }

    @Test fun theLauncherSpeaks_theLowerOfPocketNewsVersionAndItsOwn() {
        assertEquals("PocketNews 1.3.0", 1, spokenContract(1))
        assertEquals("PocketNews 1.4.0", 2, spokenContract(2))
        assertEquals("PocketNews 1.5.0", 3, spokenContract(3))
        assertEquals("PocketNews 1.6.0", 4, spokenContract(4))
        assertEquals("a newer PocketNews", 4, spokenContract(7))
        assertEquals("too old anyway", 1, spokenContract(0))
        assertTrue(ownAllChip(1))
        assertFalse("version 2 has its own All row", ownAllChip(2))
    }

    @Test fun queries_askForVersionTwoOnlyWhenSpoken() {
        assertEquals(emptyList<Pair<String, String>>(), topicsQuery(1))
        assertEquals(listOf("contract" to "2"), topicsQuery(2))
        // Version 1: today's URIs, All by leaving the topic out.
        assertEquals(listOf("limit" to "50"), headlinesQuery(null, 1))
        assertEquals(listOf("topic" to "WORLD", "limit" to "50"), headlinesQuery("WORLD", 1))
        // Version 2: every tab by its id, All included.
        assertEquals(listOf("contract" to "2", "topic" to "ALL", "limit" to "50"), headlinesQuery("ALL", 2))
        assertEquals(listOf("contract" to "2", "topic" to "TECH", "limit" to "50"), headlinesQuery("TECH", 2))
    }

    @Test fun theShownTab_isTheChosenOne_elsePocketNewsFirst() {
        val v2 = listOf(Topic("ALL", "Όλα", 0), Topic("TOP", "Κύριες ειδήσεις", 1), Topic("WORLD", "Κόσμος", 2))
        assertEquals("PocketNews opens on its first tab", "ALL", shownTopic(v2, null, 2))
        assertEquals("WORLD", shownTopic(v2, "WORLD", 2))
        assertEquals("a tab switched off in PocketNews: back to its first", "ALL", shownTopic(v2, "SPORTS", 2))
        assertNull("no tabs at all", shownTopic(emptyList(), null, 2))
        val v1 = listOf(Topic("TOP", "Top stories", 0), Topic("WORLD", "World", 1))
        assertNull("version 1: the launcher's own All", shownTopic(v1, null, 1))
        assertEquals("WORLD", shownTopic(v1, "WORLD", 1))
        assertNull("switched off: back to All", shownTopic(v1, "SPORTS", 1))
    }

    @Test fun theTopStory_isRead() {
        assertTrue(headlineOf("id", "Title", null, null, null, "https://x.org", 1, featured = 1)!!.featured)
        assertFalse(headlineOf("id", "Title", null, null, null, "https://x.org", 1, featured = 0)!!.featured)
        assertFalse("version 1 has no featured column", headlineOf("id", "Title", null, null, null, "https://x.org", 1)!!.featured)
    }

    @Test fun aRow_becomesAHeadline() {
        val headline = headlineOf("0123456789abcdef01234567", " A title ", " Source ", "el", 1_764_000_000_000, "https://example.org/a", 1)!!
        assertEquals("A title", headline.title)
        assertEquals("Source", headline.source)
        assertEquals("el", headline.language)
        assertEquals(1_764_000_000_000, headline.publishedAt)
        assertTrue(headline.hasImage)
        // NULL date, no image, no source, no language.
        val bare = headlineOf("id", "Title", null, " ", null, "http://example.org", 0)!!
        assertNull(bare.publishedAt)
        assertFalse(bare.hasImage)
        assertEquals("", bare.source)
        assertNull(bare.language)
        assertFalse("has_image is 1 or 0", headlineOf("id", "Title", null, null, null, "https://x.org", 2)!!.hasImage)
        assertNull("a zero date is no date", headlineOf("id", "Title", null, null, 0, "https://x.org", 0)!!.publishedAt)
    }

    @Test fun rowsWithoutWhatTheTabNeeds_areLeftOut() {
        assertNull(headlineOf(null, "Title", null, null, null, "https://x.org", 0))
        assertNull(headlineOf(" ", "Title", null, null, null, "https://x.org", 0))
        assertNull(headlineOf("id", "", null, null, null, "https://x.org", 0))
        assertNull(headlineOf("id", "Title", null, null, null, null, 0))
        assertNull("only web links", headlineOf("id", "Title", null, null, null, "javascript:alert(1)", 0))
        assertNull(headlineOf("id", "Title", null, null, null, "file:///sdcard/x", 0))
        assertNull(headlineOf("id", "Title", null, null, null, "https://", 0))
        assertEquals("HTTPS://X.ORG", headlineOf("id", "Title", null, null, null, "HTTPS://X.ORG", 0)!!.link)
    }

    @Test fun topics_needAnIdAndALabel() {
        assertEquals(Topic("WORLD", "World", 1), topicOf("WORLD", " World ", 1))
        assertEquals(Int.MAX_VALUE, topicOf("TECH", "Tech", null)!!.position)
        assertNull(topicOf(null, "World", 0))
        assertNull(topicOf("WORLD", " ", 0))
    }

    @Test fun theTabRefreshes_whenHeadlinesAreOlderThanFifteenMinutes() {
        val now = 10_000_000_000L
        assertTrue("never refreshed", needsRefresh(0, now))
        assertFalse(needsRefresh(now - 60_000, now))
        assertFalse("exactly 15 minutes is still fresh", needsRefresh(now - 15 * 60_000, now))
        assertTrue(needsRefresh(now - 15 * 60_000 - 1, now))
        assertFalse("a clock that went back", needsRefresh(now + 60_000, now))
    }

    @Test fun theAgeClock_ticksOnTheMinute() {
        val minute = 60_000L
        assertEquals(minute, ageTickDelay(10 * minute))
        assertEquals(1_000L, ageTickDelay(10 * minute + 59_000))
        assertEquals(30_000L, ageTickDelay(10 * minute + 30_000))
        assertEquals("never zero", 50L, ageTickDelay(11 * minute - 1))
        assertTrue(ageTickDelay(-1L) in 1L..minute)
    }

    @Test fun relativeTimes() {
        val now = 10_000_000_000L
        val minute = 60_000L
        assertEquals(RelativeTime.JustNow, relativeTime(now - 59_000, now))
        assertEquals(RelativeTime.JustNow, relativeTime(now + 5 * minute, now))
        assertEquals(RelativeTime.Minutes(1), relativeTime(now - minute, now))
        assertEquals(RelativeTime.Minutes(59), relativeTime(now - 59 * minute - 59_000, now))
        assertEquals(RelativeTime.Hours(1), relativeTime(now - 60 * minute, now))
        assertEquals(RelativeTime.Hours(23), relativeTime(now - 24 * 60 * minute + 1, now))
        assertEquals(RelativeTime.Days(1), relativeTime(now - 24 * 60 * minute, now))
        assertEquals(RelativeTime.Days(6), relativeTime(now - 7 * 24 * 60 * minute + 1, now))
        val old = now - 7 * 24 * 60 * minute
        assertEquals(RelativeTime.OnDate(old), relativeTime(old, now))
    }
}
