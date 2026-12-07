package io.github.ninock.pocketlauncher.backup

import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import io.github.ninock.pocketlauncher.core.backup.BackupProfile
import io.github.ninock.pocketlauncher.core.backup.LeftOut
import io.github.ninock.pocketlauncher.core.backup.LeftOutReason
import io.github.ninock.pocketlauncher.core.backup.RestorePlan
import io.github.ninock.pocketlauncher.core.backup.SerialMapping
import io.github.ninock.pocketlauncher.core.layout.Cell
import io.github.ninock.pocketlauncher.core.layout.Container
import io.github.ninock.pocketlauncher.core.layout.FolderStyle
import io.github.ninock.pocketlauncher.core.layout.ItemKind
import io.github.ninock.pocketlauncher.core.layout.ItemTarget
import io.github.ninock.pocketlauncher.core.layout.Layout
import io.github.ninock.pocketlauncher.core.layout.LayoutItem
import io.github.ninock.pocketlauncher.core.layout.Page
import io.github.ninock.pocketlauncher.core.layout.Span
import io.github.ninock.pocketlauncher.core.panel.PanelCard
import io.github.ninock.pocketlauncher.core.panel.PanelCardKind
import io.github.ninock.pocketlauncher.prefs.Prefs
import io.github.ninock.pocketlauncher.prefs.StringMapSetting
import io.github.ninock.pocketlauncher.prefs.allSettings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BackupFileTest {
    private fun app(id: String, x: Int, container: Container = Container.Page("p1"), rank: Int = 0) = LayoutItem(
        id,
        ItemKind.APP,
        container,
        Cell(x, 0),
        rank = rank,
        target = ItemTarget.app(AppKey("com.$id", "com.$id.Main", 0)),
    )

    private val widget = LayoutItem(
        "w",
        ItemKind.WIDGET,
        Container.Page("p2"),
        Cell(0, 1),
        Span(4, 2),
        z = 1,
        target = ItemTarget.widget(41, "com.clock/com.clock.W", 10, Span(2, 1)),
        widgetPadding = false,
        extras = mapOf("stack.id" to "s1"),
    )

    private val layout = Layout(
        listOf(Page("p1", 0), Page("p2", 1)),
        listOf(
            app("mail", 0).copy(label = "Post", extras = mapOf("icon.pack" to "com.pack")),
            LayoutItem("f", ItemKind.FOLDER, Container.Page("p1"), Cell(1, 0), Span(2, 2), label = "Games", folderStyle = FolderStyle.LARGE_4),
            app("chess", 0, Container.Folder("f"), rank = 0),
            app("go", 0, Container.Folder("f"), rank = 1),
            app("phone", 0, Container.Dock),
            widget,
        ),
    )

    private val cards = listOf(
        PanelCard("m", PanelCardKind.MEDIA, position = 0),
        PanelCard("c", PanelCardKind.WIDGET, 52, "com.cal/com.cal.W", heightDp = 300, position = 1, padding = false, extras = mapOf("card.x" to "1")),
    )

    private val backup = Backup(
        createdAt = 1_796_000_000_000,
        appVersionName = "1.6.2",
        appVersionCode = 10,
        profiles = listOf(BackupProfile(0, ProfileKind.PERSONAL), BackupProfile(10, ProfileKind.WORK)),
        layout = layout,
        panelCards = cards,
        panelWidgetProfiles = mapOf("c" to 10L),
        settings = mapOf("home_columns" to 5, "show_labels" to false, "hidden_apps" to setOf("com.a/com.a.Main#0"), "theme_mode" to "DARK"),
        appLabels = mapOf("com.mail" to "Mail"),
        widgetLabels = mapOf("com.clock/com.clock.W" to "Digital clock"),
    )

    private fun reread(text: String): Backup = (BackupCodec.decode(text) as BackupRead.Read).backup

    @Test fun roundTrip_keepsEverythingButTheWidgetIds() {
        val text = BackupCodec.encode(backup)
        val read = reread(text)
        val expected = backup.copy(
            layout = layout.copy(items = layout.items.map { if (it.id == "w") it.copy(target = it.target.copy(widgetId = null)) else it }),
            panelCards = cards.map { it.copy(widgetId = null) },
        )
        assertEquals(expected, read)
        assertFalse("no widget id is written", text.contains("\"widget_id\":41") || text.contains("\"widget_id\":52"))
    }

    @Test fun theFileSaysWhatItIs() {
        val root = Json.parseToJsonElement(BackupCodec.encode(backup)).jsonObject
        assertEquals(JsonPrimitive(BACKUP_FORMAT), root["format"])
        assertEquals(JsonPrimitive(BACKUP_FORMAT_VERSION), root["format_version"])
        assertEquals(JsonPrimitive("1.6.2"), root["app_version_name"])
        assertEquals(JsonPrimitive(1_796_000_000_000), root["created_at"])
    }

    /** The backup's file with its top-level fields changed by [change]. */
    private fun edited(change: (MutableMap<String, JsonElement>) -> Unit): String {
        val root = Json.parseToJsonElement(BackupCodec.encode(backup)).jsonObject.toMutableMap()
        change(root)
        return JsonObject(root).toString()
    }

    @Test fun aNewerFormat_isRefused() {
        assertEquals(BackupRead.TooNew(2), BackupCodec.decode(edited { it["format_version"] = JsonPrimitive(2) }))
    }

    @Test fun somethingElse_isNotABackup() {
        assertEquals(BackupRead.NotABackup, BackupCodec.decode("not json at all"))
        assertEquals(BackupRead.NotABackup, BackupCodec.decode("[1, 2]"))
        assertEquals(BackupRead.NotABackup, BackupCodec.decode("{\"takenAt\": 1, \"pages\": [], \"items\": []}"))
        assertEquals(BackupRead.NotABackup, BackupCodec.decode(edited { it["format"] = JsonPrimitive("com.other.backup") }))
    }

    @Test fun aDamagedBackup_isRefused() {
        assertEquals(BackupRead.Damaged, BackupCodec.decode(edited { it.remove("format_version") }))
        assertEquals(BackupRead.Damaged, BackupCodec.decode(edited { it["format_version"] = JsonPrimitive(0) }))
        assertEquals(BackupRead.Damaged, BackupCodec.decode(edited { it.remove("home") }))
        assertEquals(BackupRead.Damaged, BackupCodec.decode(edited { it["settings"] = JsonObject(mapOf("x" to JsonPrimitive(1))) }))
        val noCards = edited { root ->
            root["home"] = JsonObject((root["home"] as JsonObject).filterKeys { it != "panel_cards" })
        }
        assertEquals(BackupRead.Damaged, BackupCodec.decode(noCards))
    }

    @Test fun aLayoutThatDoesNotHoldTogether_isDamaged() {
        val orphan = backup.copy(layout = layout.copy(items = layout.items + app("lost", 3, Container.Page("p9"))))
        assertEquals(BackupRead.Damaged, BackupCodec.decode(BackupCodec.encode(orphan)))
        val badKind = BackupCodec.encode(backup).replace("\"kind\":\"APP\"", "\"kind\":\"ROCKET\"")
        assertEquals(BackupRead.Damaged, BackupCodec.decode(badKind))
    }

    @Test fun unknownFieldsOfALaterVersionOfThisFormat_areIgnored() {
        val read = BackupCodec.decode(edited { it["later_field"] = JsonPrimitive("x") })
        assertTrue(read is BackupRead.Read)
    }

    @Test fun fileName_carriesTheDay() {
        assertEquals("PocketLauncher-2026-12-06.plbackup", backupFileName(LocalDate.of(2026, 12, 6)))
    }

    @Test fun phoneOnlySettings_arePinned() {
        // A setting that only makes sense on one phone is decided here, on purpose; everything else is carried.
        assertEquals(
            setOf("home_role_asked", "usage_hint_shown", "service_hint_shown", "onboarding_done", "onboarding_step", "panel_last_tab"),
            PHONE_ONLY_SETTINGS,
        )
        val keys = allSettings().map { it.key }.toSet()
        assertTrue("every excluded key is a real setting", keys.containsAll(PHONE_ONLY_SETTINGS))
        assertFalse("the panel's seeded cards are described by the cards a backup carries", Prefs.PanelCardsSeeded.key in PHONE_ONLY_SETTINGS)
    }

    @Test fun mapSettingsAreSplitWhereTheStoreSplitsThem() {
        assertEquals(StringMapSetting.SEPARATOR, SerialMapping.PART_SEPARATOR)
    }

    @Test fun summary_namesWhatIsLeftOut() {
        val plan = RestorePlan(
            Layout(listOf(Page("p1", 0)), listOf(app("mail", 0))),
            emptyList(),
            listOf(
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, "com.zoo"),
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.SHORTCUT, "com.mail"),
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, "com.mail"),
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.clock/com.clock.W"),
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.mail/com.mail.Inbox"),
                LeftOut(LeftOutReason.NO_PROFILE, ItemKind.APP, "com.work"),
                LeftOut(LeftOutReason.NO_PROFILE, ItemKind.WIDGET, "com.work/com.work.W"),
            ),
        )
        val summary = summaryOf(backup, plan)
        assertEquals(listOf("com.zoo", "Mail"), summary.appsLeftOut)
        assertEquals(listOf("Digital clock", "Mail"), summary.widgetsLeftOut)
        assertEquals(2, summary.fromMissingProfile)
        assertEquals(1, summary.pages)
        assertEquals(1, summary.apps)
        assertEquals(0, summary.widgets)
    }

    @Test fun summary_namesAWidgetByItsPackage_whenNeitherItNorItsAppHasALabel_andEachNameOnlyOnce() {
        val plan = RestorePlan(
            Layout(listOf(Page("p1", 0)), emptyList()),
            emptyList(),
            listOf(
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.zoo/com.zoo.Feed"),
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.zoo/com.zoo.Other"),
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.clock/com.clock.W"),
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, "com.clock/com.clock.W"),
                // Left out with nothing to name: counted nowhere, listed nowhere.
                LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, ""),
                LeftOut(LeftOutReason.WIDGET_UNAVAILABLE, ItemKind.WIDGET, ""),
            ),
        )
        val summary = summaryOf(backup, plan)
        assertEquals("two widgets of one unnamed app are one name", listOf("com.zoo", "Digital clock"), summary.widgetsLeftOut)
        assertTrue(summary.appsLeftOut.isEmpty())
        assertEquals(0, summary.fromMissingProfile)
    }

    @Test fun summary_listsNamesInAlphabeticalOrder_ignoringCaseAndAccents() {
        val plan = RestorePlan(
            Layout(emptyList(), emptyList()),
            emptyList(),
            listOf("com.b", "com.A", "com.é", "com.c").map { LeftOut(LeftOutReason.NOT_INSTALLED, ItemKind.APP, it) },
        )
        // Collator order at primary strength: case and accents don't separate letters.
        assertEquals(listOf("com.A", "com.b", "com.c", "com.é"), summaryOf(backup, plan).appsLeftOut)
    }
}
