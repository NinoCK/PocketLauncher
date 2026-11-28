package io.github.ninock.pocketlauncher.core.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomePressTest {
    @Test fun stopped_isReturn() = assertEquals(HomeEvent.RETURNED_TO_HOME, classifyHomeIntent(true, false, 5_000))
    @Test fun broughtToFront_isReturn() = assertEquals(HomeEvent.RETURNED_TO_HOME, classifyHomeIntent(false, true, 5_000))
    @Test fun noFocusYet_isReturn() = assertEquals(HomeEvent.RETURNED_TO_HOME, classifyHomeIntent(false, false, null))
    @Test fun focusNotSettled_isReturn() = assertEquals(HomeEvent.RETURNED_TO_HOME, classifyHomeIntent(false, false, 299))
    @Test fun settledFocus_isPressOnHome() = assertEquals(HomeEvent.PRESSED_ON_HOME, classifyHomeIntent(false, false, 300))
}
