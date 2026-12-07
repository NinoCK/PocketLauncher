package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.ninock.pocketlauncher.core.icons.ThemedIconMode
import io.github.ninock.pocketlauncher.core.look.AccentColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 1.0.0's on/off themed icons become the choice (H1): on is Apps that support it, off is off, and the old key goes. */
class SettingsMigrationsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val legacy = booleanPreferencesKey("themed_icons")
    private val choice = stringPreferencesKey(Prefs.ThemedIcons.key)
    private val migration = SettingsMigrations.ThemedIconsChoice

    @Test fun onBecomesAppsThatSupportIt_offStaysOff_andTheOldKeyGoes() = runBlocking {
        val on = migration.migrate(preferencesOf(legacy to true))
        assertEquals(ThemedIconMode.SUPPORTED.name, on[choice])
        assertFalse(legacy in on)
        assertEquals(ThemedIconMode.OFF.name, migration.migrate(preferencesOf(legacy to false))[choice])
    }

    @Test fun aChoiceAlreadyStored_wins_andAStoreWithoutTheOldKey_isLeftAlone() = runBlocking {
        val both = migration.migrate(preferencesOf(legacy to true, choice to ThemedIconMode.ALL.name))
        assertEquals(ThemedIconMode.ALL.name, both[choice])
        assertFalse(legacy in both)
        assertFalse(migration.shouldMigrate(preferencesOf(choice to ThemedIconMode.ALL.name)))
        assertTrue(migration.shouldMigrate(preferencesOf(legacy to false)))
    }

    @Test fun theStore_readsAnOldOn_asAppsThatSupportIt() = runBlocking {
        val file = File(tmp.root, "settings.preferences_pb")
        // 1.0.0 wrote the switch; its store is closed before the new one opens the same file.
        val old = CoroutineScope(Dispatchers.IO + SupervisorJob())
        PreferenceDataStoreFactory.create(scope = old) { file }.edit { it[legacy] = true }
        old.coroutineContext[Job]!!.cancelAndJoin()
        val store = SettingsStore(PreferenceDataStoreFactory.create(migrations = SettingsMigrations.all) { file })
        assertEquals(ThemedIconMode.SUPPORTED, store.flow(Prefs.ThemedIcons).first())
        assertFalse("the old key is gone", "themed_icons" in store.readAll())
    }

    @Test fun aFreshStore_hasThemedIconsOff() = runBlocking {
        val store = SettingsStore(PreferenceDataStoreFactory.create(migrations = SettingsMigrations.all) { tmp.newFile("fresh.preferences_pb") })
        assertEquals(ThemedIconMode.OFF, store.flow(Prefs.ThemedIcons).first())
        assertTrue(store.set(Prefs.ThemedIcons, ThemedIconMode.ALL))
        assertEquals(ThemedIconMode.ALL, store.flow(Prefs.ThemedIcons).first())
    }

    private val dynamicColor = booleanPreferencesKey("dynamic_color")
    private val accent = stringPreferencesKey(Prefs.AccentColor.key)

    @Test fun wallpaperColoursOff_becomeTheBrandColour_andOnStaysTheDefault() = runBlocking {
        val off = SettingsMigrations.AccentChoice.migrate(preferencesOf(dynamicColor to false))
        assertEquals(AccentColor.INDIGO.name, off[accent])
        assertFalse(dynamicColor in off)
        val on = SettingsMigrations.AccentChoice.migrate(preferencesOf(dynamicColor to true))
        assertFalse(accent in on)
        assertFalse(dynamicColor in on)
        assertEquals(AccentColor.WALLPAPER, Prefs.AccentColor.parse(on[accent]))
    }

    @Test fun anAccentAlreadyChosen_winsOverTheOldSwitch() = runBlocking {
        val both = SettingsMigrations.AccentChoice.migrate(preferencesOf(dynamicColor to false, accent to AccentColor.PINK.name))
        assertEquals(AccentColor.PINK.name, both[accent])
        assertFalse(SettingsMigrations.AccentChoice.shouldMigrate(preferencesOf(accent to AccentColor.PINK.name)))
        assertTrue(SettingsMigrations.AccentChoice.shouldMigrate(preferencesOf(dynamicColor to true)))
    }

    @Test fun theStore_readsAnOldOff_asTheBrandColour() = runBlocking {
        val file = File(tmp.root, "accent.preferences_pb")
        val old = CoroutineScope(Dispatchers.IO + SupervisorJob())
        PreferenceDataStoreFactory.create(scope = old) { file }.edit { it[dynamicColor] = false }
        old.coroutineContext[Job]!!.cancelAndJoin()
        val store = SettingsStore(PreferenceDataStoreFactory.create(migrations = SettingsMigrations.all) { file })
        assertEquals(AccentColor.INDIGO, store.flow(Prefs.AccentColor).first())
        assertFalse("the old key is gone", "dynamic_color" in store.readAll())
    }
}
