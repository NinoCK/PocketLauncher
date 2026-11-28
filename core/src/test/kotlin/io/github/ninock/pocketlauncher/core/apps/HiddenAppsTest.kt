package io.github.ninock.pocketlauncher.core.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class HiddenAppsTest {
    private val mail = AppEntry(AppKey("com.mail", "com.mail.Main", 0), "Mail", ProfileKind.PERSONAL, suspended = false)
    private val maps = AppEntry(AppKey("com.maps", "com.maps.Main", 0), "Maps", ProfileKind.PERSONAL, suspended = false)
    private val workMail = AppEntry(AppKey("com.mail", "com.mail.Main", 10), "Mail", ProfileKind.WORK, suspended = false)

    @Test fun hiddenApps_leaveTheDrawer_perProfile() {
        val hidden = setOf(mail.key.flatten())
        assertEquals(listOf(maps, workMail), drawerApps(listOf(mail, maps, workMail), hidden, emptyMap()))
    }

    @Test fun nothingHiddenOrRenamed_isTheSameList() {
        val apps = listOf(mail, maps)
        assertSame(apps, drawerApps(apps, emptySet(), emptyMap()))
    }

    @Test fun labelOverrides_replaceTheLabel_blankOnesAreIgnored() {
        val labels = mapOf(mail.key.flatten() to "  Post  ", maps.key.flatten() to "   ")
        val shown = drawerApps(listOf(mail, maps), emptySet(), labels)
        assertEquals(listOf("Post", "Maps"), shown.map { it.label })
    }

    @Test fun recents_dropHiddenKeys_inOrder() {
        val keys = listOf(maps.key, mail.key, workMail.key)
        assertEquals(listOf(maps.key, workMail.key), withoutHidden(keys, setOf(mail.key.flatten())))
        assertSame(keys, withoutHidden(keys, emptySet()))
    }

    @Test fun hiddenKeys_skipMalformedEntries() {
        assertEquals(setOf(mail.key), hiddenKeys(setOf(mail.key.flatten(), "garbage", "#3")))
    }

    @Test fun hideAndUnhide() {
        val hidden = setHidden(emptySet(), mail.key, hide = true)
        assertEquals(setOf(mail.key.flatten()), hidden)
        assertEquals(emptySet<String>(), setHidden(hidden, mail.key, hide = false))
    }

    @Test fun labelOverride_blankOrOriginal_removesIt() {
        val set = setLabelOverride(emptyMap(), mail.key, " Post ", original = "Mail")
        assertEquals(mapOf(mail.key.flatten() to "Post"), set)
        assertEquals(emptyMap<String, String>(), setLabelOverride(set, mail.key, "", original = "Mail"))
        assertEquals(emptyMap<String, String>(), setLabelOverride(set, mail.key, "Mail", original = "Mail"))
    }
}
