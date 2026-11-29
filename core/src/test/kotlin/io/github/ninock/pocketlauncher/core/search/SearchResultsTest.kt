package io.github.ninock.pocketlauncher.core.search

import org.junit.Test
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame

class SearchResultsTest {
    private val forA = SearchResults<String>("a", emptyList(), null, scope = "all")

    @Test
    fun resultsForTheTextWin() {
        val forAb = SearchResults<String>("ab", emptyList(), null, scope = "all")
        assertSame(forAb, forAb.forTyping("ab", "all", lastShown = forA))
    }

    @Test
    fun theRowsShownStayUntilTheNewOnesLand() {
        assertSame(forA, forA.forTyping("ab", "all", lastShown = forA))
    }

    @Test
    fun aBlankFieldShowsNoResults() {
        assertNull(forA.forTyping("", "all", lastShown = forA))
        assertNull(forA.forTyping("  ", "all", lastShown = forA))
    }

    @Test
    fun anotherScopeNeverShowsTheLastOnesRows() {
        assertNull(forA.forTyping("ab", "work", lastShown = forA))
    }

    @Test
    fun nothingShownYetMeansNothingStale() {
        assertNull(forA.forTyping("ab", "all", lastShown = null))
        assertNull(forA.forTyping("ab", "all", lastShown = SearchResults.empty()))
    }
}
