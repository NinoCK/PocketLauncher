package io.github.ninock.pocketlauncher.news

import android.database.Cursor
import io.github.ninock.pocketlauncher.core.news.FeedContract
import io.github.ninock.pocketlauncher.core.news.Headline
import io.github.ninock.pocketlauncher.core.news.Topic
import io.github.ninock.pocketlauncher.core.news.TopicChoice
import io.github.ninock.pocketlauncher.core.news.headlineOf
import io.github.ninock.pocketlauncher.core.news.topicOf

/*
 * PocketNews's cursors to the News tab's model. Columns are found by name (the contract's names; a projection may
 * reorder them), a column that is missing or NULL reads as absent, and a row the tab can't show (no id, title or web
 * link) is left out rather than failing the list. Ids are unique in what comes back, so the lists can key their rows.
 */

/** The headlines in [cursor], in PocketNews's order (version 2: the top story first, then newest first), at most [limit]. */
fun readHeadlines(cursor: Cursor, limit: Int = FeedContract.HEADLINES_LIMIT): List<Headline> {
    val id = cursor.getColumnIndex(FeedContract.HEADLINE_ID)
    val title = cursor.getColumnIndex(FeedContract.HEADLINE_TITLE)
    val source = cursor.getColumnIndex(FeedContract.HEADLINE_SOURCE)
    val language = cursor.getColumnIndex(FeedContract.HEADLINE_LANGUAGE)
    val published = cursor.getColumnIndex(FeedContract.HEADLINE_PUBLISHED_AT)
    val link = cursor.getColumnIndex(FeedContract.HEADLINE_LINK)
    val hasImage = cursor.getColumnIndex(FeedContract.HEADLINE_HAS_IMAGE)
    // Version 2 only: absent in version 1, which reads as no top story.
    val featured = cursor.getColumnIndex(FeedContract.HEADLINE_FEATURED)
    val seen = HashSet<String>()
    val out = ArrayList<Headline>()
    while (out.size < limit && cursor.moveToNext()) {
        val headline = headlineOf(
            id = cursor.text(id),
            title = cursor.text(title),
            source = cursor.text(source),
            language = cursor.text(language),
            publishedAt = cursor.number(published),
            link = cursor.text(link),
            hasImage = cursor.number(hasImage),
            featured = cursor.number(featured),
        ) ?: continue
        if (seen.add(headline.id)) out += headline
    }
    return out
}

/** The topics in [cursor], in PocketNews's tab order (version 2: its whole tab row, its All tab first). */
fun readTopics(cursor: Cursor): List<Topic> {
    val id = cursor.getColumnIndex(FeedContract.TOPIC_ID)
    val label = cursor.getColumnIndex(FeedContract.TOPIC_LABEL)
    val position = cursor.getColumnIndex(FeedContract.TOPIC_POSITION)
    val out = ArrayList<Topic>()
    while (cursor.moveToNext()) {
        topicOf(cursor.text(id), cursor.text(label), cursor.number(position))?.let(out::add)
    }
    return out.distinctBy { it.id }.sortedBy { it.position }
}

/** The topic choices in [cursor] (version 3), in PocketNews's order. */
fun readTopicChoices(cursor: Cursor): List<TopicChoice> {
    val id = cursor.getColumnIndex(FeedContract.TOPIC_ID)
    val label = cursor.getColumnIndex(FeedContract.TOPIC_LABEL)
    val position = cursor.getColumnIndex(FeedContract.TOPIC_POSITION)
    val enabled = cursor.getColumnIndex(FeedContract.TOPIC_ENABLED)
    val out = ArrayList<TopicChoice>()
    while (cursor.moveToNext()) {
        val topic = topicOf(cursor.text(id), cursor.text(label), cursor.number(position)) ?: continue
        out += TopicChoice(topic, cursor.number(enabled) == 1L)
    }
    return out.distinctBy { it.topic.id }.sortedBy { it.topic.position }
}

private fun Cursor.text(column: Int): String? = if (column < 0 || isNull(column)) null else getString(column)

private fun Cursor.number(column: Int): Long? = if (column < 0 || isNull(column)) null else getLong(column)
