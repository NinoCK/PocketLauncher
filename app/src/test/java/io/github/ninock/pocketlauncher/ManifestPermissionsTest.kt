package io.github.ninock.pocketlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The launcher's permissions, pinned (batch I). The first release had no network access; the owner then chose the
 * search bar's weather, so INTERNET is now declared, and it must stay the only network permission: no network state,
 * no Wi-Fi, nothing else added unnoticed. Cleartext traffic is off, and the weather's only hosts are Open-Meteo's
 * (core's OpenMeteoTest).
 *
 * Both manifests are checked: `src/main`'s, and the release build's merged manifest, which is what ships, with every
 * library's own permissions merged in (I fix wave). Gradle builds the merged one before the unit tests and passes its
 * path as the `pocketlauncher.mergedManifest` system property (app/build.gradle.kts).
 */
class ManifestPermissionsTest {
    private val source: Element by lazy { parse(File("src/main/AndroidManifest.xml")) }

    private val merged: Element by lazy {
        val path = System.getProperty(MERGED_PROPERTY)
        assertNotNull("run through Gradle: it passes the merged manifest's path as $MERGED_PROPERTY", path)
        val file = File(path!!)
        assertTrue("the merged release manifest exists at $file", file.isFile)
        parse(file)
    }

    private val declared = setOf(
        "android.permission.PACKAGE_USAGE_STATS",
        "android.permission.REQUEST_DELETE_PACKAGES",
        "android.permission.EXPAND_STATUS_BAR",
        "android.permission.READ_CALENDAR",
        "com.pocketnews.permission.READ_FEED",
        "com.pocketnews.debug.permission.READ_FEED",
        "android.permission.INTERNET",
        "android.permission.ACCESS_COARSE_LOCATION",
        // L15: the hidden apps' lock (the system's prompt), and the private space (only as the default home app).
        "android.permission.USE_BIOMETRIC",
        "android.permission.ACCESS_HIDDEN_PROFILES",
        // Never granted on install (signature|privileged): only over adb, by the owner.
        "android.permission.WRITE_SECURE_SETTINGS",
    )

    @Test fun exactlyTheseAreDeclared() {
        assertEquals(declared, permissionsOf(source))
    }

    @Test fun merged_addsOnlyAndroidXsOwnReceiverPermission() {
        // androidx.core declares one signature-level permission of the app's own, for its dynamic receivers; nothing
        // any other library brings in may reach the shipped manifest.
        val own = "${merged.getAttribute("package")}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        assertEquals(declared + own, permissionsOf(merged))
        val defined = merged.elements("permission").associate { it.getAttributeNS(ANDROID, "name") to it.getAttributeNS(ANDROID, "protectionLevel") }
        assertEquals(mapOf(own to "signature"), defined)
    }

    @Test fun internet_isTheOnlyNetworkPermission() {
        for (manifest in listOf(source, merged)) {
            val permissions = permissionsOf(manifest)
            assertTrue("android.permission.INTERNET" in permissions)
            val network = permissions.filter { name ->
                listOf("NETWORK", "WIFI", "INTERNET", "BLUETOOTH", "NEARBY").any { it in name.uppercase() }
            }
            assertEquals(listOf("android.permission.INTERNET"), network)
        }
    }

    @Test fun approximateLocationOnly_andNoPackageQueries() {
        for (manifest in listOf(source, merged)) {
            val permissions = permissionsOf(manifest)
            assertTrue("android.permission.ACCESS_FINE_LOCATION" !in permissions)
            assertTrue("android.permission.ACCESS_BACKGROUND_LOCATION" !in permissions)
            assertTrue("android.permission.QUERY_ALL_PACKAGES" !in permissions)
        }
    }

    @Test fun cleartextTraffic_isOff() {
        for (manifest in listOf(source, merged)) {
            val application = manifest.elements("application").single()
            assertEquals("false", application.getAttributeNS(ANDROID, "usesCleartextTraffic"))
        }
    }

    /**
     * L5: the launcher-state provider is exported with no permission (PocketSearch is signed with another key; the
     * provider checks its caller's package and certificate itself), and the shortcut trampoline is not exported.
     */
    @Test fun launcherState_providerExported_trampolineNot() {
        for (manifest in listOf(source, merged)) {
            val provider = manifest.named("provider", "LauncherStateProvider")
            assertEquals("true", provider.getAttributeNS(ANDROID, "exported"))
            assertEquals("", provider.getAttributeNS(ANDROID, "permission"))
            assertEquals("", provider.getAttributeNS(ANDROID, "grantUriPermissions"))
            assertEquals("false", manifest.named("activity", "ShortcutTrampolineActivity").getAttributeNS(ANDROID, "exported"))
        }
        assertEquals("\${applicationId}.launcherstate", source.named("provider", "LauncherStateProvider").getAttributeNS(ANDROID, "authorities"))
        assertEquals(
            "${merged.getAttribute("package")}.launcherstate",
            merged.named("provider", "LauncherStateProvider").getAttributeNS(ANDROID, "authorities"),
        )
    }

    /** The one [tag] whose class name ends with [simpleName]. */
    private fun Element.named(tag: String, simpleName: String): Element =
        elements(tag).single { it.getAttributeNS(ANDROID, "name").endsWith(".$simpleName") }

    /** Every permission [manifest] asks for, the API 23+ only form included. */
    private fun permissionsOf(manifest: Element): Set<String> =
        (manifest.elements("uses-permission") + manifest.elements("uses-permission-sdk-23"))
            .map { it.getAttributeNS(ANDROID, "name") }
            .toSet()

    private fun Element.elements(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun parse(file: File): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file).documentElement

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val MERGED_PROPERTY = "pocketlauncher.mergedManifest"
    }
}
