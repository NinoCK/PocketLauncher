package io.github.ninock.pocketlauncher.core.usage

import io.github.ninock.pocketlauncher.core.apps.AppEntry
import io.github.ninock.pocketlauncher.core.apps.AppKey
import io.github.ninock.pocketlauncher.core.apps.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchCountsTest {
    private fun entry(pkg: String, activity: String = "Main", work: Boolean = false) =
        AppEntry(AppKey(pkg, activity, if (work) 10 else 0), pkg, if (work) ProfileKind.WORK else ProfileKind.PERSONAL, false)

    private val mail = entry("mail")
    private val maps = entry("maps")
    private val camera = entry("camera")
    private val cameraVideo = entry("camera", "Video")
    private val workMail = entry("mail", work = true)
    private val installed = listOf(mail, maps, camera, cameraVideo, workMail)

    private fun launches(vararg keys: AppKey) = keys.mapIndexed { i, key -> LaunchRecord(key, i.toLong()) }

    @Test fun ownLaunchesCounted_uninstalledLeftOut() {
        val own = launches(mail.key, maps.key, mail.key, AppKey("gone", "Main", 0), workMail.key)
        assertEquals(mapOf(mail.key to 2, maps.key to 1, workMail.key to 1), launchCounts(own, emptyMap(), installed))
    }

    @Test fun eachAppGetsTheLargerCount_systemCountsToAPersonalEntry() {
        val own = launches(mail.key, mail.key, mail.key, cameraVideo.key)
        val system = mapOf("mail" to 2, "maps" to 4, "camera" to 6, "work.only" to 9)
        val counts = launchCounts(own, system, installed + entry("work.only", work = true))
        // mail: 3 from here beats the system's 2; maps: the system's 4; camera: to the activity launched from here.
        assertEquals(mapOf(mail.key to 3, maps.key to 4, cameraVideo.key to 6), counts)
    }

    @Test fun systemOnly_toTheFirstPersonalEntry() {
        assertEquals(mapOf(camera.key to 2), launchCounts(emptyList(), mapOf("camera" to 2), installed))
    }

    @Test fun tally_screensOfOneAppAreOneArrival_homeInBetweenMakesTwo() {
        val tally = ForegroundTally(ownPackage = "launcher")
        tally.onResume("mail", 1)
        tally.onResume("mail", 2)
        tally.onResume("maps", 3)
        tally.onResume("launcher", 4)
        tally.onResume("maps", 5)
        tally.onResume("mail", 6)
        assertEquals(mapOf("mail" to 2, "maps" to 2), tally.counts())
    }

    @Test fun tally_overlappingReadsAreNotCountedTwice() {
        val tally = ForegroundTally(ownPackage = "launcher")
        tally.onResume("mail", 10)
        tally.onResume("launcher", 20)
        // The next read starts a little before the last one ended.
        tally.onResume("mail", 10)
        tally.onResume("launcher", 20)
        tally.onResume("mail", 30)
        assertEquals(mapOf("mail" to 2), tally.counts())
    }

    @Test fun tally_forgetsWhatLeftTheWindow_andEverythingOnClear() {
        val tally = ForegroundTally(ownPackage = "launcher")
        tally.onResume("mail", 1)
        tally.onResume("maps", 2)
        tally.onResume("mail", 3)
        tally.forgetBefore(2)
        assertEquals(mapOf("mail" to 1, "maps" to 1), tally.counts())
        tally.forgetBefore(3)
        assertEquals(mapOf("mail" to 1), tally.counts())
        tally.clear()
        assertEquals(emptyMap<String, Int>(), tally.counts())
        // After a clear, earlier times count again (a new read of the window).
        tally.onResume("maps", 2)
        assertEquals(mapOf("maps" to 1), tally.counts())
    }
}
