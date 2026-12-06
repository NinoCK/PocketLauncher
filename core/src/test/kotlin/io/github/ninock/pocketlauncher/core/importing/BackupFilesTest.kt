package io.github.ninock.pocketlauncher.core.importing

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class BackupFilesTest {
    @Test fun entryKinds_byFileName_inAnyFolderAndCase() {
        assertEquals(BackupEntry.DATABASE, backupEntryKind("nova.db"))
        assertEquals(BackupEntry.DATABASE, backupEntryKind("databases/Launcher_4_by_5.DB"))
        assertEquals(BackupEntry.NOVA_SETTINGS, backupEntryKind("nova.xml"))
        assertEquals(BackupEntry.LAWNCHAIR_INFO, backupEntryKind("info.pb"))
        assertEquals(BackupEntry.LAWNCHAIR_LEGACY_INFO, backupEntryKind("lcbkp"))
        assertEquals(BackupEntry.OTHER, backupEntryKind("wallpaper.png"))
        assertEquals(BackupEntry.OTHER, backupEntryKind("preferences"))
        assertEquals(BackupEntry.OTHER, backupEntryKind("nova.db-journal"))
    }

    @Test fun identify_byMarkersFirst() {
        assertEquals(SourceLauncher.NOVA, identifyBackup(listOf("nova.db", "nova.xml", "supportDetails.txt"), "x.lawnchairbackup"))
        assertEquals(SourceLauncher.NOVA, identifyBackup(listOf("nova.db"), null))
        assertEquals(SourceLauncher.LAWNCHAIR, identifyBackup(listOf("info.pb", "launcher.db", "screenshot.png"), null))
        assertEquals(SourceLauncher.LAWNCHAIR, identifyBackup(listOf("lcbkp", "launcher.db"), "backup.shed"))
    }

    @Test fun identify_byFileName_whenTheEntriesDontSay() {
        assertEquals(SourceLauncher.NOVA, identifyBackup(listOf("launcher.db"), "Home 2024.NovaBackup"))
        assertEquals(SourceLauncher.LAWNCHAIR, identifyBackup(listOf("launcher.db"), "Lawnchair_Backup.lawnchairbackup"))
        assertNull(identifyBackup(listOf("launcher.db"), "photos.zip"))
        assertNull(identifyBackup(listOf("launcher.db"), null))
    }

    @Test fun identify_needsADatabase() {
        assertNull(identifyBackup(listOf("nova.xml"), "x.novabackup"))
        assertNull(identifyBackup(listOf("info.pb", "screenshot.png"), null))
        assertNull(identifyBackup(emptyList(), "x.novabackup"))
    }

    @Test fun chooseDatabase_theOnlyOne() {
        assertEquals("databases/whatever.db", chooseDatabase(SourceLauncher.LAWNCHAIR, listOf("databases/whatever.db", "wallpaper.png"), BackupMetadata()))
        assertNull(chooseDatabase(SourceLauncher.NOVA, listOf("nova.xml"), BackupMetadata()))
    }

    @Test fun chooseDatabase_theGridsOwn_whenSeveral() {
        val dbs = listOf("launcher.db", "launcher_4_by_4.db", "launcher_5_by_6.db")
        assertEquals("launcher_5_by_6.db", chooseDatabase(SourceLauncher.LAWNCHAIR, dbs, BackupMetadata(SourceGrid(columns = 5, rows = 6))))
        // A grid without a database of its own: the usual name.
        assertEquals("launcher.db", chooseDatabase(SourceLauncher.LAWNCHAIR, dbs, BackupMetadata(SourceGrid(3, 3))))
        assertEquals("launcher.db", chooseDatabase(SourceLauncher.LAWNCHAIR, dbs, BackupMetadata()))
    }

    @Test fun chooseDatabase_usualNamesThenFirst() {
        assertEquals("nova.db", chooseDatabase(SourceLauncher.NOVA, listOf("other.db", "launcher.db", "nova.db"), BackupMetadata()))
        assertEquals("launcher.db", chooseDatabase(SourceLauncher.NOVA, listOf("other.db", "launcher.db"), BackupMetadata()))
        assertEquals("a.db", chooseDatabase(SourceLauncher.LAWNCHAIR, listOf("a.db", "b.db"), BackupMetadata()))
    }

    @Test fun novaMetadata_desktopGridIsRowsThenColumns() {
        val xml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <int name="preference_version" value="70057" />
                <string name="desktop_grid">6x5</string>
                <int name="dock_grid_cols" value="4" />
                <boolean name="desktop_wide_mode" value="false" />
            </map>
        """.trimIndent()
        assertEquals(BackupMetadata(SourceGrid(columns = 5, rows = 6), dockSlots = 4), novaMetadata(xml))
    }

    @Test fun novaMetadata_subgridWordsAfterTheGrid() {
        val xml = """<map><string name="desktop_grid">8x5 subgrid</string></map>"""
        assertEquals(BackupMetadata(SourceGrid(columns = 5, rows = 8)), novaMetadata(xml))
    }

    @Test fun novaMetadata_fallsBackToRowsAndColumns_andIgnoresNonsense() {
        val xml = """<map><int name="desktop_grid_cols" value="6" /><int name="desktop_grid_rows" value="7" /><int name="dock_grid_cols" value="400" /></map>"""
        assertEquals(BackupMetadata(SourceGrid(columns = 6, rows = 7), dockSlots = null), novaMetadata(xml))
        assertEquals(BackupMetadata(), novaMetadata("<map><string name=\"desktop_grid\">0x5</string></map>"))
        assertEquals(BackupMetadata(), novaMetadata("not xml at all"))
    }

    @Test fun lawnchairMetadata_readsTheGridState() {
        val grid = message { string(1, "5,6"); varint(2, 5); varint(3, 0) }
        val info = message {
            varint(1, 1500)
            varint(2, 1)
            bytes(3, message { varint(1, 1_700_000_000) })
            varint(4, 1)
            varint(5, 1080)
            bytes(7, grid)
            varint(8, 1)
        }
        assertEquals(BackupMetadata(SourceGrid(columns = 5, rows = 6), dockSlots = 5), lawnchairMetadata(info))
    }

    @Test fun lawnchairMetadata_malformedOrMissingSaysNothing() {
        assertEquals(BackupMetadata(), lawnchairMetadata(ByteArray(0)))
        assertEquals(BackupMetadata(), lawnchairMetadata(message { varint(1, 3) }))
        // A length running past the end.
        assertEquals(BackupMetadata(), lawnchairMetadata(byteArrayOf(0x3a, 0x7f, 0x01)))
        // A grid state whose size isn't two numbers keeps what else it says.
        assertEquals(BackupMetadata(dockSlots = 4), lawnchairMetadata(message { bytes(7, message { string(1, "five"); varint(2, 4) }) }))
        // Garbage.
        assertEquals(BackupMetadata(), lawnchairMetadata(ByteArray(64) { 0xff.toByte() }))
    }

    @Test fun sqliteHeader_walBecomesRollback_andOthersAreRefused() {
        val header = ByteArray(SQLITE_HEADER_BYTES)
        "SQLite format 3\u0000".toByteArray().copyInto(header)
        header[18] = 2
        header[19] = 2
        header[20] = 9
        val readable = sqliteHeaderForReading(header)!!
        assertEquals(1, readable[18].toInt())
        assertEquals(1, readable[19].toInt())
        assertEquals(9, readable[20].toInt())
        // The input is left alone.
        assertEquals(2, header[18].toInt())

        header[18] = 1
        header[19] = 1
        assertArrayEquals(header, sqliteHeaderForReading(header))

        assertNull(sqliteHeaderForReading(header.copyOf(50)))
        assertNull(sqliteHeaderForReading(ByteArray(SQLITE_HEADER_BYTES) { 'x'.code.toByte() }))
    }

    /** A protocol-buffers message, written by hand. */
    private class Proto {
        val out = ByteArrayOutputStream()

        fun varint(field: Int, value: Long) {
            raw((field shl 3).toLong())
            raw(value)
        }

        fun bytes(field: Int, value: ByteArray) {
            raw(((field shl 3) or 2).toLong())
            raw(value.size.toLong())
            out.write(value)
        }

        fun string(field: Int, value: String) = bytes(field, value.toByteArray())

        private fun raw(value: Long) {
            var v = value
            while (v and 0x7fL.inv() != 0L) {
                out.write(((v and 0x7f) or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }
    }

    private fun message(build: Proto.() -> Unit): ByteArray = Proto().apply(build).out.toByteArray()
}
