package io.github.ninock.pocketlauncher.core.onboarding

/** The first-run flow's steps, in order (spec §5.1): a welcome, the home role, optional usage access, and done. */
enum class OnboardingStep {
    WELCOME,
    HOME_APP,
    USAGE_ACCESS,
    DONE,
    ;

    /** The step after this one; [DONE] has none. */
    val next: OnboardingStep? get() = entries.getOrNull(ordinal + 1)

    /** The step before this one; [WELCOME] has none. */
    val previous: OnboardingStep? get() = entries.getOrNull(ordinal - 1)

    /** How far along the flow this step is, 1/4 for the first to 1 for the last. */
    val progress: Float get() = (ordinal + 1f) / entries.size

    companion object {
        /** The step a saved name stands for; the first step for a name this version doesn't know. */
        fun parse(name: String?): OnboardingStep = entries.firstOrNull { it.name == name } ?: WELCOME
    }
}

/**
 * What a step shows for its permission: the home role, or usage access. [granted] is the system's answer (null while
 * it hasn't answered yet); a step whose permission is already given reads as done and only offers to go on.
 */
enum class GrantState { CHECKING, NEEDED, DONE }

/**
 * Leaving [step] (to the next one, or skipping the rest) without the home role, the user has declined it: the in-home
 * prompt, the "Just once" safety, mustn't ask again at once.
 */
fun declinesHomeRole(step: OnboardingStep, roleHeld: Boolean): Boolean = step == OnboardingStep.HOME_APP && !roleHeld

fun grantState(granted: Boolean?): GrantState = when (granted) {
    null -> GrantState.CHECKING
    true -> GrantState.DONE
    false -> GrantState.NEEDED
}

/**
 * Whether the first-run flow shows on home: once, until it is finished or skipped ([done]), and only once the
 * stored flag is known (null), so it never flashes for someone who already went through it.
 */
fun showOnboarding(done: Boolean?): Boolean = done == false

/**
 * The step a surface (home's layer, or the setup screen) opens the flow at, from the one [stored] step both of them
 * read and write. A stored home-app step whose role is now held ([roleHeld]) moves on by itself: the user granted the
 * role and came back, or was brought back, to a new window, task or process.
 */
fun resumeStep(stored: OnboardingStep, roleHeld: Boolean): OnboardingStep =
    if (stored == OnboardingStep.HOME_APP && roleHeld) stored.next ?: stored else stored

/**
 * The step after the system's answer about the home role changed from [wasHeld] to [held] while [step] shows. The
 * role granted on the home-app step (the request's answer, or a check on resume) moves the flow on by itself; any
 * other change, and the role already held when the step came up, leave the step as it is (it then reads as done).
 */
fun stepAfterRoleCheck(step: OnboardingStep, wasHeld: Boolean, held: Boolean): OnboardingStep =
    if (step == OnboardingStep.HOME_APP && held && !wasHeld) step.next ?: step else step

/**
 * Whether the setup screen hands its flow over to home: once PocketLauncher holds the home role, home is where an
 * unfinished flow ([done] false) goes on, at the stored step, so it never starts over there.
 */
fun setupHandsOver(done: Boolean?, roleHeld: Boolean): Boolean = done == false && roleHeld
