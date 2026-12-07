package io.github.ninock.pocketlauncher.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.MotionScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner's "calmer, but equally fast" (batch I, change 7): every spring the app uses is calm (no overshoot anyone
 * sees) and about as quick as the 1.0 spring it replaced, which was Material's Expressive scheme or a plain
 * critically damped spring.
 */
class MotionTest {
    private val expressive = MotionScheme.expressive()

    /** Each of the app's roles, and the spring it had in 1.0. */
    private val roles: Map<String, Pair<FiniteAnimationSpec<Float>, FiniteAnimationSpec<Float>>> = mapOf(
        "spatial" to (Motion.spatial<Float>() to expressive.defaultSpatialSpec()),
        "fast spatial" to (Motion.fastSpatial<Float>() to expressive.fastSpatialSpec()),
        "slow spatial" to (Motion.slowSpatial<Float>() to expressive.slowSpatialSpec()),
        "sheet" to (Motion.sheet<Float>() to expressive.defaultSpatialSpec()),
        "edit enter" to (Motion.editEnter<Float>() to expressive.defaultSpatialSpec()),
        "edit leave" to (Motion.editLeave<Float>() to spring(Spring.DampingRatioNoBouncy, 380f * 1.6f)),
        "folder open" to (Motion.folderOpen<Float>() to expressive.defaultSpatialSpec()),
        "folder close" to (Motion.folderClose<Float>() to expressive.fastSpatialSpec()),
        "menu open" to (Motion.menuOpen<Float>() to expressive.defaultSpatialSpec()),
        "menu resize" to (Motion.menuResize<Float>() to expressive.fastSpatialSpec()),
        "drag flight" to (Motion.dragFlight<Float>() to expressive.defaultSpatialSpec()),
        "drag lift" to (Motion.dragLift<Float>() to expressive.fastSpatialSpec()),
        "drag highlight" to (Motion.dragHighlight<Float>() to spring()),
        "drag vanish" to (Motion.dragVanish<Float>() to spring()),
        "press" to (Motion.press<Float>() to expressive.fastSpatialSpec()),
        "stack settle" to (Motion.stackSettle<Float>() to expressive.defaultSpatialSpec()),
    )

    private fun FiniteAnimationSpec<Float>.response(): SpringResponse {
        val spring = this as? SpringSpec<Float> ?: error("$this is not a spring")
        return SpringResponse(spring.dampingRatio, spring.stiffness)
    }

    @Test fun theThemesSchemeIsMaterialsStandardOne() {
        val standard = MotionScheme.standard()
        assertEquals(standard.defaultSpatialSpec<Float>(), Motion.scheme.defaultSpatialSpec<Float>())
        assertEquals(standard.fastSpatialSpec<Float>(), Motion.scheme.fastSpatialSpec<Float>())
        assertEquals(standard.slowSpatialSpec<Float>(), Motion.scheme.slowSpatialSpec<Float>())
        assertEquals(standard.defaultEffectsSpec<Float>(), Motion.scheme.defaultEffectsSpec<Float>())
    }

    @Test fun noSpringOvershootsVisibly() {
        for ((name, specs) in roles) {
            val spring = specs.first as SpringSpec<Float>
            assertTrue("$name is damped ${spring.dampingRatio}", spring.dampingRatio >= 0.9f)
            val overshoot = specs.first.response().overshoot()
            assertTrue("$name overshoots by ${overshoot * 100} %", overshoot < 0.005)
        }
    }

    @Test fun everyRoleIsAboutAsQuickAsIn1_0_neverSlower() {
        for ((name, specs) in roles) {
            val now = specs.first.response()
            val before = specs.second.response()
            // Nearly there (90 % of the way): no later than 1.0 by more than 15 %, and not so much sooner it turns abrupt.
            val arrives = now.msTo(0.9) / before.msTo(0.9)
            assertTrue("$name reaches 90 % at ${arrives}× 1.0's time", arrives in 0.75..1.15)
            // Settled (within 2 %): no later than 1.0 by more than 10 %; a bounce that is gone settles sooner.
            val settles = now.settleMs() / before.settleMs()
            assertTrue("$name settles at ${settles}× 1.0's time", settles <= 1.1)
        }
    }

    @Test fun effectsAreCriticallyDampedAndShort() {
        for (effect in listOf(Motion.effects<Float>(), Motion.fastEffects<Float>(), Motion.dragVanish<Float>())) {
            val spring = effect as SpringSpec<Float>
            assertEquals(1f, spring.dampingRatio)
            assertTrue("an effect settles within 200 ms", effect.response().settleMs() < 200.0)
        }
    }

    @Test fun theResponseMaths_matchesKnownSprings() {
        // An underdamped spring overshoots by exp(-πζ / √(1 − ζ²)): about 9.5 % at 0.6.
        assertEquals(0.0948, SpringResponse(0.6f, 800f).overshoot(), 0.001)
        // Critically and over damped springs never overshoot, and a stiffer spring is quicker.
        assertEquals(0.0, SpringResponse(1f, 400f).overshoot(), 1e-9)
        assertEquals(0.0, SpringResponse(1.5f, 400f).overshoot(), 1e-9)
        assertTrue(SpringResponse(1f, 1600f).msTo(0.9) < SpringResponse(1f, 400f).msTo(0.9))
        // Critically damped: x(t) = 1 − e^(−ωt)(1 + ωt) reaches 90 % at ωt ≈ 3.89.
        assertEquals(3.89 / 20.0 * 1000.0, SpringResponse(1f, 400f).msTo(0.9), 0.5)
    }
}
