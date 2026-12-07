package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.flowOf
import java.io.IOException
import io.github.ninock.pocketlauncher.core.gestures.GestureAction
import io.github.ninock.pocketlauncher.core.gestures.HomeGesture
import io.github.ninock.pocketlauncher.core.layout.AUTO
import io.github.ninock.pocketlauncher.core.look.AccentColor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store() = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") })

    @Test fun defaultsThenSet_andIntClamped() = runBlocking {
        val s = store()
        assertEquals(5, s.flow(Prefs.DrawerColumns).first())
        s.set(Prefs.DrawerColumns, 99); assertEquals(7, s.flow(Prefs.DrawerColumns).first())
        s.set(Prefs.HomeRoleAsked, true); assertTrue(s.flow(Prefs.HomeRoleAsked).first())
    }

    @Test fun gridSettings_defaultToAuto_andAutoSurvivesClamping() = runBlocking {
        val s = store()
        assertEquals(AUTO, s.flow(Prefs.HomeColumns).first())
        assertEquals(AUTO, s.flow(Prefs.HomeRows).first())
        assertEquals(AUTO, s.flow(Prefs.DockSlots).first())
        s.set(Prefs.HomeColumns, 6); assertEquals(6, s.flow(Prefs.HomeColumns).first())
        s.set(Prefs.HomeColumns, 42); assertEquals(8, s.flow(Prefs.HomeColumns).first())
        s.set(Prefs.HomeRows, 1); assertEquals(4, s.flow(Prefs.HomeRows).first())
        // I4: four columns at the least; a 3 stored by 1.0.0 reads (and stores) as 4.
        s.set(Prefs.HomeColumns, 3); assertEquals(4, s.flow(Prefs.HomeColumns).first())
        s.set(Prefs.HomeColumns, AUTO); assertEquals(AUTO, s.flow(Prefs.HomeColumns).first())
    }

    @Test fun homeLookDefaults() = runBlocking {
        val s = store()
        assertEquals(100, s.flow(Prefs.IconSizePercent).first())
        assertTrue(s.flow(Prefs.ShowLabels).first())
        assertTrue(s.flow(Prefs.SearchPillVisible).first())
        assertEquals(0, s.flow(Prefs.DefaultPage).first())
        s.set(Prefs.IconSizePercent, 500); assertEquals(130, s.flow(Prefs.IconSizePercent).first())
        s.set(Prefs.ShowLabels, false); assertFalse(s.flow(Prefs.ShowLabels).first())
    }

    @Test fun enumSettings_defaultThenSet_byName() = runBlocking {
        val s = store()
        assertEquals(ThemeMode.SYSTEM, s.flow(Prefs.ThemeMode).first())
        assertEquals(SearchProvider.POCKET_SEARCH, s.flow(Prefs.SearchProvider).first())
        assertEquals(AccentColor.WALLPAPER, s.flow(Prefs.AccentColor).first())
        s.set(Prefs.ThemeMode, ThemeMode.DARK); assertEquals(ThemeMode.DARK, s.flow(Prefs.ThemeMode).first())
        s.set(Prefs.SearchProvider, SearchProvider.BUILT_IN); assertEquals(SearchProvider.BUILT_IN, s.flow(Prefs.SearchProvider).first())
        s.set(Prefs.AccentColor, AccentColor.TEAL); assertEquals(AccentColor.TEAL, s.flow(Prefs.AccentColor).first())
    }

    @Test fun enumSetting_unknownName_readsAsDefault() {
        assertEquals(ThemeMode.SYSTEM, Prefs.ThemeMode.parse("SEPIA"))
        assertEquals(ThemeMode.SYSTEM, Prefs.ThemeMode.parse(null))
        assertEquals(ThemeMode.LIGHT, Prefs.ThemeMode.parse("LIGHT"))
        assertTrue(ThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(ThemeMode.LIGHT.isDark(systemDark = true))
        assertTrue(ThemeMode.DARK.isDark(systemDark = false))
    }

    @Test fun stringSetAndMapSettings_roundTrip_andUpdateInOneTransaction() = runBlocking {
        val s = store()
        assertEquals(emptySet<String>(), s.flow(Prefs.HiddenApps).first())
        assertTrue(s.set(Prefs.HiddenApps, setOf("a/b#0")))
        assertTrue(s.update(Prefs.HiddenApps) { it + "c/d#10" })
        assertEquals(setOf("a/b#0", "c/d#10"), s.flow(Prefs.HiddenApps).first())
        assertTrue(s.update(Prefs.AppLabels) { it + ("a/b#0" to "Mail\tbox\n") })
        // Control characters are dropped, so an entry always splits back into its key and label.
        assertEquals(mapOf("a/b#0" to "Mailbox"), s.flow(Prefs.AppLabels).first())
        assertEquals(mapOf("x" to "y=z"), Prefs.AppLabels.decode(Prefs.AppLabels.encode(mapOf("x" to "y=z"))))
        assertEquals(emptyMap<String, String>(), Prefs.AppLabels.decode(setOf("no separator")))
    }

    @Test fun failedWrite_returnsFalse_andNeverThrows() = runBlocking {
        val failing = object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("No space left on device")
        }
        val s = SettingsStore(failing)
        assertFalse(s.set(Prefs.ShowLabels, false))
        assertFalse(s.update(Prefs.HiddenApps) { it + "a/b#0" })
        assertFalse(s.update(Prefs.AppLabels) { it + ("a/b#0" to "x") })
    }

    @Test fun readAll_thenReplaceAll_putsEveryValueBack_andDropsWhatCameLater() = runBlocking {
        val s = store()
        s.set(Prefs.SearchProvider, SearchProvider.BUILT_IN)
        s.set(Prefs.HiddenApps, setOf("a/b#0"))
        s.set(Prefs.IconSizePercent, 90)
        s.set(Prefs.ShowLabels, false)
        val saved = s.readAll()
        assertEquals("BUILT_IN", saved["search_provider"])
        assertEquals(setOf("a/b#0"), saved["hidden_apps"])
        // What a test changes afterwards, including a key that wasn't stored before.
        s.set(Prefs.SearchProvider, SearchProvider.POCKET_SEARCH)
        s.set(Prefs.HiddenApps, emptySet())
        s.set(Prefs.DoubleTap, GestureAction.encode(GestureAction.LockScreen))
        assertTrue(s.replaceAll(saved))
        assertEquals(SearchProvider.BUILT_IN, s.flow(Prefs.SearchProvider).first())
        assertEquals(setOf("a/b#0"), s.flow(Prefs.HiddenApps).first())
        assertEquals(90, s.flow(Prefs.IconSizePercent).first())
        assertFalse(s.flow(Prefs.ShowLabels).first())
        assertEquals(Prefs.DoubleTap.default, s.flow(Prefs.DoubleTap).first())
        assertEquals(saved.keys, s.readAll().keys)
    }

    @Test fun replaceAll_keepsEveryStoredType_andRefusesAnUnknownOne() = runBlocking {
        val s = store()
        val all = mapOf<String, Any>(
            "b" to true, "i" to 3, "l" to 4_000_000_000L, "f" to 1.5f, "d" to 2.25, "s" to "x", "set" to setOf("p", "q"),
        )
        assertTrue(s.replaceAll(all + ("bytes" to byteArrayOf(1, 2))))
        val back = s.readAll()
        assertEquals(all, back - "bytes")
        assertTrue((back["bytes"] as ByteArray).contentEquals(byteArrayOf(1, 2)))
        assertFalse("a value of a type the store can't hold", s.replaceAll(mapOf("x" to listOf(1))))
        assertEquals("a refused replace changes nothing", all.keys + "bytes", s.readAll().keys)
    }

    @Test fun the16GestureSettings_readBackAsTheSameActions() = runBlocking {
        // 1.6 stored an enum's name under the same keys (as an EnumSetting writes it).
        val s = store()
        assertTrue(s.replaceAll(mapOf("swipe_down" to "SEARCH", "double_tap" to "LOCK_SCREEN")))
        assertEquals(GestureAction.Search, HomeGesture.SWIPE_DOWN.read(s.flow(Prefs.SwipeDown).first()))
        assertEquals(GestureAction.LockScreen, HomeGesture.DOUBLE_TAP.read(s.flow(Prefs.DoubleTap).first()))
        assertTrue(s.replaceAll(mapOf("swipe_down" to "NOTIFICATIONS", "double_tap" to "OFF")))
        assertEquals(GestureAction.Notifications, HomeGesture.SWIPE_DOWN.read(s.flow(Prefs.SwipeDown).first()))
        assertEquals(GestureAction.None, HomeGesture.DOUBLE_TAP.read(s.flow(Prefs.DoubleTap).first()))
        // Nothing stored: each gesture's default.
        assertTrue(s.replaceAll(emptyMap()))
        HomeGesture.entries.forEach { assertEquals(it.default, it.read(s.flow(Prefs.gesture(it)).first())) }
    }

    @Test fun everySettingKey_isUnique() {
        val keys = allSettings().map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun intSetting_clampsToItsRange_exceptItsAutoValue() {
        val withAuto = IntSetting("k", default = 5, range = 2..9, auto = 0)
        assertEquals("auto is outside the range, and kept", 0, withAuto.sanitize(0))
        assertEquals(9, withAuto.sanitize(10))
        assertEquals("a value below the range that isn't auto", 2, withAuto.sanitize(-1))
        assertEquals(2, withAuto.sanitize(2))
        assertEquals(9, withAuto.sanitize(9))
        assertEquals(5, withAuto.sanitize(5))
        val plain = IntSetting("k", default = 5, range = 2..9)
        assertEquals("without an auto value nothing is exempt", 2, plain.sanitize(0))
    }

    @Test fun updateOfAStringSetting_startsFromTheDefault_thenFromWhatIsStored() = runBlocking {
        val s = store()
        assertEquals("", s.flow(Prefs.WeatherPlace).first())
        assertTrue(s.update(Prefs.WeatherPlace) { assertEquals("the default when nothing is stored", "", it); "Athens" })
        assertTrue(s.update(Prefs.WeatherPlace) { assertEquals("Athens", it); it + "!" })
        assertEquals("Athens!", s.flow(Prefs.WeatherPlace).first())
    }

    @Test fun updateOfASetSetting_startsFromTheDefaultSet() = runBlocking {
        val s = store()
        assertTrue(s.update(Prefs.HiddenApps) { assertTrue("the default is the empty set", it.isEmpty()); setOf("a/b#0") })
        assertEquals(setOf("a/b#0"), s.flow(Prefs.HiddenApps).first())
    }

    @Test fun updateOfAStringSetting_returnsFalse_whenTheWriteFails() = runBlocking {
        val failing = object : DataStore<Preferences> {
            override val data = flowOf(emptyPreferences())
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("No space left on device")
        }
        assertFalse(SettingsStore(failing).update(Prefs.WeatherPlace) { "x" })
    }
}
