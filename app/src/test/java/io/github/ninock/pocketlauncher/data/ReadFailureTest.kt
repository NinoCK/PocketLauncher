package io.github.ninock.pocketlauncher.data

import android.database.sqlite.SQLiteAccessPermException
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.database.sqlite.SQLiteOutOfMemoryException
import android.database.sqlite.SQLiteReadOnlyDatabaseException
import android.database.sqlite.SQLiteTableLockedException
import org.junit.Assert.assertEquals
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

    @Test fun permissionAndMemoryFailures_arePassing() {
        assertFalse(unreadable(SQLiteAccessPermException()))
        assertFalse(unreadable(SQLiteOutOfMemoryException()))
    }

    @Test fun aPassingCauseBeatsAnUnreadableOne_inTheSameChain() {
        // A corrupt-looking failure caused by a full disk is still the disk's: the file must not be moved aside.
        assertFalse(unreadable(SQLiteDatabaseCorruptException("page 3").apply { initCause(java.io.IOException("no space")) }))
    }

    @Test fun anUnreadableError_isReturnedAsItIs() {
        val e = LayoutDecodeException("bad row")
        assertSame(e, classifyReadFailure(e))
    }

    @Test fun aDeepUnreadableCause_makesTheWrapperUnreadable_keepingBothInTheMessage() {
        val inner = LayoutDecodeException("bad row")
        val wrapped = classifyReadFailure(RuntimeException("while reading", IllegalArgumentException("x", inner)))
        assertTrue(wrapped is LayoutUnreadableException)
        assertEquals("The layout database can't be read: while reading", wrapped.message)
        assertTrue("the original is kept as the cause", wrapped.cause is RuntimeException)
    }

    /** [depth] plain wrappers around [root], the outermost returned. */
    private fun wrapped(depth: Int, root: Throwable): Exception {
        var e: Throwable = root
        repeat(depth) { e = RuntimeException("wrapper", e) }
        return e as Exception
    }

    @Test fun onlyTheFirstEightCausesAreLookedAt() {
        // The root is the 8th throwable of its chain: seen. One more wrapper and it is the 9th: not looked at.
        assertTrue(unreadable(wrapped(7, SQLiteDatabaseCorruptException())))
        val ninth = wrapped(8, SQLiteDatabaseCorruptException())
        assertSame("beyond the limit it reads as a passing problem", ninth, classifyReadFailure(ninth))
    }

    @Test fun aChainThatLoopsBackOnItself_isStillClassified() {
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)
        assertSame(a, classifyReadFailure(a))
        val full = SQLiteFullException()
        val c = RuntimeException("c", full)
        full.initCause(c)
        assertFalse(unreadable(c))
    }
}
