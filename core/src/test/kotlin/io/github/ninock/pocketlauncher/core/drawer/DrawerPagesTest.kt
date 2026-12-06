package io.github.ninock.pocketlauncher.core.drawer

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerPagesTest {
    private val order = java.text.Collator.getInstance(java.util.Locale.ENGLISH).apply { strength = java.text.Collator.PRIMARY }

    private fun app(label: String, work: Boolean = false) =
        AppEntry(AppKey("p.${label.lowercase()}", "Main", if (work) 10 else 0), label, if (work) ProfileKind.WORK else ProfileKind.PERSONAL, false)

    private val camera = app("Camera")
    private val chrome = app("Chrome")
    private val gmail = app("Gmail")
    private val maps = app("Maps")
    private val zoom = app("Zoom")
    private val slack = app("Slack", work = true)
    private val workGmail = app("Gmail", work = true)

    private fun model(work: Boolean = true) =
        drawerModel(listOf(camera, chrome, gmail, maps, zoom) + if (work) listOf(slack, workGmail) else emptyList(), work, false, order)

    private fun pages(
        groups: DrawerGroups = DrawerGroups(),
        sort: DrawerSort = DrawerSort.ALPHABETICAL,
        ranks: AppRanks = AppRanks(),
        model: DrawerModel = model(),
    ) = drawerPages(model, groups, sort, ranks, order, unnamedFolder = "Folder")

    private fun DrawerPage.labels() = items.map { it.label }

    @Test fun noGroups_sameAsBefore() {
        val pages = pages()
        assertEquals(listOf("Camera", "Chrome", "Gmail", "Maps", "Zoom"), pages.all.labels())
        assertEquals(model().allSections, pages.all.sections)
        assertEquals(listOf("Gmail", "Slack"), pages.work!!.labels())
        assertEquals(model().workSections, pages.work!!.sections)
        assertNull(pages(model = model(work = false)).work)
    }

    @Test fun folder_takesItsPlaceByName_itsAppsOutOfAll() {
        val groups = DrawerGroups(folders = listOf(DrawerFolder("f", "Google", listOf(maps.key, chrome.key, gmail.key))))
        val all = pages(groups).all
        assertEquals(listOf("Camera", "Google", "Zoom"), all.labels())
        val folder = all.items[1] as DrawerItem.Folder
        assertEquals(listOf("Chrome", "Gmail", "Maps"), folder.apps.map { it.label })
        assertEquals(listOf(Section("C", 0), Section("G", 1), Section("Z", 2)), all.sections)
    }

    @Test fun folder_beforeAnAppOfTheSameName_unnamedShowsFolder() {
        val groups = DrawerGroups(folders = listOf(DrawerFolder("a", "maps", listOf(camera.key)), DrawerFolder("b", " ", listOf(zoom.key))))
        val labels = pages(groups).all.labels()
        assertEquals(listOf("Chrome", "Folder", "Gmail", "maps", "Maps"), labels)
    }

    @Test fun folder_onlyInstalledVisiblePersonalApps_noneLeftHidesIt() {
        // Gone (not in the model: hidden or uninstalled) and work apps never show in a folder.
        val groups = DrawerGroups(
            folders = listOf(
                DrawerFolder("f", "Mixed", listOf(AppKey("p.gone", "Main", 0), slack.key, camera.key)),
                DrawerFolder("g", "Gone", listOf(AppKey("p.gone2", "Main", 0))),
            ),
        )
        val all = pages(groups).all
        assertEquals(listOf("Chrome", "Gmail", "Maps", "Mixed", "Zoom"), all.labels())
        assertEquals(listOf(camera), (all.items[3] as DrawerItem.Folder).apps)
        assertTrue(all.items.none { it.key == DRAWER_FOLDER_KEY_PREFIX + "g" })
    }

    @Test fun mostUsed_rankFirst_tiesStayAToZ_noSections() {
        val ranks = AppRanks(launches = mapOf(zoom.key to 5, maps.key to 2, slack.key to 1))
        val pages = pages(sort = DrawerSort.MOST_USED, ranks = ranks)
        assertEquals(listOf("Zoom", "Maps", "Camera", "Chrome", "Gmail"), pages.all.labels())
        assertEquals(emptyList<Section>(), pages.all.sections)
        assertEquals(listOf("Slack", "Gmail"), pages.work!!.labels())
        assertEquals(emptyList<Section>(), pages.work!!.sections)
    }

    @Test fun mostUsed_folderSitsWhereItsBestAppWould() {
        val groups = DrawerGroups(folders = listOf(DrawerFolder("f", "Google", listOf(chrome.key, maps.key))))
        val ranks = AppRanks(launches = mapOf(zoom.key to 5, maps.key to 3, chrome.key to 4, camera.key to 1))
        val all = pages(groups, DrawerSort.MOST_USED, ranks).all
        assertEquals(listOf("Zoom", "Google", "Camera", "Gmail"), all.labels())
        assertEquals(listOf("Chrome", "Maps"), (all.items[1] as DrawerItem.Folder).apps.map { it.label })
    }

    @Test fun recentlyInstalled_newestFirst_unknownLast() {
        val ranks = AppRanks(installedAt = mapOf(camera.key to 100L, gmail.key to 300L, maps.key to 200L))
        assertEquals(listOf("Gmail", "Maps", "Camera", "Chrome", "Zoom"), pages(sort = DrawerSort.RECENTLY_INSTALLED, ranks = ranks).all.labels())
        // A to Z ignores the ranks.
        assertEquals(listOf("Camera", "Chrome", "Gmail", "Maps", "Zoom"), pages(ranks = ranks).all.labels())
    }

    @Test fun customTab_personalAndWorkTogether_inTheSort_goneAndHiddenLeftOut() {
        val tab = CustomTab("t", "Mail", listOf(workGmail.key, zoom.key, AppKey("p.gone", "Main", 0), gmail.key))
        val page = pages(DrawerGroups(tabs = listOf(tab))).tabs.single()
        assertEquals("t", page.id)
        assertEquals("Mail", page.name)
        assertEquals(listOf(gmail, workGmail, zoom), page.page.items.map { (it as DrawerItem.App).entry })
        assertEquals(listOf(Section("G", 0), Section("Z", 2)), page.page.sections)
        val used = pages(DrawerGroups(tabs = listOf(tab)), DrawerSort.MOST_USED, AppRanks(launches = mapOf(zoom.key to 1))).tabs.single()
        assertEquals(listOf(zoom, gmail, workGmail), used.page.items.map { (it as DrawerItem.App).entry })
    }

    @Test fun customTab_aFolderedAppStillShowsInATab() {
        val groups = DrawerGroups(
            tabs = listOf(CustomTab("t", "Maps", listOf(maps.key))),
            folders = listOf(DrawerFolder("f", "Google", listOf(maps.key))),
        )
        assertEquals(listOf("Maps"), pages(groups).tabs.single().page.labels())
    }

    @Test fun sortedApps_stableForTies() {
        val apps = listOf(camera, chrome, gmail)
        assertEquals(apps, sortedApps(apps, DrawerSort.MOST_USED, AppRanks()))
        assertEquals(listOf(gmail, camera, chrome), sortedApps(apps, DrawerSort.MOST_USED, AppRanks(launches = mapOf(gmail.key to 1))))
        assertTrue(DrawerSort.ALPHABETICAL.hasSections)
        assertTrue(!DrawerSort.MOST_USED.hasSections && !DrawerSort.RECENTLY_INSTALLED.hasSections)
    }

    @Test fun sectionsOf_firstIndexOfEachLetter() {
        assertEquals(listOf(Section("A", 0), Section("B", 2), Section("#", 3)), sectionsOf(listOf("ant", "Apple", "bee", "7-Zip")))
    }
}
