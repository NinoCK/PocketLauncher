package io.github.ninock.pocketlauncher.core.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants

class IconPackTest {
    @Test fun components_areRead_asPacksWriteThem() {
        val chrome = PackComponent("com.android.chrome", "com.google.android.apps.chrome.Main")
        assertEquals(chrome, parseComponent("ComponentInfo{com.android.chrome/com.google.android.apps.chrome.Main}"))
        assertEquals(chrome, parseComponent("  ComponentInfo{ com.android.chrome / com.google.android.apps.chrome.Main }  "))
        assertEquals("a missing closing brace", chrome, parseComponent("ComponentInfo{com.android.chrome/com.google.android.apps.chrome.Main"))
        assertEquals("no ComponentInfo{ at all", chrome, parseComponent("com.android.chrome/com.google.android.apps.chrome.Main"))
        assertEquals("another case", chrome, parseComponent("componentinfo{com.android.chrome/com.google.android.apps.chrome.Main}"))
        assertEquals(
            "a class relative to its package",
            PackComponent("com.example.notes", "com.example.notes.ui.Main"),
            parseComponent("ComponentInfo{com.example.notes/.ui.Main}"),
        )
        assertEquals("an inner class", "a.b/a.b.Outer\$Inner", parseComponent("ComponentInfo{a.b/a.b.Outer\$Inner}")?.flatten())
    }

    @Test fun components_thatCantBeRead_areNull() {
        listOf(
            null,
            "",
            ":BROWSER",
            "ComponentInfo{}",
            "ComponentInfo{com.example}",
            "ComponentInfo{/com.example.Main}",
            "ComponentInfo{com.example/}",
            "ComponentInfo{com.example/.}",
            "ComponentInfo{com example/com.example.Main}",
            "ComponentInfo{com.example/com.example.Main/Other}",
            "ComponentInfo{com..example/com.example.Main}",
        ).forEach { assertNull("$it", parseComponent(it)) }
    }

    @Test fun drawableAndPackageNames_areChecked() {
        assertTrue(isDrawableName("chrome_alt_2"))
        assertTrue(isDrawableName("Calendar.1"))
        assertFalse(isDrawableName(null))
        assertFalse(isDrawableName(""))
        assertFalse(isDrawableName("../escape"))
        assertFalse(isDrawableName("bad name"))
        assertFalse(isDrawableName("x".repeat(256)))
        assertTrue(isPackageName("com.example.pack"))
        assertFalse(isPackageName("com.example/pack"))
        assertFalse(isPackageName(".com"))
    }

    @Test fun anAppfilter_mapsActivitiesToTheirDrawables() {
        val index = read("appfilter.xml")
        assertEquals("chrome", index.drawableFor("com.android.chrome", "com.google.android.apps.chrome.Main"))
        assertEquals("firefox", index.drawableFor("org.mozilla.firefox", "org.mozilla.fenix.HomeActivity"))
        assertEquals("firefox", index.drawableFor("org.mozilla.firefox", "org.mozilla.firefox.App"))
        assertEquals("notes", index.drawableFor("com.example.notes", "com.example.notes.MainActivity"))
        assertEquals("music", index.drawableFor("com.example.music", "com.example.music.Player"))
        assertEquals("phone", index.drawableFor("com.google.android.dialer", "com.google.android.dialer.extensions.GoogleDialtactsActivity"))
        assertEquals("contacts", index.drawableFor("com.google.android.dialer", "com.android.contacts.activities.PeopleActivity"))
        assertNull("not in the pack", index.drawableFor("com.example.other", "com.example.other.Main"))
        // Unreadable entries were skipped, and Chrome's alternative is no second activity: 7 activities are drawn.
        assertEquals(7, index.size)
    }

    @Test fun theFirstEntryForAnActivity_wins() {
        val index = read("appfilter.xml")
        assertEquals("chrome", index.drawableFor("com.android.chrome", "com.google.android.apps.chrome.Main"))
        // The alternative is still offered in the picker.
        assertTrue("chrome_alt" in index.drawables)
    }

