package io.github.ninock.pocketlauncher.core.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppKeyTest {
    @Test fun roundTrips() {
        val k = AppKey("com.a", "com.a.Main", 10)
        assertEquals("com.a/com.a.Main#10", k.flatten())
        assertEquals(k, AppKey.parse(k.flatten()))
    }

    @Test fun malformedIsNull() {
        listOf("", "com.a", "com.a/Main", "com.a/Main#x", "/Main#0").forEach { assertNull(AppKey.parse(it)) }
    }
}
