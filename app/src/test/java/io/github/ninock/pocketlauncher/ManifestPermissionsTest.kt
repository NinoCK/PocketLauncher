package io.github.ninock.pocketlauncher

import org.junit.Assert.assertEquals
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
 */
class ManifestPermissionsTest {
    private val manifest: Element by lazy {
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml")).documentElement
    }

    private val permissions: Set<String> by lazy {
        val nodes = manifest.getElementsByTagName("uses-permission")
        (0 until nodes.length).map { (nodes.item(it) as Element).getAttributeNS(ANDROID, "name") }.toSet()
    }

    @Test fun exactlyTheseAreDeclared() {
        assertEquals(
            setOf(
                "android.permission.PACKAGE_USAGE_STATS",
                "android.permission.REQUEST_DELETE_PACKAGES",
                "android.permission.EXPAND_STATUS_BAR",
                "android.permission.READ_CALENDAR",
                "com.pocketnews.permission.READ_FEED",
                "com.pocketnews.debug.permission.READ_FEED",
                "android.permission.INTERNET",
                "android.permission.ACCESS_COARSE_LOCATION",
            ),
            permissions,
        )
    }

    @Test fun internet_isTheOnlyNetworkPermission() {
        assertTrue("android.permission.INTERNET" in permissions)
        val network = permissions.filter { name ->
            listOf("NETWORK", "WIFI", "INTERNET", "BLUETOOTH", "NEARBY").any { it in name.uppercase() }
        }
        assertEquals(listOf("android.permission.INTERNET"), network)
    }

    @Test fun approximateLocationOnly_andNoPackageQueries() {
        assertTrue("android.permission.ACCESS_FINE_LOCATION" !in permissions)
        assertTrue("android.permission.ACCESS_BACKGROUND_LOCATION" !in permissions)
        assertTrue("android.permission.QUERY_ALL_PACKAGES" !in permissions)
    }

    @Test fun cleartextTraffic_isOff() {
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("false", application.getAttributeNS(ANDROID, "usesCleartextTraffic"))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
