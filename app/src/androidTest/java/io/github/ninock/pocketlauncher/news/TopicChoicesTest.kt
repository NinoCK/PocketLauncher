package io.github.ninock.pocketlauncher.news

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ninock.pocketlauncher.core.news.FeedContract
import io.github.ninock.pocketlauncher.core.news.TopicChoice
import io.github.ninock.pocketlauncher.core.news.canChooseTopics
import io.github.ninock.pocketlauncher.core.panel.FeedStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Choosing topics in the installed PocketNews (1.5.0 or later; skipped without it). The topic is put back as it was. */
@RunWith(AndroidJUnit4::class)
class TopicChoicesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun choices(pkg: String): List<TopicChoice> = PocketNews.withClient(context, pkg) { client ->
        client.query(PocketNews.uri(pkg, FeedContract.PATH_TOPIC_CHOICES), null, null, null, null)!!.use(::readTopicChoices)
    }

    private fun tabs(pkg: String): List<String> = PocketNews.withClient(context, pkg) { client ->
        client.query(PocketNews.topicsUri(pkg, FeedContract.LATEST), null, null, null, null)!!.use(::readTopics).map { it.id }
    }

    @Test fun aTopicSwitchedHere_isSwitchedInPocketNews_andTheTabsFollow() {
        val found = PocketNews.check(context)
        assumeTrue("PocketNews 1.5.0 or later", found.status == FeedStatus.READY && canChooseTopics(found.contractVersion))
        val pkg = found.packageName!!
        val before = choices(pkg)
        assertEquals("the tabs are All, then the topics switched on", listOf("ALL") + before.filter { it.enabled }.map { it.topic.id }, tabs(pkg))
        val last = before.last()
        val id = last.topic.id
        try {
            assertTrue(PocketNews.setTopic(context, pkg, id, !last.enabled))
            assertEquals(!last.enabled, choices(pkg).last().enabled)
            assertEquals(!last.enabled, id in tabs(pkg))
        } finally {
            PocketNews.setTopic(context, pkg, id, last.enabled)
        }
        assertEquals(before, choices(pkg))
        assertFalse("not a topic", PocketNews.setTopic(context, pkg, "WEATHER", true))
        assertFalse("All can't be switched off", PocketNews.setTopic(context, pkg, "ALL", false))
    }
}
