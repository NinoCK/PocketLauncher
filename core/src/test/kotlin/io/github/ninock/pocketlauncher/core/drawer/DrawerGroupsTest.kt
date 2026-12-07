package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DrawerGroupsTest {
    private fun key(pkg: String, serial: Long = 0) = AppKey("p.$pkg", "p.$pkg.Main", serial)

    private val mail = key("mail")
    private val maps = key("maps")
    private val notes = key("notes")
    private val workMail = key("mail", 10)

    private val groups = DrawerGroups(
        tabs = listOf(CustomTab("t1", "Work stuff", listOf(mail, workMail)), CustomTab("t2", "Games", emptyList())),
        folders = listOf(DrawerFolder("f1", "Google", listOf(mail, maps))),
    )

    @Test fun roundTrips() {
        assertEquals(groups, DrawerGroups.decode(groups.encode()))
        assertEquals(DrawerGroups.EMPTY, DrawerGroups.decode(DrawerGroups.EMPTY.encode()))
    }

    @Test fun nothingOrGarbageStored_isEmpty() {
        assertEquals(DrawerGroups.EMPTY, DrawerGroups.decode(null))
        assertEquals(DrawerGroups.EMPTY, DrawerGroups.decode(""))
        assertEquals(DrawerGroups.EMPTY, DrawerGroups.decode("{not json"))
        assertEquals(DrawerGroups.EMPTY, DrawerGroups.decode("[1, 2]"))
    }

    @Test fun decode_keepsTheRules() {
        val stored = """
            {"tabs":[
                {"id":"t1","name":"A","apps":["p.mail/p.mail.Main#0","nonsense","p.mail/p.mail.Main#0"]},
                {"id":"","name":"No id","apps":[]},
                {"id":"t1","name":"Again","apps":[]},
                {"id":"t2","name":null,"apps":[],"colour":"red"}
            ],
            "folders":[
                {"id":"f1","name":"One","apps":["p.mail/p.mail.Main#0"]},
                {"id":"f2","name":"Two","apps":["p.mail/p.mail.Main#0","p.maps/p.maps.Main#0"]},
                {"id":"f3","name":"Empty","apps":["p.mail/p.mail.Main#0"]}
            ],
            "future":true}
        """.trimIndent()
        val decoded = DrawerGroups.decode(stored)
        assertEquals(listOf(CustomTab("t1", "A", listOf(mail)), CustomTab("t2", "", emptyList())), decoded.tabs)
        // An app in several folders stays in the first; a folder with nothing left goes.
        assertEquals(listOf(DrawerFolder("f1", "One", listOf(mail)), DrawerFolder("f2", "Two", listOf(maps))), decoded.folders)
    }

    @Test fun names_oneLineTrimmedAndCapped() {
        assertEquals("Games fun", cleanName("  Games\nfun \t"))
        assertEquals("x".repeat(MAX_GROUP_NAME), cleanName("x".repeat(MAX_GROUP_NAME + 5)))
        // An emoji is one character, never cut in half.
        val emoji = "😀".repeat(MAX_GROUP_NAME + 1)
        assertEquals("😀".repeat(MAX_GROUP_NAME), cleanName(emoji))
        assertEquals("Fun", DrawerGroups().withTab(CustomTab("t", " Fun\n", listOf(mail, mail))).tabs.single().name)
        assertEquals(listOf(mail), DrawerGroups().withTab(CustomTab("t", "Fun", listOf(mail, mail))).tabs.single().apps)
    }

    @Test fun tabs_savedInPlaceOrAdded_deletedAndMoved() {
        val renamed = groups.withTab(CustomTab("t1", "Office", listOf(notes)))
        assertEquals(listOf("t1", "t2"), renamed.tabs.map { it.id })
        assertEquals(CustomTab("t1", "Office", listOf(notes)), renamed.tab("t1"))
        assertEquals(listOf("t1", "t2", "t3"), groups.withTab(CustomTab("t3", "New", emptyList())).tabs.map { it.id })
        assertEquals(listOf("t2"), groups.withoutTab("t1").tabs.map { it.id })
        assertEquals(listOf("t2", "t1"), groups.movedTab("t1", 1).tabs.map { it.id })
        assertEquals(listOf("t2", "t1"), groups.movedTab("t2", -5).tabs.map { it.id })
        assertSame(groups, groups.movedTab("t1", -1))
        assertSame(groups, groups.movedTab("missing", 1))
    }

    @Test fun folders_anAppIsInOneFolderAtMost() {
        val moved = groups.withNewFolder("f2", "Tools", mail)
        assertEquals(DrawerFolder("f1", "Google", listOf(maps)), moved.folder("f1"))
        assertEquals(DrawerFolder("f2", "Tools", listOf(mail)), moved.folder("f2"))
        val back = moved.addedToFolder(mail, "f1")
        assertEquals(listOf(maps, mail), back.folder("f1")!!.apps)
        // f2 had only mail: it went with it.
        assertNull(back.folder("f2"))
        assertSame(groups, groups.addedToFolder(notes, "missing"))
        assertSame(groups, groups.addedToFolder(mail, "f1"))
        assertEquals("f1", groups.folderOf(maps)?.id)
        assertNull(groups.folderOf(notes))
    }

    @Test fun folders_theLastAppOutRemovesTheFolder() {
        val one = groups.removedFromFolder(mail)
        assertEquals(listOf(maps), one.folder("f1")!!.apps)
        assertEquals(emptyList<DrawerFolder>(), one.removedFromFolder(maps).folders)
    }

    @Test fun folders_renamedRemovedAndRestored() {
        assertEquals("Mine", groups.renamedFolder("f1", "  Mine ").folder("f1")!!.name)
        val folder = groups.folder("f1")!!
        val without = groups.withNewFolder("f0", "First", notes).withoutFolder("f1")
        assertEquals(listOf("f0"), without.folders.map { it.id })
        assertEquals(listOf("f1", "f0"), without.restoredFolder(folder, 0).folders.map { it.id })
        // An app that went into another folder meanwhile stays there.
        val meanwhile = without.addedToFolder(mail, "f0")
        assertEquals(listOf(maps), meanwhile.restoredFolder(folder, 1).folder("f1")!!.apps)
        val nothingLeft = meanwhile.addedToFolder(maps, "f0")
        assertSame(nothingLeft, nothingLeft.restoredFolder(folder, 0))
        assertSame(groups, groups.restoredFolder(folder, 0))
    }

    @Test fun uninstalled_leavesTabsAndFolders_emptyFoldersGo() {
        val gone = groups.withoutPackage("p.mail", 0)
        assertEquals(listOf(workMail), gone.tab("t1")!!.apps)
        assertEquals(listOf(maps), gone.folder("f1")!!.apps)
        assertEquals(emptyList<DrawerFolder>(), gone.withoutPackage("p.maps", 0).folders)
        // The tab stays, even empty.
        assertEquals(listOf("t1", "t2"), gone.withoutPackage("p.mail", 10).tabs.map { it.id })
        assertSame(groups, groups.withoutPackage("p.other", 0))
    }
}
