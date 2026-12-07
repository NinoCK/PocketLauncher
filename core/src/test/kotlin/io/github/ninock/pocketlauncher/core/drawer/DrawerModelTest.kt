package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun shownSections_allWhenTheyFit() {
        assertEquals(listOf(0, 1, 2), shownSections(3, 26))
        assertEquals(List(26) { it }, shownSections(26, 26))
        assertEquals(emptyList<Int>(), shownSections(0, 10))
    }

    @Test fun shownSections_sampleEvenly_keepingTheFirstAndLast() {
        // Latin and Greek letters together, on a short strip.
        val shown = shownSections(50, 20)
        assertEquals(20, shown.size)
        assertEquals(0, shown.first())
        assertEquals(49, shown.last())
        assertEquals(shown.sorted().distinct(), shown)
        val gaps = shown.zipWithNext { a, b -> b - a }
        assertTrue("evenly spread: $gaps", gaps.max() - gaps.min() <= 1)
        assertEquals(listOf(0), shownSections(50, 1))
        assertEquals(listOf(0, 49), shownSections(50, 2))
    }

    @Test fun sectionLetter_ofALabelStartingWithOnlyAMarkOrASymbol_isHash() {
        // A combining accent alone has nothing left once the marks are taken off.
        assertEquals("#", sectionLetter("\u0301accent"))
        assertEquals("#", sectionLetter("_underscore"))
        assertEquals("#", sectionLetter(" leading space"))
        assertEquals("A", sectionLetter("\u00c5ngstr\u00f6m"))
        assertEquals("A", sectionLetter("alpha"))
        // A letter outside the BMP is one character, not half of a surrogate pair.
        assertEquals("\uD835\uDC00", sectionLetter("\uD835\uDC00bold"))
    }

    @Test fun resolveTab_keepsWorkWhenThereIsAWorkProfile_andAllAlways() {
        val withWork = drawerModel(listOf(app("Mail"), app("Mail", "wm", work = true)), true, false, order)
        val without = drawerModel(listOf(app("Mail")), false, false, order)
        assertEquals(DrawerTab.WORK, resolveTab(DrawerTab.WORK, withWork))
        assertEquals(DrawerTab.ALL, resolveTab(DrawerTab.ALL, withWork))
        assertEquals(DrawerTab.ALL, resolveTab(DrawerTab.ALL, without))
    }

    @Test fun aWorkProfileWithNoApps_isAnEmptyWorkTab_notNoWorkTab() {
        val model = drawerModel(listOf(app("Mail")), hasWorkProfile = true, workPaused = true, labelOrder = order)
        assertEquals(emptyList<Any>(), model.work)
        assertEquals(emptyList<Section>(), model.workSections)
        assertTrue(model.workPaused)
        assertEquals(DrawerTab.WORK, resolveTab(DrawerTab.WORK, model))
    }

    @Test fun workAppsAreIgnored_withoutAWorkProfile() {
        val model = drawerModel(listOf(app("Mail"), app("Slack", work = true)), hasWorkProfile = false, workPaused = false, labelOrder = order)
        assertEquals(listOf("Mail"), model.all.map { it.label })
        assertNull(model.work)
        assertEquals(emptyList<Section>(), model.workSections)
    }

    @Test fun appOrder_breaksTiesByPackage_thenActivity_thenProfile() {
        fun entry(pkg: String, activity: String, serial: Long) =
            AppEntry(AppKey(pkg, activity, serial), "Same", ProfileKind.PERSONAL, false)
        val sorted = listOf(entry("b", "x", 0), entry("a", "y", 0), entry("a", "x", 10), entry("a", "x", 0)).sortedWith(appOrder(order))
        assertEquals(listOf("a/x/0", "a/x/10", "a/y/0", "b/x/0"), sorted.map { "${it.key.packageName}/${it.key.activityName}/${it.key.userSerial}" })
    }

    @Test fun sectionsOf_emptyAndRepeatedLetters() {
        assertEquals(emptyList<Section>(), sectionsOf(emptyList()))
        assertEquals(listOf(Section("A", 0)), sectionsOf(listOf("ant", "Axe", "\u00c1pple")))
        assertEquals(listOf(Section("A", 0), Section("B", 1), Section("#", 3)), sectionsOf(listOf("a", "b", "a", "1")))
    }

    @Test fun shownSections_withNoRoomAtAll_stillShowsTheFirst_andIsEmptyForNoSections() {
        assertEquals(listOf(0), shownSections(5, 0))
        assertEquals(listOf(0), shownSections(5, -3))
        assertEquals(emptyList<Int>(), shownSections(-1, 10))
        assertEquals(listOf(0), shownSections(1, 1))
        assertEquals("exactly as many as fit", listOf(0, 1, 2, 3, 4), shownSections(5, 5))
        assertEquals("spread over the strip, the last one included", listOf(0, 1, 3, 4), shownSections(5, 4))
    }
}
