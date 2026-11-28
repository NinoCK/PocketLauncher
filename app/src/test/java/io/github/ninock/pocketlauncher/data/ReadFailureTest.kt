package io.github.ninock.pocketlauncher.data

import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import android.database.sqlite.SQLiteTableLockedException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadFailureTest {
    private fun unreadable(e: Exception) = classifyReadFailure(e) is LayoutUnreadableException

    @Test fun corruptionDecodeAndRoomSchemaErrors_areUnreadable() {
        assertTrue(unreadable(SQLiteDatabaseCorruptException()))
        assertTrue(unreadable(LayoutDecodeException("bad row")))
        assertTrue(unreadable(IllegalStateException("A migration from 2 to 1 was required but not found")))
        assertTrue(unreadable(SQLiteException()))
        assertTrue(unreadable(RuntimeException("wrapped", SQLiteDatabaseCorruptException())))
    }

    @Test fun fullLockedCantOpenAndIo_arePassing() {
        assertFalse(unreadable(SQLiteFullException()))
        assertFalse(unreadable(SQLiteDatabaseLockedException()))
        assertFalse(unreadable(SQLiteCantOpenDatabaseException()))
        assertFalse(unreadable(SQLiteDiskIOException()))
        assertFalse(unreadable(SQLiteTableLockedException()))
        assertFalse(unreadable(SQLiteReadOnlyDatabaseException()))
        assertFalse(unreadable(java.io.IOException("no space")))
        // A full disk wins over whatever wrapped it.
        assertFalse(unreadable(IllegalStateException("callback failed", SQLiteFullException())))
    }

    @Test fun unknownFailures_arePassing_andComeBackUnchanged() {
        val e = RuntimeException("something else")
        assertSame(e, classifyReadFailure(e))
    }
}
