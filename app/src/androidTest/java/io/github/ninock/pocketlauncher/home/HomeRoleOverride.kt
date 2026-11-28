package io.github.ninock.pocketlauncher.home

import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Answers "does PocketLauncher hold the home role?" with [held] for the length of a test, whatever the phone's real home
 * app is, and gives the question back to the system afterwards, whatever happened. [grant] stands for the user
 * granting it in the system's role screen meanwhile. Put it outside the activity rule, so the activity's start sees it.
 */
class HomeRoleOverride(private val held: Boolean) : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            HomeRole.heldForTests = held
            try {
                base.evaluate()
            } finally {
                HomeRole.heldForTests = null
            }
        }
    }

    /** The user granted the role (the system's answer from now on). */
    fun grant() {
        HomeRole.heldForTests = true
    }
}
