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

    @Test fun resumes_atTheStoredStep() {
        OnboardingStep.entries.filter { it != OnboardingStep.HOME_APP }.forEach { stored ->
            assertEquals(stored, resumeStep(stored, roleHeld = false))
            assertEquals(stored, resumeStep(stored, roleHeld = true))
        }
        // The owner's bug: the role was granted in the setup screen, and home came up. Not the welcome again.
        assertEquals(OnboardingStep.HOME_APP, resumeStep(OnboardingStep.HOME_APP, roleHeld = false))
    }

    @Test fun resumingOnTheHomeAppStep_withTheRoleNowHeld_movesOn() {
        assertEquals(OnboardingStep.USAGE_ACCESS, resumeStep(OnboardingStep.HOME_APP, roleHeld = true))
    }

    @Test fun theRoleGrantedOnTheHomeAppStep_advancesIt() {
        assertEquals(OnboardingStep.USAGE_ACCESS, stepAfterRoleCheck(OnboardingStep.HOME_APP, wasHeld = false, held = true))
        // Not granted (declined, or still being asked): the step stays.
        assertEquals(OnboardingStep.HOME_APP, stepAfterRoleCheck(OnboardingStep.HOME_APP, wasHeld = false, held = false))
        // Held already when the step came up (it reads as done, with Next), or held throughout: no jump, so Back
        // from usage access can still show it.
        assertEquals(OnboardingStep.HOME_APP, stepAfterRoleCheck(OnboardingStep.HOME_APP, wasHeld = true, held = true))
        // Lost meanwhile (another home app chosen in the system's settings): the step stays.
        assertEquals(OnboardingStep.HOME_APP, stepAfterRoleCheck(OnboardingStep.HOME_APP, wasHeld = true, held = false))
    }

    @Test fun theRoleGrantedOnAnotherStep_changesNothing() {
        listOf(OnboardingStep.WELCOME, OnboardingStep.USAGE_ACCESS, OnboardingStep.DONE).forEach { step ->
            assertEquals(step, stepAfterRoleCheck(step, wasHeld = false, held = true))
        }
    }

    @Test fun aWholeFlow_acrossTheTwoSurfaces() {
        // The setup screen: the welcome, then the home-app step, both stored.
        var stored = resumeStep(OnboardingStep.WELCOME, roleHeld = false)
        stored = stored.next!!
        assertEquals(OnboardingStep.HOME_APP, stored)
        // The role is granted; the system brings home up, which opens the flow from the stored step.
        assertTrue(setupHandsOver(done = false, roleHeld = true))
        val onHome = resumeStep(stored, roleHeld = true)
        assertEquals(OnboardingStep.USAGE_ACCESS, onHome)
        // Back on home still reaches the home-app step, which reads as done, and Next leads on again.
        assertEquals(OnboardingStep.HOME_APP, onHome.previous)
        assertEquals(OnboardingStep.HOME_APP, stepAfterRoleCheck(OnboardingStep.HOME_APP, wasHeld = true, held = true))
    }

    @Test fun theSetupScreen_handsOver_onlyAnUnfinishedFlow_onceTheRoleIsHeld() {
        assertTrue(setupHandsOver(done = false, roleHeld = true))
        assertFalse("still asking for the role", setupHandsOver(done = false, roleHeld = false))
        assertFalse("finished: the setup screen shows its own page", setupHandsOver(done = true, roleHeld = true))
        assertFalse("not before the flag has loaded", setupHandsOver(done = null, roleHeld = true))
    }
}