    @Test fun aRenamedActivity_keepsItsPackagesIcon_onlyWhenThePackageHasOne() {
        val index = read("appfilter.xml")
        // Every Firefox activity the pack draws is "firefox": a new launcher activity gets it too.
        assertEquals("firefox", index.drawableFor("org.mozilla.firefox", "org.mozilla.fenix.NewHome"))
        // Chrome's alternative entry is for the same activity, so its package is still unambiguous.
        assertEquals("chrome", index.drawableFor("com.android.chrome", "org.chromium.chrome.browser.Renamed"))
        // The dialer package draws two activities differently: another one of its activities is never guessed.
        assertNull(index.drawableFor("com.google.android.dialer", "com.google.android.dialer.Other"))
    }

    @Test fun drawables_areListedOnce_inFileOrder() {
        val index = read("appfilter.xml")
        assertEquals(listOf("chrome", "chrome_alt", "firefox", "notes", "music", "phone", "contacts"), index.drawables)
    }

    @Test fun thePacksStyling_isRead_andChosenPerActivity() {
        val index = read("appfilter.xml")
        assertTrue(index.stylesUnthemed)
        val style = index.styleFor("com.example.other", "com.example.other.Main")!!
        assertTrue(style.back in setOf("iconback_a", "iconback_b", "iconback_c"))
        assertEquals("iconmask", style.mask)
        assertEquals("iconupon", style.upon)
        assertEquals(0.75f, style.scale)
        // The same activity always gets the same plate…
        assertEquals(style, index.styleFor("com.example.other", "com.example.other.Main"))
        // …and different apps are spread over the plates.
        val plates = (1..40).mapNotNull { index.styleFor("com.example.app$it", "com.example.app$it.Main")?.back }.toSet()
        assertEquals(setOf("iconback_a", "iconback_b", "iconback_c"), plates)
    }

    @Test fun aPackWithoutStyling_stylesNothing() {
        val index = AppFilterReader().apply {
            element("item", attributes("component" to "ComponentInfo{a.b/a.b.Main}", "drawable" to "ab"))
        }.build()
        assertFalse(index.stylesUnthemed)
        assertNull(index.styleFor("c.d", "c.d.Main"))
        assertFalse(IconPackIndex.EMPTY.stylesUnthemed)
        assertNull(IconPackIndex.EMPTY.drawableFor("a.b", "a.b.Main"))
    }

    @Test fun theScale_isHeldToARange_andTheFirstReadableOneCounts() {
        fun scaleOf(vararg factors: String?): Float? = AppFilterReader().apply {
            element("iconback", attributes("img1" to "plate"))
            factors.forEach { element("scale", attributes("factor" to it)) }
        }.build().styleFor("a.b", "a.b.Main")?.scale
        assertEquals(0.8f, scaleOf("0.8", "0.5"))
        assertEquals(0.5f, scaleOf("big", "0.5"))
        assertEquals(AppFilterReader.MIN_SCALE, scaleOf("0.01"))
        assertEquals(AppFilterReader.MAX_SCALE, scaleOf("1.5"))
        assertEquals("none: the app's icon keeps its size", 1f, scaleOf())
        assertEquals("not a number", 1f, scaleOf("NaN"))
        assertEquals("negative", 1f, scaleOf("-0.5"))
        // A scale of 1 alone changes nothing, so it styles nothing.
        assertFalse(AppFilterReader().apply { element("scale", attributes("factor" to "1.0")) }.build().stylesUnthemed)
    }

    @Test fun platesWithGaps_inTheirNumbers_areAllRead() {
        val index = AppFilterReader().apply { element("iconback", attributes("img1" to "a", "img3" to "c", "img4" to "../bad")) }.build()
        val backs = (1..40).mapNotNull { index.styleFor("p$it.x", "p$it.x.Main")?.back }.toSet()
        assertEquals(setOf("a", "c"), backs)
    }

    @Test fun suggestions_areTheAppsOwnIcon_thenItsPackagesOthers() {
        val index = read("appfilter.xml")
        assertEquals(
            listOf("contacts", "phone"),
            index.suggestionsFor("com.google.android.dialer", "com.android.contacts.activities.PeopleActivity"),
        )
        assertEquals(listOf("contacts", "phone"), index.suggestionsFor("com.google.android.dialer", null))
        assertEquals(emptyList<String>(), index.suggestionsFor("com.example.other", "com.example.other.Main"))
    }

