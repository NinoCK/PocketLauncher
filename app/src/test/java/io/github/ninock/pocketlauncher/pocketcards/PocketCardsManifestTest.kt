package io.github.ninock.pocketlauncher.pocketcards

import io.github.ninock.pocketlauncher.core.pocketcards.PocketCardsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The Pocket cards in the manifests (L13): the launcher can see the apps that offer cards (a `<queries>` intent with
 * the contract's action, no package list and no new permission), and the debug build's sample provider never ships:
 * the release build's merged manifest (passed by Gradle as `pocketlauncher.mergedManifest`) offers no cards itself.
 */
class PocketCardsManifestTest {
    private val source: Element by lazy { parse(File("src/main/AndroidManifest.xml")) }

    private val merged: Element by lazy {
        val path = System.getProperty("pocketlauncher.mergedManifest")
        assertNotNull("run through Gradle: it passes the merged release manifest's path", path)
        parse(File(path!!))
    }

    @Test fun theLauncher_queriesTheContractsAction() {
        for (manifest in listOf(source, merged)) {
            val actions = manifest.elements("queries").flatMap { it.elements("intent") }.flatMap { it.elements("action") }.map { it.android("name") }
            assertTrue(PocketCardsContract.ACTION_POCKET_CARDS in actions)
        }
    }

    @Test fun release_offersNoCardsItself() {
        val providers = merged.elements("provider")
        val offering = providers.filter { provider ->
            provider.elements("action").any { it.android("name") == PocketCardsContract.ACTION_POCKET_CARDS } ||
                provider.android("authorities").endsWith(PocketCardsContract.AUTHORITY_SUFFIX)
        }
        assertEquals(emptyList<String>(), offering.map { it.android("name") })
        assertTrue(merged.elements("receiver").none { it.android("name").endsWith("SampleCardsReceiver") })
    }

    private fun Element.android(attribute: String): String = getAttributeNS(ANDROID, attribute)

    private fun Element.elements(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun parse(file: File): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file).documentElement

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
