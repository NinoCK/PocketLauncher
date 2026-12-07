package io.github.ninock.pocketlauncher.core.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesTest {
    private fun of(vararg values: Pair<String, Any?>): FavoriteRow? = FavoriteRow.of(mapOf("_id" to 1L, "container" to -100L, "itemType" to 0L) + values)

    @Test fun everyColumnTheImporterReads_endsUpInTheRow() {
        // COLUMNS is what the app selects; of() must read each of them, or a column would be fetched for nothing.
        val values = Favorites.COLUMNS.associateWith { column -> if (column in Favorites.TEXT_COLUMNS) "text" else 7L }
        val row = FavoriteRow.of(values)!!
        assertEquals(
            FavoriteRow(
                7, 7, 7, screen = 7, cellX = 7.0, cellY = 7.0, rank = 7, profileId = 7,
                intent = "text", title = "text", widgetProvider = "text",
            ),
            row,
        )
        assertTrue(Favorites.REQUIRED_COLUMNS.all { it in Favorites.COLUMNS })
        assertTrue(Favorites.TEXT_COLUMNS.all { it in Favorites.COLUMNS })
        assertEquals(LauncherIntent.MAX_LENGTH, Favorites.MAX_TEXT)
    }

    @Test fun keys_areMatchedInAnyCase() {
        val row = FavoriteRow.of(mapOf("_ID" to 3L, "CONTAINER" to -101L, "ITEMTYPE" to 6L, "appwidgetprovider" to "a/.B", "PROFILEID" to 4L))!!
        assertEquals(FavoriteRow(3, -101, 6, profileId = 4, widgetProvider = "a/.B"), row)
    }

    @Test fun requiredValues_missingOrUnreadable_isNoRow() {
        assertNull(FavoriteRow.of(emptyMap()))
        assertNull(FavoriteRow.of(mapOf("container" to -100L, "itemType" to 0L)))
        assertNull(FavoriteRow.of(mapOf("_id" to 1L, "itemType" to 0L)))
        assertNull(FavoriteRow.of(mapOf("_id" to 1L, "container" to -100L)))
        for (bad in listOf(null, "", "  ", "x", "1.5", true, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, ByteArray(1))) {
            assertNull("_id $bad", of("_id" to bad))
            assertNull("container $bad", of("container" to bad))
            assertNull("itemType $bad", of("itemType" to bad))
        }
    }

    @Test fun integers_fromEveryStorageClass() {
        assertEquals(5L, of("_id" to 5L)!!.id)
        assertEquals(5L, of("_id" to 5)!!.id)
        assertEquals(5L, of("_id" to 5.0)!!.id)
        assertEquals(5L, of("_id" to " 5 ")!!.id)
        assertEquals(-100L, of("container" to "-100")!!.container)
        // A real with a fraction is cut toward zero; the first rank of a folder may be stored as 2.0.
        assertEquals(2L, of("rank" to 2.9)!!.rank)
        assertEquals(-2L, of("rank" to -2.9)!!.rank)
    }

    @Test fun integers_beyondTheirRange_areSaturatedOrRefused() {
        assertEquals(Long.MAX_VALUE, of("_id" to 1e30)!!.id)
        assertNull(of("_id" to "99999999999999999999"))
        assertNull(of("rank" to "x")!!.rank)
        assertNull(of("rank" to Double.NaN)!!.rank)
    }

    @Test fun itemType_mustFitAnInt() {
        assertEquals(Int.MAX_VALUE, of("itemType" to Int.MAX_VALUE.toLong())!!.itemType)
        assertEquals(Int.MIN_VALUE, of("itemType" to Int.MIN_VALUE.toLong())!!.itemType)
        assertNull(of("itemType" to Int.MAX_VALUE.toLong() + 1))
        assertNull(of("itemType" to Int.MIN_VALUE.toLong() - 1))
        assertNull(of("itemType" to 1e12))
        assertEquals(-1, of("itemType" to -1L)!!.itemType)
    }

    @Test fun positions_fromEveryStorageClass() {
        val row = of("cellX" to 3L, "cellY" to 4)!!
        assertEquals(3.0, row.cellX!!, 0.0)
        assertEquals(4.0, row.cellY!!, 0.0)
        assertEquals(1.5, of("cellX" to 1.5)!!.cellX!!, 0.0)
        assertEquals(2.5, of("cellX" to " 2.5 ")!!.cellX!!, 0.0)
        assertEquals(-0.5, of("cellY" to "-0.5")!!.cellY!!, 0.0)
    }

    @Test fun positions_thatAreNotFiniteNumbers_readAsNull() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, "NaN", "Infinity", "-Infinity", "abc", "", "1,5", true, ByteArray(2))) {
            val row = of("cellX" to bad, "cellY" to bad)!!
            assertNull("cellX $bad", row.cellX)
            assertNull("cellY $bad", row.cellY)
        }
        assertNull(of()!!.cellX)
    }

    @Test fun text_fromStringsAndNumbers_otherwiseNull() {
        assertEquals("x", of("intent" to "x")!!.intent)
        assertEquals("12", of("intent" to 12L)!!.intent)
        assertEquals("12", of("intent" to 12)!!.intent)
        assertEquals("1.5", of("intent" to 1.5)!!.intent)
        assertEquals("", of("intent" to "")!!.intent)
        assertNull(of("intent" to null)!!.intent)
        assertNull(of("intent" to true)!!.intent)
        assertNull(of("intent" to ByteArray(3))!!.intent)
        assertNull(of()!!.intent)
        assertEquals("12", of("appWidgetProvider" to 12L)!!.widgetProvider)
    }

    @Test fun text_readsUpToTheLimit_andDropsWhatIsLonger() {
        val atLimit = "a".repeat(Favorites.MAX_TEXT)
        assertEquals(atLimit, of("intent" to atLimit)!!.intent)
        assertEquals(atLimit, of("appWidgetProvider" to atLimit)!!.widgetProvider)
        assertNull(of("intent" to atLimit + "a")!!.intent)
        assertNull(of("appWidgetProvider" to atLimit + "a")!!.widgetProvider)
    }

    @Test fun titles_areTrimmedAndCut_andABlankOneIsNone() {
        assertEquals("Mail", of("title" to "  Mail\n")!!.title)
        assertEquals("a b", of("title" to " a b ")!!.title)
        assertEquals(Favorites.MAX_TITLE, of("title" to "x".repeat(Favorites.MAX_TITLE + 1))!!.title!!.length)
        assertEquals("x".repeat(Favorites.MAX_TITLE), of("title" to "x".repeat(Favorites.MAX_TITLE))!!.title)
        assertNull(of("title" to "")!!.title)
        assertNull(of("title" to " \t ")!!.title)
        assertNull(of("title" to null)!!.title)
        assertEquals("42", of("title" to 42L)!!.title)
    }

    @Test fun titles_trimBeforeTheyAreCut() {
        // Leading blanks don't use up the allowance.
        val title = of("title" to " ".repeat(50) + "y".repeat(Favorites.MAX_TITLE))!!.title
        assertEquals("y".repeat(Favorites.MAX_TITLE), title)
    }

    @Test fun aTitleOverTheTextLimit_isNoTitle_notACutOne() {
        // Titles go through the same text limit as intents before they are cut, so a huge one is dropped, not shortened.
        assertNull(of("title" to "t".repeat(Favorites.MAX_TEXT + 1))!!.title)
    }
}
