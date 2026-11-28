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
