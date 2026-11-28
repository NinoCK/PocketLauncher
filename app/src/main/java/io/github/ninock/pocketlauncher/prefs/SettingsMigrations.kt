package io.github.ninock.pocketlauncher.prefs

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.ninock.pocketlauncher.core.icons.ThemedIconMode

/**
 * Settings an older version stored under another key or type, moved before anything reads the store: DataStore runs
 * these once, in the same transaction as its first read.
 */
object SettingsMigrations {
    /** Every migration the settings store runs. */
    val all: List<DataMigration<Preferences>> get() = listOf(ThemedIconsChoice)

    /**
     * 1.0.0's themed icons were on or off (`themed_icons`); they are now a choice (spec §5.6). On becomes Apps that
     * support it, which draws exactly what on did; off stays off. A choice already stored wins, and the old key goes.
     */
    object ThemedIconsChoice : DataMigration<Preferences> {
        private val legacy = booleanPreferencesKey("themed_icons")
        private val choice = stringPreferencesKey(Prefs.ThemedIcons.key)

        override suspend fun shouldMigrate(currentData: Preferences): Boolean = legacy in currentData

        override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
            if (choice !in this) this[choice] = (if (this[legacy] == true) ThemedIconMode.SUPPORTED else ThemedIconMode.OFF).name
            remove(legacy)
        }.toPreferences()

        override suspend fun cleanUp() = Unit
    }
}
