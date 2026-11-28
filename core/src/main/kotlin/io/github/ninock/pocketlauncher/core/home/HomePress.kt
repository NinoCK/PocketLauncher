package io.github.ninock.pocketlauncher.core.home

enum class HomeEvent { PRESSED_ON_HOME, RETURNED_TO_HOME }

const val FOCUS_SETTLE_MS = 300L

/**
 * Tells a HOME press made while already on the home screen apart from a return from another app.
 * [focusHeldForMs]: how long the home window has held focus; null when it doesn't have it.
 */
fun classifyHomeIntent(stoppedSinceResume: Boolean, broughtToFront: Boolean, focusHeldForMs: Long?): HomeEvent =
    if (!stoppedSinceResume && !broughtToFront && focusHeldForMs != null && focusHeldForMs >= FOCUS_SETTLE_MS) {
        HomeEvent.PRESSED_ON_HOME
    } else {
        HomeEvent.RETURNED_TO_HOME
    }