    @Test fun aDrawableList_isReadOnce_inOrder_skippingWhatCantBeADrawable() {
        val reader = DrawableListReader()
        stream("drawable.xml", reader::element)
        assertEquals(listOf("chrome", "chrome_alt", "firefox", "google_chrome_beta", "phone", "contacts"), reader.build())
    }

    @Test fun theNumberOfEntries_isBounded() {
        val reader = AppFilterReader()
        repeat(AppFilterReader.MAX_ENTRIES + 10) {
            reader.element("item", attributes("component" to "ComponentInfo{p$it.x/p$it.x.Main}", "drawable" to "d$it"))
        }
        assertEquals(AppFilterReader.MAX_ENTRIES, reader.build().size)
    }

    @Test fun pickerIcons_putTheSuggestionsFirst_withoutAQuery() {
        val all = listOf("calendar", "chrome", "chrome_alt", "clock", "firefox")
        assertEquals(listOf("chrome_alt", "chrome", "calendar", "clock", "firefox"), pickerIcons(all, listOf("chrome_alt", "chrome", "gone"), " "))
        assertEquals(all, pickerIcons(all, emptyList(), ""))
    }

    @Test fun pickerIcons_matchEveryWord_bestPlacedFirst() {
        val all = listOf("google_chrome", "chrome_beta", "pixel_camera", "chrome", "camera_chrome_like", "firefox")
        assertEquals(listOf("chrome_beta", "chrome", "google_chrome", "camera_chrome_like"), pickerIcons(all, listOf("firefox"), "Chrome"))
        assertEquals(listOf("camera_chrome_like"), pickerIcons(all, emptyList(), "camera chrome"))
        assertEquals("underscores are spaces", listOf("google_chrome"), pickerIcons(all, emptyList(), "google_chr"))
        assertEquals(emptyList<String>(), pickerIcons(all, emptyList(), "safari"))
    }

    @Test fun drawableLabels_areWords() {
        assertEquals("google chrome 2", drawableLabel("google_chrome_2"))
        assertEquals("a b", drawableLabel("__a__b."))
    }

    @Test fun packStamps_haveAToken_perVersion() {
        val pack = IconPackStamp("com.example.pack", 12, 1_700_000_000_000)
        assertTrue(pack.token.matches(Regex("[0-9a-f]{8}")))
        assertEquals(pack.token, pack.copy().token)
        assertNotEquals(pack.token, pack.copy(versionCode = 13).token)
        assertNotEquals(pack.token, pack.copy(lastUpdateTime = 1_700_000_000_001).token)
        assertNotEquals(pack.token, pack.copy(packageName = "com.example.other").token)
    }

    @Test fun customIconStamps_followThePacksVersion_andTheDrawable() {
        val pack = IconPackStamp("com.example.pack", 12, 1_700_000_000_000)
        val stamp = customIconStamp(pack, "chrome")
        assertEquals(stamp, customIconStamp(pack.copy(), "chrome"))
        assertNotEquals(stamp, customIconStamp(pack, "chrome_alt"))
        assertNotEquals(stamp, customIconStamp(pack.copy(versionCode = 13), "chrome"))
        assertNotEquals(stamp, customIconStamp(pack.copy(lastUpdateTime = 1), "chrome"))
    }

    /** [name] from the test resources, streamed into an [AppFilterReader] as the app streams a pack's file. */
    private fun read(name: String): IconPackIndex = AppFilterReader().also { stream(name, it::element) }.build()

    /** Streams [name]'s start tags into [element], one at a time, as a pull parser does on the phone. */
    private fun stream(name: String, element: (String, (String) -> String?) -> Unit) {
        val input = requireNotNull(javaClass.getResourceAsStream("/iconpacks/$name")) { "no test resource $name" }
        input.use {
            val reader = XMLInputFactory.newFactory().createXMLStreamReader(it)
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) element(reader.localName) { attribute -> reader.getAttributeValue(null, attribute) }
            }
            reader.close()
        }
    }

    private fun attributes(vararg pairs: Pair<String, String?>): (String) -> String? = pairs.toMap()::get
}
