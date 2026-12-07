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

    @Test fun anExistingFoldersId_addsToThatFolder_andKeepsItsName() {
        val out = groups.withNewFolder("f1", "Renamed?", notes)
        assertEquals(DrawerFolder("f1", "Google", listOf(mail, maps, notes)), out.folder("f1"))
        assertEquals(1, out.folders.size)
        // An app of another folder moves over, and that folder goes when it is left empty.
        val two = groups.withNewFolder("f2", "Tools", notes)
        val moved = two.withNewFolder("f1", "ignored", notes)
        assertNull(moved.folder("f2"))
        assertEquals(listOf(mail, maps, notes), moved.folder("f1")!!.apps)
        // Naming it again with an app it holds already changes nothing.
        assertSame(groups, groups.withNewFolder("f1", "ignored", mail))
    }

    @Test fun aNewFolder_isCleanedAndAddedLast_theAppLeavingItsOldFolder() {
        val out = groups.withNewFolder("f2", "  Two\nlines  ", maps)
        assertEquals(listOf("f1", "f2"), out.folders.map { it.id })
        assertEquals("Two lines", out.folder("f2")!!.name)
        assertEquals(listOf(mail), out.folder("f1")!!.apps)
    }

    @Test fun renaming_changesOnlyThatFolder_andIgnoresAnUnknownId() {
        val two = groups.withNewFolder("f2", "Tools", notes)
        val renamed = two.renamedFolder("f2", " Utilities ")
        assertEquals("Google", renamed.folder("f1")!!.name)
        assertEquals("Utilities", renamed.folder("f2")!!.name)
        assertEquals(two, two.renamedFolder("missing", "x"))
        assertEquals("a blank name is kept blank: the drawer shows it as Folder", "", two.renamedFolder("f2", "  ").folder("f2")!!.name)
    }

    @Test fun decode_aFolderNeedsAnIdOfItsOwn_aTabsIdDoesNotCount() {
        val stored = """
            {"tabs":[{"id":"x","name":"Tab","apps":[]}],
             "folders":[
                {"id":"","name":"No id","apps":["p.mail/p.mail.Main#0"]},
                {"id":"  ","name":"Blank id","apps":["p.mail/p.mail.Main#0"]},
                {"id":"x","name":"Same id as a tab","apps":["p.mail/p.mail.Main#0"]},
                {"id":"x","name":"Repeated","apps":["p.maps/p.maps.Main#0"]},
                {"id":"y","name":"Kept","apps":["p.maps/p.maps.Main#0"]}]}
        """.trimIndent()
        val decoded = DrawerGroups.decode(stored)
        assertEquals(listOf("x"), decoded.tabs.map { it.id })
        assertEquals(listOf(DrawerFolder("x", "Same id as a tab", listOf(mail)), DrawerFolder("y", "Kept", listOf(maps))), decoded.folders)
    }

    @Test fun decode_aRepeatedFolderId_doesNotTakeItsAppsFromLaterFolders() {
        val stored = """{"folders":[
            {"id":"a","name":"A","apps":["p.mail/p.mail.Main#0"]},
            {"id":"a","name":"Again","apps":["p.maps/p.maps.Main#0"]},
            {"id":"b","name":"B","apps":["p.maps/p.maps.Main#0"]}]}"""
        assertEquals(listOf(DrawerFolder("a", "A", listOf(mail)), DrawerFolder("b", "B", listOf(maps))), DrawerGroups.decode(stored).folders)
    }

    @Test fun decode_cleansNamesAsTypedAndKeepsTheTabsAppsOfAnyProfile() {
        val stored = """{"tabs":[{"id":"t","name":"  Long\nname ${"x".repeat(60)}","apps":["p.mail/p.mail.Main#10","p.mail/p.mail.Main#0"]}],
            "folders":[{"id":"f","name":"\t","apps":["p.mail/p.mail.Main#0"]}]}"""
        val decoded = DrawerGroups.decode(stored)
        assertEquals(MAX_GROUP_NAME, decoded.tabs.single().name.length)
        assertEquals("Long name " + "x".repeat(MAX_GROUP_NAME - "Long name ".length), decoded.tabs.single().name)
        assertEquals(listOf(workMail, mail), decoded.tabs.single().apps)
        assertEquals("", decoded.folders.single().name)
    }

    @Test fun decode_aTypeThatIsntTheStoredShape_isEmpty() {
        for (raw in listOf("   ", "7", "\"groups\"", "null", """{"tabs":"none"}""", """{"tabs":[1]}""", """{"folders":{"id":"f"}}""")) {
            assertEquals(raw, DrawerGroups.EMPTY, DrawerGroups.decode(raw))
        }
        assertEquals("unknown keys alone are fine", DrawerGroups.EMPTY, DrawerGroups.decode("""{"future":[1,2]}"""))
    }

    @Test fun codec_roundTripsNamesWithQuotesBackslashesAndUnicode_andKeysWithAwkwardActivityNames() {
        val awkward = DrawerGroups(
            tabs = listOf(CustomTab("t\"1", "Say \"hi\" \\ \u00e9\u03a9\uD83D\uDE00", listOf(AppKey("p.a", "p.a.Main\$Inner", 0)))),
            folders = listOf(DrawerFolder("f/1", "100% mine", listOf(AppKey("p.b", "p.b.Main", 10)))),
        )
        assertEquals(awkward, DrawerGroups.decode(awkward.encode()))
    }

    @Test fun uninstalling_aPackageOnlyInATab_orOnlyInAFolder_isStillFound() {
        val onlyTab = DrawerGroups(tabs = listOf(CustomTab("t", "T", listOf(notes, mail))))
        assertEquals(listOf(mail), onlyTab.withoutPackage("p.notes", 0).tab("t")!!.apps)
        val onlyFolder = DrawerGroups(folders = listOf(DrawerFolder("f", "F", listOf(notes, mail))))
        assertEquals(listOf(mail), onlyFolder.withoutPackage("p.notes", 0).folder("f")!!.apps)
        assertSame(onlyFolder, onlyFolder.withoutPackage("p.notes", 10))
        assertSame(DrawerGroups.EMPTY, DrawerGroups.EMPTY.withoutPackage("p.notes", 0))
    }

    @Test fun uninstalling_takesEveryActivityOfThePackageInThatProfileOnly() {
        val two = AppKey("p.mail", "p.mail.Other", 0)
        val g = DrawerGroups(tabs = listOf(CustomTab("t", "T", listOf(mail, two, workMail))), folders = listOf(DrawerFolder("f", "F", listOf(mail, two))))
        val gone = g.withoutPackage("p.mail", 0)
        assertEquals(listOf(workMail), gone.tab("t")!!.apps)
        assertEquals(emptyList<DrawerFolder>(), gone.folders)
    }

    @Test fun restoring_aFolderPastTheEnd_orBeforeTheStart_goesToTheNearestEnd() {
        val a = DrawerFolder("a", "A", listOf(notes))
        val b = DrawerFolder("b", "B", listOf(maps))
        val base = DrawerGroups(folders = listOf(a))
        assertEquals(listOf("a", "b"), base.restoredFolder(b, 99).folders.map { it.id })
        assertEquals(listOf("b", "a"), base.restoredFolder(b, -4).folders.map { it.id })
        assertEquals(listOf(b), DrawerGroups().restoredFolder(b, 3).folders)
    }

    @Test fun movingATab_byZero_orByAWholeListsLength_stopsAtTheEnds() {
        val three = DrawerGroups(tabs = listOf(CustomTab("a", "A", emptyList()), CustomTab("b", "B", emptyList()), CustomTab("c", "C", emptyList())))
        assertSame(three, three.movedTab("b", 0))
        assertEquals(listOf("b", "c", "a"), three.movedTab("a", 100).tabs.map { it.id })
        assertEquals(listOf("c", "a", "b"), three.movedTab("c", -100).tabs.map { it.id })
        assertSame("already last", three, three.movedTab("c", 1))
        assertEquals(listOf("a", "c", "b"), three.movedTab("b", 1).tabs.map { it.id })
    }

    @Test fun savingATab_withAnIdThatExists_keepsItsPlaceAmongTheOthers() {
        val saved = groups.withTab(CustomTab("t2", "Play", listOf(notes, notes)))
        assertEquals(listOf("t1", "t2"), saved.tabs.map { it.id })
        assertEquals(CustomTab("t2", "Play", listOf(notes)), saved.tab("t2"))
        assertEquals(groups.tab("t1"), saved.tab("t1"))
    }

    @Test fun cleanName_atTheLimit_andOneOver_andWithInnerSpacesKept() {
        assertEquals("x".repeat(MAX_GROUP_NAME), cleanName("x".repeat(MAX_GROUP_NAME)))
        assertEquals("x".repeat(MAX_GROUP_NAME - 1), cleanName("x".repeat(MAX_GROUP_NAME - 1) + " y"))
        assertEquals("a  b", cleanName("a  b"))
        assertEquals("", cleanName(""))
        assertEquals("", cleanName(" \n\t "))
        assertEquals("a b", cleanName("a\u0000b"))
    }
}
