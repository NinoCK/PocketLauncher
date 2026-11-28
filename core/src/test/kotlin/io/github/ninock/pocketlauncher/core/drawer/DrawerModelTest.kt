package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrawerModelTest {
    private val order = java.text.Collator.getInstance(java.util.Locale.ENGLISH).apply { strength = java.text.Collator.PRIMARY }
    private fun app(label: String, pkg: String = label.lowercase().ifEmpty { "x" }, work: Boolean = false) =
        AppEntry(AppKey("p.$pkg", "p.$pkg.Main", if (work) 10 else 0), label, if (work) ProfileKind.WORK else ProfileKind.PERSONAL, false)

    @Test fun sortsCaseAndAccentInsensitive_tiesByPackage() {
        val m = drawerModel(listOf(app("éclair", "b"), app("Eclair", "a"), app("apple")), false, false, order)
        assertEquals(listOf("p.apple", "p.a", "p.b"), m.all.map { it.key.packageName })
    }

    @Test fun sectionLetters() {
        assertEquals("E", sectionLetter("éclair"))
        assertEquals("Ε", sectionLetter("Έκθεση"))   // Greek capital epsilon, tonos removed
        assertEquals("#", sectionLetter("7-Zip"))
        assertEquals("#", sectionLetter("😀 Smile"))
        assertEquals("#", sectionLetter(""))
        assertEquals("ع", sectionLetter("عربي"))
    }

    @Test fun sectionsPointAtFirstIndex() {
        val m = drawerModel(listOf(app("Bee"), app("ant"), app("Bob"), app("9gag")), false, false, order)
        assertEquals(listOf(Section("#", 0), Section("A", 1), Section("B", 2)), m.allSections)
    }

    @Test fun workAppsSeparated() {
        val m = drawerModel(listOf(app("Mail"), app("Mail", "wm", work = true)), true, false, order)
        assertEquals(1, m.all.size); assertEquals(1, m.work!!.size)
    }

    @Test fun noWorkProfile_workIsNull() {
        assertNull(drawerModel(listOf(app("Mail")), false, false, order).work)
    }

    @Test fun resolveTab_fallsBackWhenWorkGone() {
        val m = drawerModel(listOf(app("Mail")), false, false, order)
        assertEquals(DrawerTab.ALL, resolveTab(DrawerTab.WORK, m))
    }
}
