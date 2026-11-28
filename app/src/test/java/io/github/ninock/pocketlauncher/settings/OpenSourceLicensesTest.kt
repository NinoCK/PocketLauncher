package io.github.ninock.pocketlauncher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    @Test fun listedLibraries_haveNamesAndPermissiveLicenses() {
        val names = OpenSourceLibraries.map { it.name }
        assertEquals(names.size, names.toSet().size)
        OpenSourceLibraries.forEach { assertTrue(it.name, it.modules.isNotEmpty() && it.modules.all { m -> ':' in m }) }
        // MIT is the app's own; everything it ships is Apache-2.0 (spec: permissive licenses only).
        assertTrue(OpenSourceLibraries.all { it.license == License.APACHE_2_0 })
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

    private fun String.normalized() = replace("\r\n", "\n").trimEnd()
}
