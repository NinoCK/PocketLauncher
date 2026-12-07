package io.github.ninock.pocketlauncher.actions

import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.URL
import java.net.URLClassLoader

/**
 * A gesture action's text form and the list a picker shows must not depend on which action the process touches first:
 * the actions are objects of one interface whose companion holds tables naming them, so a class-initialisation cycle
 * leaves a null in those tables when an object is initialised before its interface. Each case below runs in a class
 * loader of its own, so the first touch really is the one named; in the shared test JVM the order is whatever ran before.
 */
class GestureActionInitTest {
    private val names = mapOf(
        "None" to "none",
        "LockScreen" to "lock",
        "Notifications" to "notifications",
        "QuickSettings" to "quick_settings",
        "Search" to "search",
        "AppDrawer" to "drawer",
        "Panel" to "panel",
        "RecentApps" to "recents",
        "Flashlight" to "flashlight",
        "EditHome" to "edit_home",
        "LauncherSettings" to "settings",
    )

    private fun location(type: Class<*>): URL = type.protectionDomain.codeSource.location

    /** A loader that holds a private copy of `:core` and the Kotlin library, and nothing of this test's own. */
    private fun freshLoader() = URLClassLoader(arrayOf(location(GestureAction::class.java), location(Unit::class.java)), null)

    @Test fun whicheverActionIsTouchedFirst_theTablesNameEveryAction() {
        names.forEach { (name, text) ->
            val loader = freshLoader()
            val base = "io.github.ninock.pocketlauncher.core.gestures.GestureAction"
            val action = Class.forName("$base\$$name", true, loader).getField("INSTANCE").get(null)
            val iface = Class.forName(base, true, loader)
            val companion = iface.getField("Companion").get(null)
            val encoded = companion.javaClass.getMethod("encode", iface).invoke(companion, action)
            assertEquals("encode($name) after touching $name first", text, encoded)
            val builtIn = companion.javaClass.getMethod("getBuiltIn").invoke(companion) as List<*>
            assertFalse("the picker's list after touching $name first: $builtIn", builtIn.any { it == null })
            assertEquals(11, builtIn.size)
        }
    }
}
