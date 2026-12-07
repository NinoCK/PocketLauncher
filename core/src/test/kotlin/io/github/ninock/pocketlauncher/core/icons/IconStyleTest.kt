package io.github.ninock.pocketlauncher.core.icons

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class IconStyleTest {
    private val base = IconStyle(
        shape = IconShape.SYSTEM,
        themed = ThemedIconMode.OFF,
        sizePx = 168,
        densityDpi = 440,
        night = false,
        plateColor = 0xFFE4E1E9.toInt(),
        themedBackground = 0xFFE0E0FF.toInt(),
        themedForeground = 0xFF000C8F.toInt(),
    )

    @Test fun signature_isStable_andAFileName() {
        assertEquals(base.signature, base.copy().signature)
        assertTrue(base.signature, base.signature.matches(Regex("[a-z0-9_]+")))
        assertTrue(base.signature.startsWith(IconStyle.FORMAT + "_"))
    }

    @Test fun signature_changesWithEverythingThePixelsDependOn() {
        val variants = listOf(
            base.copy(shape = IconShape.CIRCLE),
            base.copy(shape = IconShape.COOKIE_9),
            base.copy(themed = ThemedIconMode.SUPPORTED),
            base.copy(themed = ThemedIconMode.ALL),
            base.copy(sizePx = 200),
            base.copy(densityDpi = 480),
            base.copy(night = true),
            base.copy(plateColor = 0xFF34343A.toInt()),
        )
        val signatures = (variants + base).map { it.signature }
        assertEquals("every variant has its own folder", signatures.size, signatures.toSet().size)
        IconShape.entries.map { base.copy(shape = it).signature }.let { assertEquals(it.size, it.toSet().size) }
    }

    @Test fun anIconPack_getsFoldersOfItsOwn_perVersion_andWithoutOneNothingChanges() {
        val pack = IconPackStamp("com.example.pack", 3, 1_700_000_000_000)
        val packed = base.copy(pack = pack)
        assertTrue(packed.signature, packed.signature.matches(Regex("[a-z0-9_]+")))
        assertTrue("the style without a pack keeps its folder", packed.signature.startsWith(base.signature))
        val variants = listOf(
            base,
            packed,
            packed.copy(styleUnthemed = true),
            base.copy(pack = pack.copy(versionCode = 4)),
            base.copy(pack = pack.copy(lastUpdateTime = 1_700_000_000_001)),
            base.copy(pack = pack.copy(packageName = "com.example.other")),
        )
        assertEquals(variants.size, variants.map { it.signature }.toSet().size)
        // Styling the apps a pack doesn't draw means nothing without a pack.
        assertEquals(base.signature, base.copy(styleUnthemed = true).signature)
    }

    @Test fun theDevicesMask_isPartOfTheSystemShapesSignature_only() {
        // A system icon-shape overlay changes the mask: the System folder must change with it.
        val squircleMask = base.copy(maskFingerprint = 0x1234)
        val circleMask = base.copy(maskFingerprint = 0x5678)
        assertNotEquals(squircleMask.signature, circleMask.signature)
        assertEquals(squircleMask.signature, squircleMask.copy().signature)
        // Every other shape is drawn without the device's mask.
        assertEquals(squircleMask.copy(shape = IconShape.CIRCLE).signature, circleMask.copy(shape = IconShape.CIRCLE).signature)
    }

    @Test fun pathFingerprints_followTheShape_notFloatNoise() {
        val square = floatArrayOf(0f, 0f, 0f, 0.25f, 64f, 0f, 0.5f, 64f, 64f, 0.75f, 0f, 64f, 1f, 0f, 0f)
        val noisy = square.map { it + 0.0004f }.toFloatArray()
        val other = square.copyOf().also { it[4] = 60f }
        assertEquals(pathFingerprint(square), pathFingerprint(noisy))
        assertNotEquals(pathFingerprint(square), pathFingerprint(other))
        assertNotEquals(pathFingerprint(square), pathFingerprint(FloatArray(0)))
    }

    @Test fun themedColours_countOnlyWhileThemedIconsAreOn() {
        val otherTint = base.copy(themedBackground = 0xFF3040B1.toInt(), themedForeground = 0xFFE0E0FF.toInt())
        assertEquals(base.signature, otherTint.signature)
        for (mode in listOf(ThemedIconMode.SUPPORTED, ThemedIconMode.ALL)) {
            assertNotEquals("$mode", base.copy(themed = mode).signature, otherTint.copy(themed = mode).signature)
        }
    }

    @Test fun appsThatSupportIt_keepTheFolderThemedIconsAlwaysHad() {
        // Before "All apps" the setting was on or off; its folders stay valid, so nothing renders again after updating.
        val supported = base.copy(themed = ThemedIconMode.SUPPORTED).signature
        assertEquals("v2_system_m00000000_s168_d440_l_pffe4e1e9_tffe0e0ffff000c8f", supported)
        assertEquals("v2_system_m00000000_s168_d440_l_pffe4e1e9", base.signature)
        assertEquals(supported + "_all", base.copy(themed = ThemedIconMode.ALL).signature)
    }

    @Test fun entryHeader_roundTrips_andRejectsAnythingElse() {
        val stamp = IconStamp("/data/app/~~x/com.example-1/base.apk", 1_732_000_000_000L)
        val bytes = ByteArrayOutputStream().also { IconEntryHeader.write(DataOutputStream(it), stamp, imageLength = 3) }.toByteArray()
        assertEquals(IconEntry(stamp, 3), IconEntryHeader.read(DataInputStream(ByteArrayInputStream(bytes + byteArrayOf(1, 2, 3)))))
        assertNull("truncated", IconEntryHeader.read(DataInputStream(ByteArrayInputStream(bytes.copyOf(bytes.size - 3)))))
        assertNull("not an entry", IconEntryHeader.read(DataInputStream(ByteArrayInputStream("\u0089PNG\r\n".toByteArray()))))
        assertNull("empty", IconEntryHeader.read(DataInputStream(ByteArrayInputStream(ByteArray(0)))))
    }

    @Test fun anEntryCutShort_isRejected_aWholeOneRead() {
        val stamp = IconStamp("/data/app/base.apk", 1L)
        val image = byteArrayOf(9, 8, 7, 6, 5)
        val out = ByteArrayOutputStream()
        DataOutputStream(out).let {
            IconEntryHeader.write(it, stamp, image.size)
            it.write(image)
        }
        val whole = out.toByteArray()
        DataInputStream(ByteArrayInputStream(whole)).let { input ->
            val entry = IconEntryHeader.read(input)!!
            assertArrayEquals(image, IconEntryHeader.readImage(input, entry))
        }
        // A power loss after the header and part of the image.
        DataInputStream(ByteArrayInputStream(whole.copyOf(whole.size - 2))).let { input ->
            val entry = IconEntryHeader.read(input)!!
            assertNull(IconEntryHeader.readImage(input, entry))
        }
    }

    @Test fun stamp_changesWhenTheAppIsUpdated() {
        val installed = IconStamp("/data/app/~~a/com.example-1/base.apk", 100L)
        assertNotEquals(installed, installed.copy(apkPath = "/data/app/~~b/com.example-2/base.apk"))
        assertNotEquals(installed, installed.copy(lastUpdateTime = 200L))
    }

    @Test fun entryNames_areSafe_unique_andBounded() {
        val a = iconEntryName("com.example.MainActivity", 0)
        assertTrue(a, a.matches(Regex("[A-Za-z0-9._@-]+\\.icon")))
        assertNotEquals(a, iconEntryName("com.example.MainActivity", 10))
        // Characters a file name can't hold are replaced, and the checksum keeps the two apart.
        assertNotEquals(iconEntryName("a.Main\$Inner", 0), iconEntryName("a.Main_Inner", 0))
        assertTrue(iconEntryName("x".repeat(400), 0).length < 140)
        assertTrue(iconEntryName("../../evil", 0).none { it == '/' || it == '\\' })
    }

    @Test fun pruning_keepsTheCurrentAndThePreviousFolder() {
        val folders = mapOf("v1_a" to 10L, "v1_b" to 30L, "v1_c" to 20L, "v0_old" to 5L)
        assertEquals(listOf("v0_old", "v1_c"), iconFoldersToPrune(folders, current = "v1_a"))
        assertEquals(listOf("v0_old", "v1_a"), iconFoldersToPrune(folders, current = "v1_b"))
        assertEquals(emptyList<String>(), iconFoldersToPrune(mapOf("v1_a" to 1L), current = "v1_a"))
        // A first run: nothing on disk yet.
        assertEquals(emptyList<String>(), iconFoldersToPrune(emptyMap(), current = "v1_a"))
        // The current folder isn't on disk yet: the newest other one is the previous style.
        assertEquals(listOf("v1_a"), iconFoldersToPrune(mapOf("v1_a" to 1L, "v1_b" to 2L), current = "v1_c"))
    }

    @Test fun opaqueBounds_findTheVisiblePart() {
        val w = 6
        val pixels = IntArray(w * 4)
        // Two opaque pixels at (1, 1) and (4, 2), a nearly transparent one at (5, 3).
        pixels[1 * w + 1] = 0xFF000000.toInt()
        pixels[2 * w + 4] = 0x80FFFFFF.toInt()
        pixels[3 * w + 5] = 0x05FFFFFF
        assertArrayEquals(intArrayOf(1, 1, 5, 3), opaqueBounds(pixels, w, 4)!!)
        assertNull(opaqueBounds(IntArray(w * 4), w, 4))
    }

    @Test fun aNonSquareLegacyDrawable_keepsItsAspect() {
        assertArrayEquals(intArrayOf(0, 0, 100, 100), legacyBounds(48, 48, 100))
        // No intrinsic size (a colour, say): the whole square.
        assertArrayEquals(intArrayOf(0, 0, 100, 100), legacyBounds(-1, -1, 100))
        // Twice as wide as tall: full width, half height, centred.
        assertArrayEquals(intArrayOf(0, 25, 100, 75), legacyBounds(96, 48, 100))
        assertArrayEquals(intArrayOf(25, 0, 75, 100), legacyBounds(48, 96, 100))
    }

    @Test fun legacyContent_isScaledToTheFraction_andCentred() {
        // A full-bleed square icon: its longer side becomes 70 % of the plate.
        assertArrayEquals(floatArrayOf(15f, 15f, 85f, 85f), legacyContentRect(0, 0, 100, 100, 100, 0.7f)!!, 0.001f)
        // A wide icon with transparent margins: only the visible part counts, centred.
        val wide = legacyContentRect(10, 30, 90, 70, 100, 0.7f)!!
        assertEquals(70f, wide[2] - wide[0], 0.001f)
        assertEquals(35f, wide[3] - wide[1], 0.001f)
        assertEquals(50f, (wide[0] + wide[2]) / 2f, 0.001f)
        assertEquals(50f, (wide[1] + wide[3]) / 2f, 0.001f)
        assertNull("nothing visible", legacyContentRect(0, 0, 0, 0, 100, 0.7f))
    }
}
