package io.github.ninock.pocketlauncher.core.panel

import io.github.ninock.pocketlauncher.core.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PanelShortcutsTest {
    private val mail = PanelShortcut.App(AppKey("com.mail", "com.mail.Main", 0))
    private val workMail = PanelShortcut.App(AppKey("com.mail", "com.mail.Main", 10))
    private val compose = PanelShortcut.Shortcut("com.mail", "compose", 0, "Compose")
    private val card = PanelCard("s", PanelCardKind.SHORTCUTS)

    @Test fun codec_roundTripsAppsAndShortcuts() {
        val list = listOf(mail, compose, workMail)
        assertEquals(list, decodePanelShortcuts(encodePanelShortcuts(list)))
    }

    @Test fun decode_readsDamageAsNone_andSkipsBadEntries() {
        assertEquals(emptyList<PanelShortcut>(), decodePanelShortcuts(null))
        assertEquals(emptyList<PanelShortcut>(), decodePanelShortcuts("[["))
        val raw = """[{"t":"app","k":"nonsense"},{"t":"other"},{"t":"shortcut","p":"x"},{"t":"shortcut","p":"com.a","i":"go","u":3},7,{"t":"app","k":"com.mail/com.mail.Main#0"}]"""
        assertEquals(listOf(PanelShortcut.Shortcut("com.a", "go", 3, "go"), mail), decodePanelShortcuts(raw))
    }

    @Test fun decode_keepsEachEntryOnce_andAtMostTwelve() {
        assertEquals(listOf(mail), decodePanelShortcuts(encodePanelShortcuts(listOf(mail, mail))))
        val many = (1..20).map { PanelShortcut.Shortcut("com.a", "s$it", 0, "S$it") }
        assertEquals(many.take(MAX_PANEL_SHORTCUTS), decodePanelShortcuts(encodePanelShortcuts(many)))
    }

    @Test fun uninstalledApps_dropOut_ofEveryEntryOfTheirs() {
        val list = listOf(mail, compose, workMail, PanelShortcut.Shortcut("com.gone", "x", 0, "X"))
        val shown = stillInstalled(list) { pkg, serial -> pkg == "com.mail" && serial == 0L }
        assertEquals(listOf(mail, compose), shown)
    }

    @Test fun add_appendsUntilFull_andRefusesARepeat() {
        val one = (addPanelShortcut(emptyList(), mail) as ShortcutAdded.Added).entries
        assertEquals(ShortcutAdded.Duplicate, addPanelShortcut(one, mail))
        // The same app in the work profile is another entry.
        assertEquals(listOf(mail, workMail), (addPanelShortcut(one, workMail) as ShortcutAdded.Added).entries)
        val full = (1..MAX_PANEL_SHORTCUTS).map { PanelShortcut.Shortcut("com.a", "s$it", 0, "S$it") }
        assertEquals(ShortcutAdded.Full, addPanelShortcut(full, mail))
    }

    @Test fun remove_andOrder() {
        val list = listOf(mail, compose, workMail)
        assertEquals(listOf(mail, workMail), removePanelShortcut(list, compose.id))
        assertEquals(listOf(workMail, mail, compose), orderPanelShortcuts(list, listOf(workMail.id, mail.id, compose.id)))
        assertEquals(listOf(compose, mail, workMail), orderPanelShortcuts(list, listOf(compose.id, "nope", compose.id)))
    }

    @Test fun editPanelShortcuts_keepsOtherKeys_andTheKeyGoesWithTheLastEntry() {
        val cards = listOf(card.copy(extras = mapOf("future.key" to "kept")), PanelCard("p", PanelCardKind.PEOPLE))
        val edited = editPanelShortcuts(cards, "s") { (addPanelShortcut(it, mail) as ShortcutAdded.Added).entries }!!
        assertEquals(listOf(mail), shortcutsOf(edited[0]))
        assertEquals("kept", edited[0].extras["future.key"])
        assertEquals(mapOf("future.key" to "kept"), editPanelShortcuts(edited, "s") { removePanelShortcut(it, mail.id) }!![0].extras)
        assertNull(editPanelShortcuts(cards, "p") { it })
        assertNull(editPanelShortcuts(cards, "gone") { it })
        assertNull(editPanelShortcuts(cards, "s") { null })
    }
}
