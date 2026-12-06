package io.github.ninock.pocketlauncher.core.usage

import org.junit.Assert.assertEquals
import org.junit.Test

class SystemResumesTest {
    @Test fun overlappingReadsKeepOneCopy() {
        val resumes = SystemResumes()
        resumes.add(UsageEvent("a", 10))
        resumes.add(UsageEvent("a", 10))
        assertEquals(1, resumes.all().size)
    }

    @Test fun eventsOlderThanTheLookbackAreForgotten() {
        val resumes = SystemResumes(lookbackMillis = 100)
        resumes.add(UsageEvent("a", 10))
        resumes.add(UsageEvent("b", 150))
        resumes.prune(nowMillis = 200)
        assertEquals(listOf(UsageEvent("b", 150)), resumes.all())
    }

    @Test fun neverMoreThanTheCap_oldestDroppedFirst() {
        val resumes = SystemResumes(maxEvents = 3)
        (1L..10).forEach { resumes.add(UsageEvent("a", it)) }
        assertEquals(listOf(8L, 9L, 10L), resumes.all().map { it.atMillis })
    }

    @Test fun latestPerPackage_byPackageName() {
        val resumes = SystemResumes()
        resumes.add(UsageEvent("b", 5))
        resumes.add(UsageEvent("a", 1))
        resumes.add(UsageEvent("a", 7))
        assertEquals(listOf(UsageEvent("a", 7), UsageEvent("b", 5)), resumes.latestPerPackage())
    }
}
