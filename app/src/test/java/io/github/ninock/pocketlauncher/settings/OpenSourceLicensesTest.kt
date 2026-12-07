package io.github.ninock.pocketlauncher.settings

import io.github.ninock.pocketlauncher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class OpenSourceLicensesTest {
    /** Catalog libraries that never ship in the app: tests, debug tooling, the annotation processor, the BOM. */
    private val notShipped = setOf(
        "junit:junit",
        "androidx.test.ext:junit",
        "androidx.test:runner",
        "androidx.room:room-testing",
        "androidx.room:room-compiler",
        "androidx.compose:compose-bom",
        "androidx.compose.ui:ui-tooling",
        "androidx.compose.ui:ui-test-manifest",
        "androidx.compose.ui:ui-test-junit4",
        "org.jetbrains.kotlinx:kotlinx-coroutines-test",
    )

    @Test fun everyShippedCatalogLibrary_isListed() {
        val modules = catalogModules()
        assertTrue("the version catalog was read", modules.size > 20)
        val missing = modules.filter { it !in notShipped && !isListedLibrary(it) }
        assertTrue("add these to OpenSourceLibraries: $missing", missing.isEmpty())
    }

    @Test fun everyModuleOfTheReleaseBuild_isListed() {
        // The committed list of the release build's modules (see OpenSourceLibraries for how it is made).
        val modules = File("src/test/resources/release-runtime-modules.txt").readLines().map { it.trim() }.filter { ':' in it }
        assertTrue("the dependency list was read", modules.size > 100)
        // Platforms (BOMs) only pin versions; nothing of theirs ships.
        val missing = modules.filterNot { it.endsWith("-bom") }.filterNot(::isListedLibrary)
        assertTrue("add these to OpenSourceLibraries: $missing", missing.isEmpty())
    }

    @Test fun listedLibraries_haveNamesAndPermissiveLicenses() {
        val names = OpenSourceLibraries.map { english(it.name) }
        assertEquals(names.size, names.toSet().size)
        OpenSourceLibraries.forEach { assertTrue(english(it.name), it.modules.isNotEmpty() && it.modules.all { m -> ':' in m }) }
        // MIT is the app's own; everything it ships is Apache-2.0 or BSD (spec: permissive licenses only).
        assertTrue(OpenSourceLibraries.all { it.license == License.APACHE_2_0 || it.license == License.BSD_3_CLAUSE })
    }

    @Test fun aModuleUnderItsOwnLicense_isNotTakenForItsGroups() {
        assertEquals(License.BSD_3_CLAUSE, libraryOf("androidx.datastore:datastore-preferences-external-protobuf")?.license)
        assertEquals(License.APACHE_2_0, libraryOf("androidx.datastore:datastore-preferences")?.license)
        // A new module of a listed group is covered by the group.
        assertNotNull(libraryOf("androidx.core:core-something-new"))
        assertNotNull(libraryOf("org.jetbrains.kotlinx:kotlinx-datetime"))
    }

    @Test fun aModuleNobodyListed_isNotListed() {
        assertEquals(null, libraryOf("com.example:unlisted"))
        assertFalse(isListedLibrary("com.example:unlisted"))
        // A group is covered only by an entry for the whole group: a sibling of a single listed module is not.
        assertTrue(isListedLibrary("org.jspecify:jspecify"))
        assertFalse(isListedLibrary("org.jspecify:other"))
        assertFalse(isListedLibrary("no-colon-at-all"))
    }

    @Test fun bundledMitLicense_isTheRepositoryLicense() {
        val repository = File("../LICENSE").readText().normalized()
        val bundled = File("src/main/res/raw/license_mit.txt").readText().normalized()
        assertEquals(repository, bundled)
        assertTrue(bundled.startsWith("MIT License"))
    }

    @Test fun bundledApacheLicense_isTheFullText() {
        val text = File("src/main/res/raw/license_apache_2_0.txt").readText().normalized()
        assertTrue(text.trimStart().startsWith("Apache License"))
        assertTrue("Version 2.0, January 2004" in text)
        assertTrue("END OF TERMS AND CONDITIONS" in text)
    }

    @Test fun bundledBsdLicense_carriesItsCopyright() {
        val text = File("src/main/res/raw/license_bsd_3_clause.txt").readText().normalized()
        assertTrue(text.startsWith("Copyright 2008 Google Inc."))
        assertTrue("Redistributions in binary form must reproduce" in text)
    }

    @Test fun theSourceAddress_livesInOnePlace_andOpensOverHttps() {
        val shown = english(R.string.settings_source_code_url)
        assertEquals("https://$shown", sourceUrl(shown))
        assertEquals("https://github.com/x/y", sourceUrl("https://github.com/x/y"))
        assertTrue(shown.startsWith("github.com/"))
    }

    /** "group:name" of every entry in the version catalog's [libraries] table. */
    private fun catalogModules(): List<String> {
        val lines = File("../gradle/libs.versions.toml").readLines()
        val start = lines.indexOfFirst { it.trim() == "[libraries]" }
        val table = lines.drop(start + 1).takeWhile { !it.trim().startsWith("[") }
        val group = Regex("""group\s*=\s*"([^"]+)"""")
        val name = Regex("""name\s*=\s*"([^"]+)"""")
        val module = Regex("""module\s*=\s*"([^"]+)"""")
        return table.filter { '=' in it && !it.trim().startsWith("#") }.mapNotNull { line ->
            module.find(line)?.groupValues?.get(1)
                ?: group.find(line)?.let { g -> name.find(line)?.let { n -> "${g.groupValues[1]}:${n.groupValues[1]}" } }
        }
    }

    /** The English text of a string resource, read from `res/values/strings.xml` by the resource's field name. */
    private fun english(id: Int): String {
        val field = R.string::class.java.fields.first { it.getInt(null) == id }.name
        return requireNotNull(strings[field]) { "no string $field" }
    }

    private val strings: Map<String, String> by lazy {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values/strings.xml"))
        val nodes = document.getElementsByTagName("string")
        (0 until nodes.length).associate { i ->
            val node = nodes.item(i)
            node.attributes.getNamedItem("name").nodeValue to node.textContent
        }
    }

    private fun String.normalized() = replace("\r\n", "\n").trimEnd()
}
