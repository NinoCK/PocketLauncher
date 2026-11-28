package io.github.ninock.pocketlauncher.core.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {
    @Test fun steps_goForwardAndBack_inOrder() {
        assertEquals(OnboardingStep.HOME_APP, OnboardingStep.WELCOME.next)
        assertEquals(OnboardingStep.USAGE_ACCESS, OnboardingStep.HOME_APP.next)
        assertEquals(OnboardingStep.DONE, OnboardingStep.USAGE_ACCESS.next)
        assertNull(OnboardingStep.DONE.next)
        assertNull(OnboardingStep.WELCOME.previous)
        assertEquals(OnboardingStep.USAGE_ACCESS, OnboardingStep.DONE.previous)
    }

    @Test fun progress_risesToOne() {
        val progress = OnboardingStep.entries.map { it.progress }
        assertEquals(progress.sorted(), progress)
        assertEquals(1f, progress.last())
        assertTrue(progress.first() > 0f)
    }

    @Test fun parse_fallsBackToTheFirstStep() {
        assertEquals(OnboardingStep.USAGE_ACCESS, OnboardingStep.parse("USAGE_ACCESS"))
        assertEquals(OnboardingStep.WELCOME, OnboardingStep.parse(null))
        assertEquals(OnboardingStep.WELCOME, OnboardingStep.parse("SOMETHING_NEWER"))
    }

    @Test fun leavingTheHomeAppStep_withoutTheRole_declinesIt() {
        assertTrue(declinesHomeRole(OnboardingStep.HOME_APP, roleHeld = false))
        assertFalse(declinesHomeRole(OnboardingStep.HOME_APP, roleHeld = true))
        // Skipped at the welcome: never asked, so the in-home prompt may still offer it once.
        assertFalse(declinesHomeRole(OnboardingStep.WELCOME, roleHeld = false))
        assertFalse(declinesHomeRole(OnboardingStep.USAGE_ACCESS, roleHeld = false))
    }

    @Test fun aGrantedPermission_readsAsDone() {
        assertEquals(GrantState.DONE, grantState(true))
        assertEquals(GrantState.NEEDED, grantState(false))
        assertEquals(GrantState.CHECKING, grantState(null))
    }

    @Test fun shows_onlyOnceTheFlagIsKnownToBeUnset() {
        assertTrue(showOnboarding(false))
        assertFalse(showOnboarding(true))
        assertFalse("not before the setting has loaded", showOnboarding(null))
    }
}
