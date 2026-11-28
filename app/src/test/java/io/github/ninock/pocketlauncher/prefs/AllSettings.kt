package io.github.ninock.pocketlauncher.prefs

/** Every setting declared on [Prefs], found by reflection so a new one is never missed by the tests that use it. */
fun allSettings(): List<Setting<*>> =
    Prefs::class.java.declaredFields.filter { Setting::class.java.isAssignableFrom(it.type) }.map {
        it.isAccessible = true
        it.get(Prefs) as Setting<*>
    }.also { check(it.size >= 13) { "Prefs read by reflection found only ${it.size} settings" } }
