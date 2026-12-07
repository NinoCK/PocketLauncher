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

    @Test fun pruning_keepsAnEventExactlyAtTheEdgeOfTheLookback_andDropsOneMillisecondOlder() {
        val resumes = SystemResumes(lookbackMillis = 100)
        resumes.add(UsageEvent("a", 99))
        resumes.add(UsageEvent("b", 100))
        resumes.prune(nowMillis = 200)
        assertEquals(listOf(UsageEvent("b", 100)), resumes.all())
    }

    @Test fun pruning_canForgetEverything_andNothingToPruneIsFine() {
        val resumes = SystemResumes(lookbackMillis = 100)
        resumes.prune(nowMillis = 1_000)
        assertEquals(emptyList<UsageEvent>(), resumes.all())
        resumes.add(UsageEvent("a", 10))
        resumes.add(UsageEvent("b", 20))
        resumes.prune(nowMillis = 1_000)
        assertEquals(emptyList<UsageEvent>(), resumes.all())
    }

    @Test fun twoPackagesResumedAtTheSameMoment_areBothKept_inPackageOrder() {
        val resumes = SystemResumes()
        resumes.add(UsageEvent("b", 10))
        resumes.add(UsageEvent("a", 10))
        assertEquals(listOf(UsageEvent("a", 10), UsageEvent("b", 10)), resumes.all())
    }

    @Test fun exactlyTheCap_dropsNothing_andOneMoreDropsTheOldest() {
        val resumes = SystemResumes(maxEvents = 3)
        (1L..3).forEach { resumes.add(UsageEvent("a", it)) }
        assertEquals(listOf(1L, 2L, 3L), resumes.all().map { it.atMillis })
        resumes.add(UsageEvent("a", 4))
        assertEquals(listOf(2L, 3L, 4L), resumes.all().map { it.atMillis })
    }

    @Test fun anEventOlderThanEverythingKept_isTheOneDroppedWhenFull() {
        val resumes = SystemResumes(maxEvents = 2)
        resumes.add(UsageEvent("a", 10))
        resumes.add(UsageEvent("a", 20))
        resumes.add(UsageEvent("a", 5))
        assertEquals(listOf(10L, 20L), resumes.all().map { it.atMillis })
    }

    @Test fun aRepeatedEventWhenFull_dropsNothing() {
        val resumes = SystemResumes(maxEvents = 2)
        resumes.add(UsageEvent("a", 10))
        resumes.add(UsageEvent("a", 20))
        resumes.add(UsageEvent("a", 20))
        assertEquals(listOf(10L, 20L), resumes.all().map { it.atMillis })
    }

    @Test fun clear_forgetsEverything() {
        val resumes = SystemResumes()
        resumes.add(UsageEvent("a", 10))
        resumes.clear()
        assertEquals(emptyList<UsageEvent>(), resumes.all())
        assertEquals(emptyList<UsageEvent>(), resumes.latestPerPackage())
    }

    @Test fun latestPerPackage_isTheNewestOfEach_notTheLastAdded() {
        val resumes = SystemResumes()
        resumes.add(UsageEvent("a", 9))
        resumes.add(UsageEvent("a", 3))
        assertEquals(listOf(UsageEvent("a", 9)), resumes.latestPerPackage())
    }

    @Test fun theDefaults_areAWeekAndFiveThousandEvents() {
        assertEquals(7L * 24 * 60 * 60 * 1000, SystemResumes.LOOKBACK_MILLIS)
        assertEquals(5_000, SystemResumes.MAX_EVENTS)
    }
}
