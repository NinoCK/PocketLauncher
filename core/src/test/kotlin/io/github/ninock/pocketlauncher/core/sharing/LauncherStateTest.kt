package io.github.ninock.pocketlauncher.core.sharing

import io.github.ninock.pocketlauncher.core.apps.AppKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherStateTest {
    private val mail = AppKey("com.mail", "com.mail.Main", 0)
    private val workMail = AppKey("com.mail", "com.mail.Main", 10)
    private val maps = AppKey("com.maps", "com.maps.Main", 0)

    private fun shortcut(
        app: AppKey,
        id: String,
        source: ShortcutSource = ShortcutSource.DYNAMIC,
        rank: Int = 0,
        activity: String? = app.activityName,
    ) = SharedShortcut(app.packageName, id, app.userSerial, activity, id, null, enabled = true, source = source, rank = rank)

    /** The names PocketSearch's copy and `docs/contracts/pocketsearch-launcher-state.md` use. */
    @Test fun contractNames_matchTheDoc() {
        assertEquals(1, LauncherStateContract.VERSION)
        assertEquals(listOf("com.bestassistant.app"), LauncherStateContract.READER_PACKAGES)
        assertEquals("io.github.ninock.pocketlauncher.launcherstate", LauncherStateContract.authority("io.github.ninock.pocketlauncher"))
        assertEquals(
            "io.github.ninock.pocketlauncher.debug.launcherstate",
            LauncherStateContract.authority("io.github.ninock.pocketlauncher.debug"),
        )
        assertEquals(
            listOf("hidden", "labels", "shortcuts"),
            listOf(LauncherStateContract.PATH_HIDDEN, LauncherStateContract.PATH_LABELS, LauncherStateContract.PATH_SHORTCUTS),
        )
        assertEquals(listOf("info", "shortcut_intent"), listOf(LauncherStateContract.METHOD_INFO, LauncherStateContract.METHOD_SHORTCUT_INTENT))
        assertEquals(
            listOf("contract_version", "sharing", "package", "user_serial", "intent"),
            listOf(
                LauncherStateContract.KEY_CONTRACT_VERSION,
                LauncherStateContract.KEY_SHARING,
                LauncherStateContract.KEY_PACKAGE,
                LauncherStateContract.KEY_USER_SERIAL,
                LauncherStateContract.KEY_INTENT,
            ),
        )
        assertEquals(listOf("package", "activity", "user_serial"), LauncherStateContract.HIDDEN_COLUMNS)
        assertEquals(listOf("package", "activity", "user_serial", "label"), LauncherStateContract.LABEL_COLUMNS)
        assertEquals(
            listOf("package", "id", "user_serial", "activity", "short_label", "long_label", "enabled"),
            LauncherStateContract.SHORTCUT_COLUMNS,
        )
    }

    @Test fun readerCertificate_isAHexSha256() {
        assertTrue(LauncherStateContract.READER_CERT_SHA256.matches(Regex("[0-9a-f]{64}")))
    }

    @Test fun hiddenApps_shortcutsAreNotShared_perProfile() {
        val hidden = setOf(mail.flatten())
        val shared = sharedShortcuts(listOf(shortcut(mail, "compose"), shortcut(workMail, "compose"), shortcut(maps, "home")), hidden)
        assertEquals(listOf(workMail.userSerial to "compose", maps.userSerial to "home").toSet(), shared.map { it.userSerial to it.id }.toSet())
    }

    @Test fun aShortcutWithoutAnActivity_isHiddenWithAnyOfItsAppsActivities() {
        val loose = shortcut(mail, "pinned", ShortcutSource.PINNED, activity = null)
        assertFalse(isShared(loose, setOf(mail.flatten())))
        assertTrue(isShared(loose, setOf(workMail.flatten())))
        assertTrue(isShared(loose, emptySet()))
    }

    @Test fun shortcuts_byApp_thenManifestDynamicPinned_thenRank() {
        val list = listOf(
            shortcut(maps, "pin", ShortcutSource.PINNED),
            shortcut(mail, "dyn2", ShortcutSource.DYNAMIC, rank = 2),
            shortcut(mail, "dyn0", ShortcutSource.DYNAMIC, rank = 0),
            shortcut(mail, "manifest", ShortcutSource.MANIFEST, rank = 5),
            shortcut(mail, "pin", ShortcutSource.PINNED),
        )
        assertEquals(listOf("manifest", "dyn0", "dyn2", "pin", "pin"), sharedShortcuts(list, emptySet()).map { it.id })
        assertEquals("com.maps", sharedShortcuts(list, emptySet()).last().packageName)
    }

    @Test fun aShortcutListedTwice_isSharedOnce_asItsFirstSource() {
        val list = listOf(shortcut(mail, "a", ShortcutSource.PINNED), shortcut(mail, "a", ShortcutSource.DYNAMIC))
        assertEquals(listOf(ShortcutSource.DYNAMIC), sharedShortcuts(list, emptySet()).map { it.source })
    }

    @Test fun labels_trimmed_blankMalformedAndHiddenLeftOut() {
        val labels = mapOf(
            mail.flatten() to "  Post ",
            maps.flatten() to "   ",
            "garbage" to "Nope",
            workMail.flatten() to "Work post",
        )
        assertEquals(mapOf(mail to "Post"), sharedLabels(labels, setOf(workMail.flatten())))
    }
}
