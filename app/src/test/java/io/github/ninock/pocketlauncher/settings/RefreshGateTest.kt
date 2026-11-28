package io.github.ninock.pocketlauncher.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** One resumed check for every part of the settings screen that shows it, and none lost to a part that leaves. */
@OptIn(ExperimentalCoroutinesApi::class)
class RefreshGateTest {
    @Test fun partsAskingAtOnce_shareOneRun() = runTest {
        val gate = RefreshGate()
        val release = CompletableDeferred<Unit>()
        var runs = 0
        val first = launch { gate.runOnce { runs++; release.await() } }
        val second = launch { gate.runOnce { runs++ } }
        runCurrent()
        release.complete(Unit)
        first.join()
        second.join()
        assertEquals(1, runs)
        // A later resume runs it again.
        gate.runOnce { runs++ }
        assertEquals(2, runs)
    }

    @Test fun aCancelledRun_isRunAgainByTheNextPart() = runTest {
        val gate = RefreshGate()
        val never = CompletableDeferred<Unit>()
        var started = 0
        var finished = 0
        val leaving = launch { gate.runOnce { started++; never.await(); finished++ } }
        val staying = launch { gate.runOnce { started++; finished++ } }
        runCurrent()
        // The part that started the check leaves the screen mid-check.
        leaving.cancel()
        staying.join()
        assertEquals("the staying part checked again", 2, started)
        assertEquals(1, finished)
        assertTrue(leaving.isCancelled)
    }
}
