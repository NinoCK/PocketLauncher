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

    @Test fun aShortcutWithoutAnActivity_isNotHiddenByAnotherPackageOrAnotherProfile() {
        val loose = shortcut(mail, "pinned", ShortcutSource.PINNED, activity = null)
        // Same profile, another package; and the same package in the work profile only.
        assertTrue(isShared(loose, setOf(maps.flatten())))
        assertTrue(isShared(loose, setOf(workMail.flatten())))
        assertTrue(isShared(loose, setOf(maps.flatten(), workMail.flatten())))
        // Any one of the app's other activities hides it, and so does a hidden key that is no app's next to it.
        assertFalse(isShared(loose, setOf("garbage", mail.copy(activityName = "com.mail.Other").flatten())))
        assertTrue("an unreadable hidden key hides nothing", isShared(loose, setOf("garbage")))
    }

    @Test fun aShortcutWithAnActivity_isHiddenOnlyWithThatActivityNotItsSiblings() {
        val withActivity = shortcut(mail, "compose")
        assertFalse(isShared(withActivity, setOf(mail.flatten())))
        assertTrue(isShared(withActivity, setOf(mail.copy(activityName = "com.mail.Other").flatten())))
        assertTrue(isShared(withActivity, setOf(workMail.flatten())))
    }

    @Test fun noHiddenApps_shareEverything_withoutLookingAtTheShortcut() {
        assertTrue(isShared(shortcut(mail, "a"), emptySet()))
        assertEquals(emptyList<SharedShortcut>(), sharedShortcuts(emptyList(), emptySet()))
        assertEquals(emptyList<SharedShortcut>(), sharedShortcuts(emptyList(), setOf(mail.flatten())))
    }

    @Test fun shortcuts_areListedByProfile_thenPackage_beforeSourceAndRank() {
        val list = listOf(
            shortcut(workMail, "w", ShortcutSource.MANIFEST),
            shortcut(maps, "m", ShortcutSource.PINNED, rank = 0),
            shortcut(mail, "pin", ShortcutSource.PINNED, rank = 0),
            shortcut(mail, "manifest", ShortcutSource.MANIFEST, rank = 9),
        )
        assertEquals(listOf("manifest", "pin", "m", "w"), sharedShortcuts(list, emptySet()).map { it.id })
    }

    @Test fun shortcutsOfOneSource_followTheirRank_tiesKeepTheInputOrder() {
        val list = listOf(
            shortcut(mail, "c", rank = 1),
            shortcut(mail, "a", rank = 0),
            shortcut(mail, "b", rank = 1),
        )
        assertEquals(listOf("a", "c", "b"), sharedShortcuts(list, emptySet()).map { it.id })
    }

    @Test fun theSameIdInAnotherProfileOrApp_isAnotherShortcut() {
        val list = listOf(shortcut(mail, "compose"), shortcut(workMail, "compose"), shortcut(maps, "compose"))
        assertEquals(3, sharedShortcuts(list, emptySet()).size)
    }

    @Test fun theLabelsOfHiddenApps_areLeftOutByTheKeyAsStored() {
        val labels = mapOf(mail.flatten() to "Post", maps.flatten() to "Atlas")
        assertEquals(mapOf(maps to "Atlas"), sharedLabels(labels, setOf(mail.flatten())))
        assertEquals(labels.mapKeys { AppKey.parse(it.key)!! }, sharedLabels(labels, emptySet()))
        assertEquals(emptyMap<AppKey, String>(), sharedLabels(emptyMap(), setOf(mail.flatten())))
        assertEquals(mapOf(mail to "Post"), sharedLabels(mapOf(mail.flatten() to "Post"), setOf(workMail.flatten())))
    }

    @Test fun labels_ofKeysWithNoSlashNoSerialOrNoName_areLeftOut() {
        val labels = mapOf(
            "com.mail" to "x",
            "com.mail/com.mail.Main" to "x",
            "com.mail/com.mail.Main#abc" to "x",
            "/com.mail.Main#0" to "x",
            "com.mail/#0" to "x",
            "" to "x",
            mail.flatten() to "ok",
        )
        assertEquals(mapOf(mail to "ok"), sharedLabels(labels, emptySet()))
    }
}
