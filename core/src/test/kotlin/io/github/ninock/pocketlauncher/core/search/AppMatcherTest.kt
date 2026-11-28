package io.github.ninock.pocketlauncher.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppMatcherTest {
    private fun index(vararg labels: String) = AppIndex(labels.toList()) { it }

    private fun ranked(query: String, vararg labels: String) = index(*labels).search(query).map { it.item }

    /** The highlighted parts of [label] for [query]. */
    private fun highlighted(query: String, label: String): List<String> =
        requireNotNull(matchLabel(query, label)) { "$query should match $label" }.ranges.map { label.substring(it) }

    @Test fun kinds_rankPrefix_thenWordStart_thenSubstring_thenInitials() {
        val labels = arrayOf("Google Calendar", "Pascal", "Calculator", "Excalibur", "Calendar")
        // Prefix (Calendar, shorter first, then Calculator), word start (Google Calendar), then substrings, the
        // earlier one first (Excalibur at 2, Pascal at 3).
        assertEquals(listOf("Calendar", "Calculator", "Google Calendar", "Excalibur", "Pascal"), ranked("cal", *labels))
        assertEquals(MatchKind.PREFIX, matchLabel("cal", "Calendar")?.kind)
        assertEquals(MatchKind.WORD_START, matchLabel("cal", "Google Calendar")?.kind)
        assertEquals(MatchKind.SUBSTRING, matchLabel("cal", "Pascal")?.kind)
        assertEquals(MatchKind.INITIALS, matchLabel("gcal", "Google Calendar")?.kind)
    }

    @Test fun anExactLabel_comesFirstAmongPrefixes() {
        assertEquals(listOf("Maps", "Mapsme Offline"), ranked("maps", "Mapsme Offline", "Maps"))
    }

    @Test fun withinAKind_theEarlierMatchWins_thenTheShorterLabel_thenTheListOrder() {
        // A prefix first; then word starts, the earlier one ("Ab Note", at 3) first.
        assertEquals(listOf("Notes", "Ab Note", "Abc Note"), ranked("note", "Abc Note", "Ab Note", "Notes"))
        // Substrings: "xnotes" (at 1) before "aaanote" (at 3).
        assertEquals(listOf("xnotes", "aaanote"), ranked("note", "aaanote", "xnotes"))
        // Same start, same length: the list order stays.
        assertEquals(listOf("Alpha", "Alpho"), ranked("alph", "Alpha", "Alpho"))
    }

    @Test fun wordStarts_includeCamelCaseHumps() {
        assertEquals(MatchKind.WORD_START, matchLabel("tube", "YouTube")?.kind)
        assertEquals(MatchKind.WORD_START, matchLabel("app", "WhatsApp")?.kind)
        assertEquals(listOf("Tube"), highlighted("tube", "YouTube"))
        // "ube" is inside a word.
        assertEquals(MatchKind.SUBSTRING, matchLabel("ube", "YouTube")?.kind)
    }

    @Test fun severalWords_eachStartingAWordInOrder() {
        assertEquals(MatchKind.WORD_START, matchLabel("goo cal", "My Google Calendar")?.kind)
        assertEquals(listOf("Goo", "Cal"), highlighted("goo cal", "My Google Calendar"))
        // Out of order, they only occur inside the label.
        assertEquals(MatchKind.SUBSTRING, matchLabel("lendar oogle", "Google Calendar Google")?.kind)
        assertNull(matchLabel("cal goo", "Google Calendar", allowTypo = false))
    }

    @Test fun initials_runAcrossWordStarts_skippingWords() {
        assertEquals(listOf("Y", "M"), highlighted("ym", "YouTube Music"))
        assertEquals(listOf("T", "M"), highlighted("tm", "YouTube Music"))
        assertEquals(listOf("G", "Cal"), highlighted("gcal", "Google Calendar"))
        assertEquals(listOf("Wi", "Fi"), highlighted("wifi", "Wi-Fi Settings"))
        assertNull(matchLabel("my", "YouTube Music", allowTypo = false))
    }

    @Test fun oneTypo_matchesAWordStart_forThreeLettersOrMore() {
        assertEquals(MatchKind.TYPO, matchLabel("gmial", "Gmail")?.kind) // swapped
        assertEquals(MatchKind.TYPO, matchLabel("camra", "Camera")?.kind) // missing
        assertEquals(MatchKind.TYPO, matchLabel("whatsaap", "WhatsApp")?.kind) // wrong
        assertEquals(MatchKind.TYPO, matchLabel("maaps", "Maps")?.kind) // extra
        assertEquals(MatchKind.TYPO, matchLabel("calnedar", "Google Calendar")?.kind) // a later word
        assertEquals(listOf("Camera"), highlighted("camra", "Camera"))
        assertNull("two letters never match with a typo", matchLabel("cm", "Camera"))
        assertNull("two typos are too many", matchLabel("cmrea", "Camera"))
    }

    @Test fun typoMatches_showOnlyWhenNothingMatchedBetter() {
        // "cam" is within one typo of "Cal…", but Camera matched outright.
        assertEquals(listOf("Camera"), ranked("cam", "Calendar", "Camera", "Calculator"))
        assertEquals(listOf("Camera"), ranked("camra", "Calendar", "Camera"))
        assertEquals(MatchKind.TYPO, index("Camera").search("camra").single().kind)
    }

    @Test fun accentsAndCase_areIgnored_inGreekToo() {
        assertEquals(MatchKind.PREFIX, matchLabel("ρυθμισεις", "Ρυθμίσεις")?.kind)
        assertEquals(MatchKind.PREFIX, matchLabel("ΡΥΘΜΊΣΕΙΣ", "ρυθμίσεις")?.kind)
        // Tonos typed in the query, none in the label; the final sigma matches σ.
        assertEquals(MatchKind.PREFIX, matchLabel("μουσική", "ΜΟΥΣΙΚΗ")?.kind)
        assertEquals(MatchKind.PREFIX, matchLabel("ρυθμισεισ", "Ρυθμίσεις")?.kind)
        assertEquals(MatchKind.WORD_START, matchLabel("αλμπουμ", "Τα Άλμπουμ")?.kind)
        assertEquals(MatchKind.PREFIX, matchLabel("ecran", "Écran")?.kind)
        assertEquals(MatchKind.PREFIX, matchLabel("Uber", "über")?.kind)
        assertEquals(MatchKind.PREFIX, matchLabel("καϊ", "Καΐρο")?.kind)
    }

    @Test fun highlights_coverTheOriginalLetters_accentsIncluded() {
        // "Ρυθμίσεις" in NFD has the tonos as its own mark; the range still ends on the original letters.
        assertEquals(listOf("Ρυθμί"), highlighted("ρυθμι", "Ρυθμίσεις"))
        assertEquals(listOf("Écr"), highlighted("ecr", "Écran"))
        // A decomposed label (é as e + a combining acute) keeps its mark inside the range.
        val decomposed = "Café Bar"
        assertEquals(listOf("Café"), highlighted("cafe", decomposed))
        // A letter outside the BMP counts as one.
        assertEquals(listOf("𝐀b"), highlighted("𝐀b", "𝐀bc"))
    }

    @Test fun blankQueries_matchNothing_andSpacesAreSqueezed() {
        assertTrue(index("Calendar").search("   ").isEmpty())
        assertTrue(index("Calendar").search("").isEmpty())
        assertEquals(MatchKind.PREFIX, matchLabel("  google   cal ", "Google Calendar")?.kind)
    }

    @Test(timeout = 5_000)
    fun aLongPastedQuery_againstALabelOfManyWords_staysQuick() {
        // Initials backtrack across words; without remembering its failures this took 2^40 steps.
        val label = List(40) { "a" }.joinToString(" ")
        assertNull(matchLabel("a".repeat(39) + "b", label))
        assertNull(matchLabel("a".repeat(5_000), label))
        assertEquals("one letter from each of the 40 words", MatchKind.INITIALS, matchLabel("a".repeat(40), label)?.kind)
        assertTrue(index(label, "Calendar").search("a".repeat(20_000)).isEmpty())
    }

    @Test fun theLimit_keepsTheBest() {
        assertEquals(listOf("Calendar", "Calculator"), index("Pascal", "Calculator", "Calendar").search("cal", limit = 2).map { it.item })
    }

    @Test fun withinOneEdit_coversEachKindOfTypo() {
        assertTrue(withinOneEdit("abc", "abc"))
        assertTrue(withinOneEdit("abc", "abd"))
        assertTrue(withinOneEdit("abc", "acb"))
        assertTrue(withinOneEdit("abc", "abcd"))
        assertTrue(withinOneEdit("abcd", "abc"))
        assertTrue(withinOneEdit("abc", "xabc"))
        assertFalse(withinOneEdit("abc", "bca"))
        assertFalse(withinOneEdit("abc", "ab cd"))
        assertFalse(withinOneEdit("abcd", "ab"))
    }

    @Test fun searchResults_andEnter() {
        val apps = index("Calendar", "Camera")
        val results = searchApps("cal", apps)
        assertEquals(listOf("Calendar"), results.apps.map { it.item })
        assertNull(results.calculation)
        assertEquals(EnterAction.Launch("Calendar"), enterAction(results, webAvailable = true))
        val none = searchApps("weather today", apps)
        assertEquals(EnterAction.Web("weather today"), enterAction(none, webAvailable = true))
        assertNull(enterAction(none, webAvailable = false))
        assertNull(enterAction(searchApps("  ", apps), webAvailable = true))
        assertEquals(4.0, searchApps("2+2", apps).calculation?.value)
    }

    @Test fun results_areShownOnlyForTheTextTheyWereWorkedOutFor() {
        val maps = searchApps("ma", index("Maps", "Mail"))
        assertEquals(maps, maps.forText("ma"))
        // Reopened with an empty field, or typed on: the last query's rows aren't the field's.
        assertNull(maps.forText(""))
        assertNull(maps.forText("map"))
        assertNull(SearchResults.empty<String>().forText("m"))
    }

    @Test fun results_areShownOnlyForTheScopeTheyWereWorkedOutIn() {
        // The drawer's tab: after a switch, the old tab's results for the same text aren't the new tab's.
        val all = searchApps("ma", index("Maps", "Mail"), scope = "ALL")
        assertEquals(all, all.forText("ma", "ALL"))
        assertNull(all.forText("ma", "WORK"))
        assertNull(all.forText("ma"))
        assertEquals("WORK", searchApps(" ", index("Maps"), scope = "WORK").scope)
    }
}
