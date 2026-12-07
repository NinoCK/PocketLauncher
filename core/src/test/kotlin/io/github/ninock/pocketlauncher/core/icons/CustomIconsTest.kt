package io.github.ninock.pocketlauncher.core.icons

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CustomIconsTest {
    private val chrome = IconRef("com.example.pack", "chrome")
    private val mail = AppKey("com.example.mail", "com.example.mail.Main", 0)
    private val music = AppKey("com.example.music", "com.example.music.Main", 0)

    @Test fun refs_roundTrip_andBadValuesReadAsNone() {
        assertEquals("com.example.pack/chrome", chrome.encode())
        assertEquals(chrome, IconRef.parse(chrome.encode()))
        listOf(null, "", "chrome", "/chrome", "com.example.pack/", "com.example.pack/../x", "com example/chrome", "a/b/c")
            .forEach { assertNull("$it", IconRef.parse(it)) }
    }

    @Test fun anApps_customIcon_isSetAndReset_perApp() {
        val set = setCustomIcon(emptyMap(), mail, chrome)
        assertEquals(chrome, customIconFor(set, mail))
        assertNull(customIconFor(set, music))
        assertNull(customIconFor(set, mail.copy(userSerial = 10)))
        assertEquals(emptyMap<String, String>(), setCustomIcon(set, mail, null))
        assertNull("an unreadable value is no icon", customIconFor(mapOf(mail.flatten() to "nonsense"), mail))
    }

    @Test fun changes_nameThePackagesToDrawAgain() {
        val before = mapOf(mail.flatten() to chrome.encode(), music.flatten() to "com.example.pack/music")
        assertEquals(emptySet<String>(), customIconChanges(before, before))
        val after = setCustomIcon(setCustomIcon(before, mail, IconRef("com.example.pack", "mail")), music, null)
        assertEquals(setOf("com.example.mail", "com.example.music"), customIconChanges(before, after))
        val added = setCustomIcon(before, AppKey("com.example.new", "com.example.new.Main", 0), chrome)
        assertEquals(setOf("com.example.new"), customIconChanges(before, added))
    }

    @Test fun theAppsUsingAPack_areFound() {
        val icons = mapOf(
            mail.flatten() to chrome.encode(),
            music.flatten() to "com.example.other/music",
            "broken" to chrome.encode(),
        )
        assertEquals(setOf("com.example.mail"), packagesUsingPack(icons, "com.example.pack"))
        assertEquals(emptySet<String>(), packagesUsingPack(icons, "com.example.none"))
    }

    @Test fun foldersAndShortcuts_keepTheirOwnIcon_inTheirExtras() {
        val layout = layout(
            item("folder", ItemKind.FOLDER, extras = mapOf("other.key" to "kept")),
            item("shortcut", ItemKind.SHORTCUT),
            item("app", ItemKind.APP),
            item("widget", ItemKind.WIDGET),
        )
        val withIcons = setItemCustomIcon(setItemCustomIcon(layout, "folder", chrome), "shortcut", chrome)
        assertEquals(chrome, customIconOf(withIcons.item("folder")!!))
        assertEquals(chrome, customIconOf(withIcons.item("shortcut")!!))
        assertEquals("another feature's key is kept", "kept", withIcons.item("folder")!!.extras["other.key"])
        assertEquals(chrome.encode(), withIcons.item("folder")!!.extras[CUSTOM_ICON_EXTRA])

        val reset = setItemCustomIcon(withIcons, "folder", null)
        assertNull(customIconOf(reset.item("folder")!!))
        assertEquals(mapOf("other.key" to "kept"), reset.item("folder")!!.extras)
    }

    @Test fun appsAndWidgets_haveNoIconOfTheirOwn_andNothingChangesInVain() {
        val layout = layout(item("app", ItemKind.APP), item("widget", ItemKind.WIDGET), item("folder", ItemKind.FOLDER))
        assertSame(layout, setItemCustomIcon(layout, "app", chrome))
        assertSame(layout, setItemCustomIcon(layout, "widget", chrome))
        assertSame(layout, setItemCustomIcon(layout, "missing", chrome))
        assertSame("no icon to reset", layout, setItemCustomIcon(layout, "folder", null))
        val set = setItemCustomIcon(layout, "folder", chrome)
        assertSame("already that icon", set, setItemCustomIcon(set, "folder", chrome))
        // An app's extras never give it an icon: its custom icon is the app's, in the settings.
        assertNull(customIconOf(item("app", ItemKind.APP, extras = mapOf(CUSTOM_ICON_EXTRA to chrome.encode()))))
    }

    @Test fun anUnreadableValue_readsAsNone_andCanStillBeReset() {
        val layout = layout(item("folder", ItemKind.FOLDER, extras = mapOf(CUSTOM_ICON_EXTRA to "nonsense")))
        assertNull(customIconOf(layout.item("folder")!!))
        assertEquals(emptyMap<String, String>(), setItemCustomIcon(layout, "folder", null).item("folder")!!.extras)
    }

    private fun item(id: String, kind: ItemKind, extras: Map<String, String> = emptyMap()) = LayoutItem(
        id = id,
        kind = kind,
        container = Container.Page("p1"),
        target = if (kind == ItemKind.SHORTCUT) ItemTarget.shortcut("com.example.mail", "compose", 0) else ItemTarget.NONE,
        extras = extras,
    )

    private fun layout(vararg items: LayoutItem) = Layout(listOf(Page("p1", 0)), items.toList())

    @Test fun refs_areCheckedPartByPart_andAnythingPastTheFirstSlashIsTheDrawable() {
        assertEquals(IconRef("a", "b"), IconRef.parse("a/b"))
        assertNull("a pack with a slash in the drawer part", IconRef.parse("a/b/c"))
        assertNull("a pack name with a space", IconRef.parse("a b/c"))
        assertNull("a pack name starting with a dot", IconRef.parse(".a/c"))
        assertNull("a drawable with a space", IconRef.parse("a/b c"))
        assertNull("a drawable of only a slash", IconRef.parse("a//"))
        assertNull("a slash alone", IconRef.parse("/"))
        assertEquals("dots belong to drawable names", IconRef("com.a", "x.y"), IconRef.parse("com.a/x.y"))
    }

    @Test fun refs_ofTheLongestNames_areKept_andOneLongerIsNot() {
        val pack = "a".repeat(255)
        val drawable = "d".repeat(255)
        assertEquals(IconRef(pack, drawable), IconRef.parse("$pack/$drawable"))
        assertNull(IconRef.parse("${pack}a/$drawable"))
        assertNull(IconRef.parse("$pack/${drawable}d"))
    }

    @Test fun changes_ignoreKeysThatAreNotApps_andNamePackagesOnce() {
        val twoActivities = mapOf(mail.flatten() to chrome.encode(), mail.copy(activityName = "com.example.mail.Other").flatten() to chrome.encode())
        assertEquals(setOf("com.example.mail"), customIconChanges(emptyMap(), twoActivities))
        // A key that is no app's can't name a package, so nothing is drawn again for it.
        assertEquals(emptySet<String>(), customIconChanges(emptyMap(), mapOf("broken" to chrome.encode())))
        assertEquals(emptySet<String>(), customIconChanges(mapOf("broken" to chrome.encode()), emptyMap()))
        assertEquals(emptySet<String>(), customIconChanges(emptyMap(), emptyMap()))
    }

    @Test fun changes_includeAnIconChangedToAnUnreadableValue_andOneRemoved() {
        val before = mapOf(mail.flatten() to chrome.encode())
        assertEquals(setOf("com.example.mail"), customIconChanges(before, mapOf(mail.flatten() to "nonsense")))
        assertEquals(setOf("com.example.mail"), customIconChanges(before, emptyMap()))
    }

    @Test fun theAppsUsingAPack_skipUnreadableValues_andCountEachPackageOnce() {
        val other = mail.copy(activityName = "com.example.mail.Other")
        val icons = mapOf(
            mail.flatten() to chrome.encode(),
            other.flatten() to chrome.encode(),
            music.flatten() to "nonsense",
        )
        assertEquals(setOf("com.example.mail"), packagesUsingPack(icons, "com.example.pack"))
        assertEquals(emptySet<String>(), packagesUsingPack(emptyMap(), "com.example.pack"))
        assertEquals(emptySet<String>(), packagesUsingPack(mapOf(music.flatten() to "nonsense"), "nonsense"))
    }

    @Test fun anAppsIcon_inTheWorkProfile_isItsOwn() {
        val work = mail.copy(userSerial = 10)
        val icons = setCustomIcon(setCustomIcon(emptyMap(), mail, chrome), work, IconRef("com.example.pack", "work"))
        assertEquals(chrome, customIconFor(icons, mail))
        assertEquals(IconRef("com.example.pack", "work"), customIconFor(icons, work))
        assertEquals(chrome, customIconFor(setCustomIcon(icons, work, null), mail))
        assertEquals(emptyMap<String, String>(), setCustomIcon(emptyMap(), mail, null))
    }

    @Test fun onlyFoldersAndShortcuts_haveAnIconOfTheirOwn() {
        assertEquals(
            setOf(ItemKind.FOLDER, ItemKind.SHORTCUT),
            ItemKind.entries.filter { hasOwnCustomIcon(it) }.toSet(),
        )
    }

    @Test fun settingAFolderIcon_changesOnlyThatItem() {
        val layout = layout(item("one", ItemKind.FOLDER), item("two", ItemKind.FOLDER))
        val out = setItemCustomIcon(layout, "two", chrome)
        assertEquals(layout.item("one"), out.item("one"))
        assertEquals(chrome, customIconOf(out.item("two")!!))
        // Another icon replaces the first one.
        val replaced = setItemCustomIcon(out, "two", IconRef("com.example.pack", "other"))
        assertEquals(IconRef("com.example.pack", "other"), customIconOf(replaced.item("two")!!))
    }
}
