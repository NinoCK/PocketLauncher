package io.github.ninock.pocketlauncher.news

import android.database.Cursor
import io.github.ninock.pocketlauncher.core.news.Headline
import io.github.ninock.pocketlauncher.core.news.Topic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * PocketNews's cursors to the News tab's model, from a fake [Cursor]: a table of named columns and rows, answering only
 * what a cursor reader asks (column indices by name, moving on, NULL checks, strings and numbers), with values typed
 * as the contract gives them (`published_at` INTEGER or NULL, `has_image` 0/1, the rest TEXT).
 */
class FeedCursorsTest {
    private fun cursor(columns: List<String>, rows: List<List<Any?>>): Cursor {
        var at = -1
        var closed = false
        return Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java)) { _, method, args ->
            fun value(): Any? = rows[at][args!![0] as Int]
            when (method.name) {
                "getColumnIndex" -> columns.indexOf(args!![0] as String)
                "getColumnIndexOrThrow" -> columns.indexOf(args!![0] as String).also { require(it >= 0) }
                "getColumnCount" -> columns.size
                "getColumnNames" -> columns.toTypedArray()
                "getCount" -> rows.size
                "moveToNext" -> if (at + 1 < rows.size) {
                    at++
                    true
                } else {
                    at = rows.size
                    false
                }
                "moveToFirst" -> rows.isNotEmpty().also { at = 0 }
                "isNull" -> value() == null
                "getString" -> value()?.toString()
                "getLong" -> when (val v = value()) {
                    null -> 0L
                    is Number -> v.toLong()
                    else -> error("not a number: $v")
                }
                "getInt" -> (value() as Number?)?.toInt() ?: 0
                "close" -> {
                    closed = true
                    Unit
                }
                "isClosed" -> closed
                else -> error("a feed reader shouldn't need Cursor.${method.name}")
            }
        } as Cursor
    }

    private val headlineColumns = listOf("id", "title", "source_name", "language", "published_at", "link", "has_image")

    @Test fun topicChoices_areReadInPocketNewsOrder_withTheirState() {
        val c = cursor(
            listOf("id", "label", "position", "enabled"),
            listOf(listOf("WORLD", "World", 1L, 0L), listOf("TOP", "Top stories", 0L, 1L), listOf(null, "No id", 2L, 1L)),
        )
        val choices = readTopicChoices(c)
        assertEquals(listOf("TOP" to true, "WORLD" to false), choices.map { it.topic.id to it.enabled })
    }

    @Test fun headlines_areReadByColumnName_withTheirTypes() {
        val c = cursor(
            headlineColumns,
            listOf(
                listOf("aaaaaaaaaaaaaaaaaaaaaaaa", "First", "Kathimerini", "el", 1_764_000_000_000L, "https://example.gr/1", 1L),
                listOf("bbbbbbbbbbbbbbbbbbbbbbbb", "Second", "Le Monde", "fr", null, "https://example.fr/2", 0L),
            ),
        )
        val headlines = readHeadlines(c)
        assertEquals(
            listOf(
                Headline("aaaaaaaaaaaaaaaaaaaaaaaa", "First", "Kathimerini", "el", 1_764_000_000_000L, "https://example.gr/1", hasImage = true),
                Headline("bbbbbbbbbbbbbbbbbbbbbbbb", "Second", "Le Monde", "fr", null, "https://example.fr/2", hasImage = false),
            ),
            headlines,
        )
    }

    @Test fun aProjectionInAnotherOrder_orWithoutOptionalColumns_stillReads() {
        val c = cursor(listOf("link", "title", "id"), listOf(listOf("https://x.org/a", "Only these", "cccccccccccccccccccccccc")))
        val headline = readHeadlines(c).single()
        assertEquals("cccccccccccccccccccccccc", headline.id)
        assertEquals("", headline.source)
        assertEquals(null, headline.publishedAt)
        assertEquals(false, headline.hasImage)
    }

    @Test fun rowsTheTabCantShow_areSkipped_andIdsAreUnique() {
        val c = cursor(
            headlineColumns,
            listOf(
                listOf(null, "No id", "S", "en", null, "https://x.org/1", 0L),
                listOf("d1", null, "S", "en", null, "https://x.org/2", 0L),
                listOf("d2", "Not a web link", "S", "en", null, "ftp://x.org/3", 0L),
                listOf("d3", "Good", "S", "en", 5L, "https://x.org/4", 1L),
                listOf("d3", "Good again", "S", "en", 6L, "https://x.org/4", 1L),
            ),
        )
        assertEquals(listOf("d3"), readHeadlines(c).map { it.id })
    }

    @Test fun headlines_stopAtTheLimit() {
        val rows = (0 until 80).map { listOf("id$it", "T$it", "S", "en", it.toLong() + 1, "https://x.org/$it", 0L) }
        assertEquals(50, readHeadlines(cursor(headlineColumns, rows)).size)
        assertEquals(3, readHeadlines(cursor(headlineColumns, rows), limit = 3).size)
    }

    @Test fun anEmptyCursor_readsAsNoHeadlines() {
        assertTrue(readHeadlines(cursor(headlineColumns, emptyList())).isEmpty())
    }

    /** Version 2's headlines: the same columns plus `featured`, the top story first, as PocketNews orders them. */
    @Test fun versionTwoHeadlines_keepPocketNewsOrder_andTheTopStory() {
        val c = cursor(
            headlineColumns + "featured",
            listOf(
                listOf("top", "Top story", "Le Monde", "fr", 1_000L, "https://example.fr/top", 1L, 1L),
                listOf("newer", "Newer, no image", "BBC", "en", 9_000L, "https://example.org/n", 0L, 0L),
                listOf("older", "Older", "Kathimerini", "el", 500L, "https://example.gr/o", 1L, 0L),
            ),
        )
        val headlines = readHeadlines(c)
        assertEquals("not re-sorted by date", listOf("top", "newer", "older"), headlines.map { it.id })
        assertEquals(listOf(true, false, false), headlines.map { it.featured })
        // Version 1 has no featured column: no top story.
        assertTrue(readHeadlines(cursor(headlineColumns, listOf(listOf("a", "A", "S", "en", 5L, "https://x.org/a", 1L)))).none { it.featured })
    }

    /** Version 2's topics are PocketNews's whole tab row: its All first, with its own labels. */
    @Test fun versionTwoTopics_arePocketNewsTabs_allFirst() {
        val c = cursor(
            listOf("id", "label", "position"),
            listOf(listOf("WORLD", "Κόσμος", 2L), listOf("ALL", "Όλα", 0L), listOf("TOP", "Κύριες ειδήσεις", 1L), listOf("SPORTS", " ", 3L)),
        )
        assertEquals(
            listOf(Topic("ALL", "Όλα", 0), Topic("TOP", "Κύριες ειδήσεις", 1), Topic("WORLD", "Κόσμος", 2)),
            readTopics(c),
        )
    }

    @Test fun topics_inTabOrder() {
        val c = cursor(
            listOf("id", "label", "position"),
            listOf(listOf("TECH", "Τεχνολογία", 2L), listOf("TOP", "Top", 0L), listOf("WORLD", "World", 1L), listOf(null, "Broken", 3L)),
        )
        assertEquals(listOf(Topic("TOP", "Top", 0), Topic("WORLD", "World", 1), Topic("TECH", "Τεχνολογία", 2)), readTopics(c))
    }
}
