package io.github.ninock.pocketlauncher.core.usage

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentsTest {
    private fun e(pkg: String, act: String = "Main", serial: Long = 0, work: Boolean = false) =
        AppEntry(AppKey(pkg, "$pkg.$act", serial), pkg, if (work) ProfileKind.WORK else ProfileKind.PERSONAL, false)
    private val installed = listOf(e("a"), e("b"), e("c"), e("c", "Second"), e("w", serial = 10, work = true))

    @Test fun newestFirst_distinct_limited() {
        val own = listOf(LaunchRecord(installed[0].key, 1), LaunchRecord(installed[1].key, 3), LaunchRecord(installed[0].key, 5))
        assertEquals(listOf(installed[0].key, installed[1].key), recentApps(own, emptyList(), installed, emptySet(), 5))
        assertEquals(listOf(installed[0].key), recentApps(own, emptyList(), installed, emptySet(), 1))
    }

    @Test fun systemEventsMapToPersonalLauncherActivity() {
        val r = recentApps(emptyList(), listOf(UsageEvent("b", 9)), installed, emptySet(), 5)
        assertEquals(listOf(installed[1].key), r)
    }

    @Test fun packageWithSeveralActivities_prefersOneLaunchedByUs_elseFirstInstalled() {
        val own = listOf(LaunchRecord(installed[3].key, 1))
        assertEquals(installed[3].key, recentApps(own, listOf(UsageEvent("c", 9)), installed, emptySet(), 5).first())
        assertEquals(installed[2].key, recentApps(emptyList(), listOf(UsageEvent("c", 9)), installed, emptySet(), 5).first())
    }

    @Test fun excludesOwnAndSearchPackages_andUninstalled() {
        val sys = listOf(UsageEvent("io.github.ninock.pocketlauncher", 9), UsageEvent("com.bestassistant.app", 8), UsageEvent("gone", 7), UsageEvent("a", 1))
        assertEquals(listOf(installed[0].key),
            recentApps(emptyList(), sys, installed, setOf("io.github.ninock.pocketlauncher", "com.bestassistant.app"), 5))
    }

    @Test fun ownLaunchOfUninstalledAppIsDropped() {
        assertEquals(emptyList<AppKey>(), recentApps(listOf(LaunchRecord(AppKey("gone", "gone.Main", 0), 1)), emptyList(), installed, emptySet(), 5))
    }

    @Test fun workLaunchesComeOnlyFromOwnRecord() {
        val own = listOf(LaunchRecord(installed[4].key, 2))
        assertEquals(listOf(installed[4].key), recentApps(own, listOf(UsageEvent("w", 9)), installed, emptySet(), 5))
    }

    @Test fun anInstalledApp_isLeftOutWhenItsPackageIsExcluded_ownLaunchesToo() {
        val own = listOf(LaunchRecord(installed[0].key, 5), LaunchRecord(installed[1].key, 3))
        assertEquals(listOf(installed[1].key), recentApps(own, listOf(UsageEvent("a", 9)), installed, setOf("a"), 5))
    }

    @Test fun excludingAPackage_leavesOutEveryActivityOfIt() {
        val own = listOf(LaunchRecord(installed[3].key, 5))
        assertEquals(listOf(installed[0].key), recentApps(own, listOf(UsageEvent("a", 1)), installed, setOf("c"), 5))
    }

    @Test fun ownAndSystemRecordsOfOneApp_makeOneEntry_atTheNewestOfThem() {
        val own = listOf(LaunchRecord(installed[0].key, 2), LaunchRecord(installed[1].key, 5))
        val system = listOf(UsageEvent("a", 8), UsageEvent("b", 1))
        assertEquals(listOf(installed[0].key, installed[1].key), recentApps(own, system, installed, emptySet(), 5))
    }

    @Test fun aLimitOfZero_isEmpty_andNothingAtAllIsEmpty() {
        val own = listOf(LaunchRecord(installed[0].key, 1))
        assertEquals(emptyList<AppKey>(), recentApps(own, emptyList(), installed, emptySet(), 0))
        assertEquals(emptyList<AppKey>(), recentApps(emptyList(), emptyList(), installed, emptySet(), 5))
    }

    @Test fun twoRecordsAtTheSameMoment_keepTheirOrder_ownBeforeSystem() {
        val own = listOf(LaunchRecord(installed[1].key, 4))
        assertEquals(listOf(installed[1].key, installed[0].key), recentApps(own, listOf(UsageEvent("a", 4)), installed, emptySet(), 5))
    }

    @Test fun systemEvents_ofAPackageInstalledOnlyInTheWorkProfile_mapToNothing() {
        assertEquals(emptyList<AppKey>(), recentApps(emptyList(), listOf(UsageEvent("w", 9)), installed, emptySet(), 5))
    }
}
