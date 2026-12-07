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

    @Test fun entryKinds_directoriesBackslashesAndBareExtension() {
        // A directory entry has no file name; a Windows-made zip may use backslashes; the extension alone is a database.
        assertEquals(BackupEntry.OTHER, backupEntryKind("databases/"))
        assertEquals(BackupEntry.OTHER, backupEntryKind(""))
        assertEquals(BackupEntry.NOVA_SETTINGS, backupEntryKind("backup\\NOVA.XML"))
        assertEquals(BackupEntry.DATABASE, backupEntryKind("dir\\launcher.db"))
        assertEquals(BackupEntry.DATABASE, backupEntryKind(".db"))
        // Only the whole file name is a marker.
        assertEquals(BackupEntry.OTHER, backupEntryKind("old_nova.xml"))
        assertEquals(BackupEntry.OTHER, backupEntryKind("info.pb.bak"))
    }

    @Test fun identify_novaMarkersOutrankLawnchairsAndTheFileName() {
        assertEquals(SourceLauncher.NOVA, identifyBackup(listOf("info.pb", "nova.db"), "x.lawnchairbackup"))
        assertEquals(SourceLauncher.NOVA, identifyBackup(listOf("lcbkp", "nova.xml", "launcher.db"), null))
        // The marker is the file name wherever it sits in the zip, in any case.
        assertEquals(SourceLauncher.NOVA, identifyBackup(listOf("data/Nova.DB"), null))
        assertEquals(SourceLauncher.LAWNCHAIR, identifyBackup(listOf("x/INFO.PB", "x/launcher.db"), "y.novabackup"))
    }

    @Test fun identify_shedFileName_isLawnchairs_andOnlyBySuffix() {
        assertEquals(SourceLauncher.LAWNCHAIR, identifyBackup(listOf("launcher.db"), "Old Home.SHED"))
        assertNull(identifyBackup(listOf("launcher.db"), "backup.novabackup.zip"))
        assertNull(identifyBackup(listOf("launcher.db"), "my.shed.txt"))
        assertNull(identifyBackup(listOf("launcher.db"), ""))
    }

    @Test fun identify_aDatabaseNamedLikeAFolder_isNotADatabase() {
        // "x.db/" is a directory entry: no file name, so no database.
        assertNull(identifyBackup(listOf("nova.xml", "x.db/"), "a.novabackup"))
    }

    @Test fun chooseDatabase_noneAtAll_isNull() {
        assertNull(chooseDatabase(SourceLauncher.NOVA, emptyList(), BackupMetadata()))
        assertNull(chooseDatabase(SourceLauncher.LAWNCHAIR, listOf("a.png", "info.pb"), BackupMetadata(SourceGrid(4, 4))))
    }

    @Test fun chooseDatabase_repeatedNames_countOnce() {
        // Two entries of one name are one candidate: nothing to choose between.
        assertEquals("a.db", chooseDatabase(SourceLauncher.LAWNCHAIR, listOf("a.db", "a.db"), BackupMetadata(SourceGrid(9, 9))))
    }

    @Test fun chooseDatabase_gridNameIsColumnsByRows_inAnyFolderAndCase() {
        val dbs = listOf("launcher.db", "databases/Launcher_4_BY_5.DB", "databases/launcher_5_by_4.db")
        assertEquals("databases/Launcher_4_BY_5.DB", chooseDatabase(SourceLauncher.LAWNCHAIR, dbs, BackupMetadata(SourceGrid(columns = 4, rows = 5))))
        assertEquals("databases/launcher_5_by_4.db", chooseDatabase(SourceLauncher.NOVA, dbs, BackupMetadata(SourceGrid(columns = 5, rows = 4))))
    }

    @Test fun chooseDatabase_theUsualNameDependsOnTheSource() {
        // nova.db is only Nova's usual name; for Lawnchair it is just another file, so the first wins.
        val dbs = listOf("other.db", "nova.db")
        assertEquals("other.db", chooseDatabase(SourceLauncher.LAWNCHAIR, dbs, BackupMetadata()))
        assertEquals("nova.db", chooseDatabase(SourceLauncher.NOVA, dbs, BackupMetadata()))
        // Nova prefers nova.db over launcher.db whatever their order.
        assertEquals("nova.db", chooseDatabase(SourceLauncher.NOVA, listOf("launcher.db", "nova.db"), BackupMetadata()))
    }

    @Test fun chooseDatabase_aGridWithoutItsOwnDatabase_fallsBackToTheUsualName() {
        val dbs = listOf("zzz.db", "nova.db", "launcher_4_by_4.db")
        assertEquals("nova.db", chooseDatabase(SourceLauncher.NOVA, dbs, BackupMetadata(SourceGrid(6, 6))))
    }

    @Test fun novaMetadata_valuesInAnyElementKind_trimmed() {
        val xml = """
            <map>
                <string name="desktop_grid">  7x4  </string>
                <long name="dock_grid_cols" value="5" />
            </map>
        """.trimIndent()
        assertEquals(BackupMetadata(SourceGrid(columns = 4, rows = 7), dockSlots = 5), novaMetadata(xml))
        assertEquals(BackupMetadata(dockSlots = 6), novaMetadata("""<map><string name="dock_grid_cols">6</string></map>"""))
        assertEquals(BackupMetadata(dockSlots = 3), novaMetadata("""<map><float name="dock_grid_cols" value=" 3 "/></map>"""))
    }

    @Test fun novaMetadata_theFirstOfARepeatedNameWins() {
        val xml = """<map><string name="desktop_grid">3x3</string><string name="desktop_grid">9x9</string><int name="dock_grid_cols" value="2"/><int name="dock_grid_cols" value="8"/></map>"""
        assertEquals(BackupMetadata(SourceGrid(3, 3), dockSlots = 2), novaMetadata(xml))
    }

    @Test fun novaMetadata_gridSeparators() {
        for (text in listOf("6x5", "6X5", "6\u00d75", "6 x 5", "6x5 subgrid")) {
            assertEquals(text, SourceGrid(columns = 5, rows = 6), novaMetadata("""<map><string name="desktop_grid">$text</string></map>""").grid)
        }
        assertNull(novaMetadata("""<map><string name="desktop_grid">6-5</string></map>""").grid)
    }

    @Test fun novaMetadata_gridSidesAreBetween1And30() {
        fun grid(text: String) = novaMetadata("""<map><string name="desktop_grid">$text</string></map>""").grid
        assertEquals(SourceGrid(1, 1), grid("1x1"))
        assertEquals(SourceGrid(30, 30), grid("30x30"))
        assertNull(grid("31x5"))
        assertNull(grid("5x31"))
        assertNull(grid("5x0"))
        assertNull(grid("0x0"))
        assertNull(grid("100x5"))
    }

    @Test fun novaMetadata_anUnusableDesktopGrid_fallsBackToRowsAndColumns() {
        val fallback = """<int name="desktop_grid_cols" value="4"/><int name="desktop_grid_rows" value="6"/>"""
        for (text in listOf("0x5", "wide", "", "31x31")) {
            assertEquals(text, SourceGrid(columns = 4, rows = 6), novaMetadata("""<map><string name="desktop_grid">$text</string>$fallback</map>""").grid)
        }
        // A usable desktop_grid wins over the fallback.
        assertEquals(SourceGrid(columns = 5, rows = 6), novaMetadata("""<map>$fallback<string name="desktop_grid">6x5</string></map>""").grid)
    }

    @Test fun novaMetadata_halfAFallbackIsNoGrid_butTheDockStillReads() {
        val xml = """<map><int name="desktop_grid_cols" value="4"/><int name="dock_grid_cols" value="4"/></map>"""
        assertEquals(BackupMetadata(grid = null, dockSlots = 4), novaMetadata(xml))
        assertNull(novaMetadata("""<map><int name="desktop_grid_rows" value="4"/></map>""").grid)
        assertNull(novaMetadata("""<map><int name="desktop_grid_rows" value="4"/><int name="desktop_grid_cols" value="31"/></map>""").grid)
        assertNull(novaMetadata("""<map><int name="desktop_grid_rows" value="x"/><int name="desktop_grid_cols" value="4"/></map>""").grid)
    }

    @Test fun novaMetadata_dockSlotsBetween1And30() {
        fun dock(value: String) = novaMetadata("""<map><int name="dock_grid_cols" value="$value"/></map>""").dockSlots
        assertEquals(1, dock("1"))
        assertEquals(30, dock("30"))
        assertNull(dock("0"))
        assertNull(dock("31"))
        assertNull(dock("-4"))
        assertNull(dock("four"))
        assertNull(dock(""))
    }

    @Test fun novaMetadata_entriesTheReaderCantTrust_areSkipped() {
        // A closing tag of another kind, a value or a name over 200 characters.
        assertEquals(BackupMetadata(), novaMetadata("""<map><string name="desktop_grid">6x5</int></map>"""))
        assertEquals(BackupMetadata(), novaMetadata("""<map><int name="dock_grid_cols" value="${"1".repeat(201)}"/></map>"""))
        assertEquals(BackupMetadata(), novaMetadata("""<map><int name="${"n".repeat(201)}" value="5"/></map>"""))
        assertEquals(BackupMetadata(), novaMetadata(""))
        // The next entry still reads.
        assertEquals(BackupMetadata(dockSlots = 5), novaMetadata("""<map><string name="x">a</int><int name="dock_grid_cols" value="5"/></map>"""))
    }

    @Test fun lawnchairMetadata_gridSizeIsColumnsThenRows_trimmed() {
        assertEquals(SourceGrid(columns = 5, rows = 6), lawnchairMetadata(gridState("5,6")).grid)
        assertEquals(SourceGrid(columns = 5, rows = 6), lawnchairMetadata(gridState(" 5 , 6 ")).grid)
        assertEquals(SourceGrid(columns = 1, rows = 30), lawnchairMetadata(gridState("1,30")).grid)
        // More than two numbers: the first two.
        assertEquals(SourceGrid(columns = 5, rows = 6), lawnchairMetadata(gridState("5,6,7")).grid)
    }

    @Test fun lawnchairMetadata_aGridSizeThatIsntTwoPlausibleNumbers_isNoGrid() {
        for (size in listOf("", "5", "5,", ",6", "x,6", "5,x", "0,6", "5,0", "31,6", "5,31", "-5,6", "5;6")) {
            assertNull(size, lawnchairMetadata(gridState(size)).grid)
        }
    }

    @Test fun lawnchairMetadata_dockSlotsBetween1And30() {
        fun dock(slots: Long) = lawnchairMetadata(gridState(null, slots)).dockSlots
        assertEquals(1, dock(1))
        assertEquals(30, dock(30))
        assertNull(dock(0))
        assertNull(dock(31))
        // Negative varints take ten bytes and are read as negative numbers; one past Int range is no dock either.
        assertNull(dock(-1))
        assertNull(dock(1L shl 32))
        assertNull(dock((1L shl 32) + 4))
    }

    @Test fun lawnchairMetadata_theLastGridStateWins_evenWhenItSaysLess() {
        val twice = message { bytes(7, gridStateMessage("5,6", 4)); bytes(7, gridStateMessage("3,3", 2)) }
        assertEquals(BackupMetadata(SourceGrid(3, 3), dockSlots = 2), lawnchairMetadata(twice))
        // Each field is replaced on its own: a second state without a hotseat leaves the first's, and an unusable size
        // clears the first's grid (the later state is the truth, whatever it says).
        val laterWorse = message { bytes(7, gridStateMessage("5,6", 4)); bytes(7, gridStateMessage("five")) }
        assertEquals(BackupMetadata(grid = null, dockSlots = 4), lawnchairMetadata(laterWorse))
    }

    @Test fun lawnchairMetadata_emptyGridState_saysNothing() {
        assertEquals(BackupMetadata(), lawnchairMetadata(message { bytes(7, ByteArray(0)) }))
    }

    @Test fun lawnchairMetadata_skipsFieldsOfEveryWireType_onBothLevels() {
        val inner = message {
            fixed64(3)
            fixed32(4)
            bytes(5, byteArrayOf(1, 2, 3))
            string(1, "4,4")
            varint(6, 9)
            varint(2, 3)
        }
        val info = message {
            fixed64(1)
            fixed32(2)
            bytes(3, byteArrayOf(9))
            bytes(7, inner)
            fixed32(9)
        }
        assertEquals(BackupMetadata(SourceGrid(4, 4), dockSlots = 3), lawnchairMetadata(info))
    }

    @Test fun lawnchairMetadata_aValueThatEndsAtTheEndOfTheMessage_isRead() {
        // Fixed-size and length-delimited values that use up the last byte exactly are fine.
        assertEquals(BackupMetadata(), lawnchairMetadata(message { fixed64(1) }))
        assertEquals(BackupMetadata(), lawnchairMetadata(message { fixed32(1) }))
        assertEquals(BackupMetadata(), lawnchairMetadata(message { bytes(1, byteArrayOf(1)) }))
    }

    @Test fun lawnchairMetadata_oneBadFieldVoidsEverythingRead() {
        val good = gridStateMessage("5,6", 5)
        val cases = mapOf(
            "field number 0" to message { bytes(7, good); tag(0, 0); rawVarint(1) },
            "tag cut off" to message { bytes(7, good) } + byteArrayOf(0x80.toByte()),
            "length missing" to message { bytes(7, good) } + byteArrayOf(0x3a),
            "negative length" to message { bytes(7, good); tag(9, 2); rawVarint(-1) },
            "length past the end" to message { bytes(7, good); tag(9, 2); rawVarint(5); rawBytes(byteArrayOf(1, 2, 3, 4)) },
            "start group" to message { bytes(7, good); tag(9, 3) },
            "end group" to message { bytes(7, good); tag(9, 4) },
            "wire type 6" to message { bytes(7, good); tag(9, 6) },
            "wire type 7" to message { bytes(7, good); tag(9, 7) },
            "fixed64 cut off" to message { bytes(7, good); tag(9, 1); rawBytes(ByteArray(7)) },
            "fixed32 cut off" to message { bytes(7, good); tag(9, 5); rawBytes(ByteArray(3)) },
            "varint cut off" to message { bytes(7, good); tag(9, 0); rawBytes(byteArrayOf(0x80.toByte())) },
            "varint of eleven bytes" to message { bytes(7, good); tag(9, 0); rawBytes(ByteArray(10) { 0x80.toByte() } + 0x01) },
            "grid state as a number" to message { bytes(7, good); varint(7, 1) },
            "grid size as a number" to message { bytes(7, good); bytes(7, message { varint(1, 5) }) },
            "hotseat as bytes" to message { bytes(7, good); bytes(7, message { bytes(2, byteArrayOf(5)) }) },
            "hotseat cut off" to message { bytes(7, good); bytes(7, byteArrayOf(0x10)) },
            "inner length past the end" to message { bytes(7, good); bytes(7, message { tag(1, 2); rawVarint(9); rawBytes(byteArrayOf(1)) }) },
        )
        for ((what, bytes) in cases) assertEquals(what, BackupMetadata(), lawnchairMetadata(bytes))
    }

    @Test fun lawnchairMetadata_aNestedMessage_isReadOnlyWithinItsOwnLength() {
        // The grid state's last field is a hotseat tag with no value; the next top-level field's bytes must not serve as it.
        val info = message { bytes(7, byteArrayOf(0x10)); varint(8, 1) }
        assertEquals(BackupMetadata(), lawnchairMetadata(info))
    }

    @Test fun sqliteHeader_exactlyTheHeaderLength_isEnough_oneLessIsNot() {
        val header = sqliteHeader()
        assertArrayEquals(header, sqliteHeaderForReading(header))
        assertNull(sqliteHeaderForReading(header.copyOf(SQLITE_HEADER_BYTES - 1)))
        assertNull(sqliteHeaderForReading(ByteArray(0)))
        // Longer than the header is kept whole.
        assertEquals(SQLITE_HEADER_BYTES + 10, sqliteHeaderForReading(header.copyOf(SQLITE_HEADER_BYTES + 10))!!.size)
    }

    @Test fun sqliteHeader_everyMagicByteMatters() {
        for (i in 0 until 16) {
            val header = sqliteHeader()
            header[i] = (header[i] + 1).toByte()
            assertNull("byte $i", sqliteHeaderForReading(header))
        }
    }

    @Test fun sqliteHeader_eachVersionByteIsMarkedOnItsOwn() {
        val write = sqliteHeader().also { it[18] = 2 }
        assertEquals(1, sqliteHeaderForReading(write)!![18].toInt())
        assertEquals(1, sqliteHeaderForReading(write)!![19].toInt())
        val read = sqliteHeader().also { it[18] = 1; it[19] = 2 }
        assertEquals(1, sqliteHeaderForReading(read)!![18].toInt())
        assertEquals(1, sqliteHeaderForReading(read)!![19].toInt())
        // Only the log mode is rewritten: other values stay as the file had them.
        val other = sqliteHeader().also { it[18] = 3; it[19] = 0 }
        assertArrayEquals(other, sqliteHeaderForReading(other))
    }

    private fun sqliteHeader(): ByteArray {
        val header = ByteArray(SQLITE_HEADER_BYTES)
        "SQLite format 3\u0000".toByteArray().copyInto(header)
        header[18] = 1
        header[19] = 1
        return header
    }

    private fun gridStateMessage(size: String?, hotseat: Long? = null): ByteArray = message {
        if (size != null) string(1, size)
        if (hotseat != null) varint(2, hotseat)
    }

    /** An `info.pb` holding just a grid state. */
    private fun gridState(size: String?, hotseat: Long? = null): ByteArray = message { bytes(7, gridStateMessage(size, hotseat)) }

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

        fun fixed64(field: Int) {
            tag(field, 1)
            rawBytes(ByteArray(8))
        }

        fun fixed32(field: Int) {
            tag(field, 5)
            rawBytes(ByteArray(4))
        }

        fun tag(field: Int, wireType: Int) = rawVarint(((field shl 3) or wireType).toLong())

        fun rawBytes(value: ByteArray) = out.write(value)

        fun rawVarint(value: Long) = raw(value)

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
