package io.github.ninock.pocketlauncher.core.searchbar

import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem.DATE
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem.FLASHLIGHT
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem.SETTINGS
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem.VOICE
import io.github.ninock.pocketlauncher.core.searchbar.SearchBarItem.WEATHER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchBarItemsTest {
    private val everything: (SearchBarItem) -> Boolean = { true }

    @Test fun nothingStored_givesTheDefaults_voiceOnly() {
        listOf(null, "", "  ").forEach { stored ->
            val items = SearchBarItems.decode(stored)
            assertEquals(listOf(WEATHER, VOICE, DATE, FLASHLIGHT, SETTINGS), items.order)
            assertEquals(setOf(VOICE), items.on)
            assertEquals(listOf(VOICE), items.visible(everything))
        }
    }

    @Test fun encode_thenDecode_keepsTheOrderAndTheSwitches() {
        val items = SearchBarItems.DEFAULT.turned(WEATHER, true).turned(DATE, true).moved(SETTINGS, -4).turned(VOICE, false)
        assertEquals(listOf(SETTINGS, WEATHER, VOICE, DATE, FLASHLIGHT), items.order)
        assertEquals("-SETTINGS,+WEATHER,-VOICE,+DATE,-FLASHLIGHT", items.encode())
        assertEquals(items, SearchBarItems.decode(items.encode()))
    }

    @Test fun decode_dropsUnknownAndRepeatedNames_andAddsMissingItemsInTheirDefaultState() {
        val items = SearchBarItems.decode("+DATE, +TELEPORT,-DATE,garbage,+,-WEATHER")
        // DATE once (its first mention wins), WEATHER as stored, then the rest as new items: VOICE on by default.
        assertEquals(listOf(DATE, WEATHER, VOICE, FLASHLIGHT, SETTINGS), items.order)
        assertEquals(setOf(DATE, VOICE), items.on)
    }

    @Test fun moved_stopsAtTheEnds() {
        val items = SearchBarItems.DEFAULT
        assertEquals(items, items.moved(WEATHER, -1))
        assertEquals(items, items.moved(SETTINGS, 1))
        assertEquals(listOf(VOICE, WEATHER, DATE, FLASHLIGHT, SETTINGS), items.moved(WEATHER, 1).order)
        assertEquals(listOf(WEATHER, VOICE, SETTINGS, DATE, FLASHLIGHT), items.moved(SETTINGS, -2).order)
        assertEquals(listOf(VOICE, DATE, FLASHLIGHT, SETTINGS, WEATHER), items.moved(WEATHER, 99).order)
    }

    @Test fun atMostThreeShow_inOrder_andTheRestAreHiddenByTheLimit() {
        val items = SearchBarItem.entries.fold(SearchBarItems.DEFAULT) { acc, item -> acc.turned(item, true) }
        assertEquals(MAX_VISIBLE_ITEMS, items.visible(everything).size)
        assertEquals(listOf(WEATHER, VOICE, DATE), items.visible(everything))
        assertEquals(ItemState.SHOWN, items.stateOf(DATE, everything))
        assertEquals(ItemState.HIDDEN_BY_LIMIT, items.stateOf(FLASHLIGHT, everything))
        assertEquals(ItemState.HIDDEN_BY_LIMIT, items.stateOf(SETTINGS, everything))
        // Moving one up takes another's place.
        val moved = items.moved(SETTINGS, -4)
        assertEquals(listOf(SETTINGS, WEATHER, VOICE), moved.visible(everything))
        assertEquals(ItemState.HIDDEN_BY_LIMIT, moved.stateOf(DATE, everything))
    }

    @Test fun anItemThatCantWorkHere_neverShows_norTakesAPlace() {
        val items = SearchBarItem.entries.fold(SearchBarItems.DEFAULT) { acc, item -> acc.turned(item, true) }
        val noVoiceNoFlash: (SearchBarItem) -> Boolean = { it != VOICE && it != FLASHLIGHT }
        assertEquals(listOf(WEATHER, DATE, SETTINGS), items.visible(noVoiceNoFlash))
        assertEquals(ItemState.UNAVAILABLE, items.stateOf(VOICE, noVoiceNoFlash))
        assertEquals(ItemState.UNAVAILABLE, items.turned(VOICE, false).stateOf(VOICE, noVoiceNoFlash))
        assertEquals(ItemState.SHOWN, items.stateOf(SETTINGS, noVoiceNoFlash))
    }

    @Test fun offItems_areOff_andNothingOnShowsNothing() {
        val none = SearchBarItems.DEFAULT.turned(VOICE, false)
        assertTrue(none.visible(everything).isEmpty())
        SearchBarItem.entries.forEach { assertEquals(ItemState.OFF, none.stateOf(it, everything)) }
        assertFalse(none.isOn(VOICE))
    }

    @Test(expected = IllegalArgumentException::class)
    fun aListWithoutEveryItemOnce_isRefused() {
        SearchBarItems(listOf(WEATHER, WEATHER, DATE, FLASHLIGHT, SETTINGS), emptySet())
    }
}
