package io.github.ninock.pocketlauncher.core.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIntentTest {
    @Test fun appIntent() {
        val intent = LauncherIntent.parse(
            "#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;launchFlags=0x10200000;" +
                "component=com.android.chrome/com.google.android.apps.chrome.Main;end",
        )!!
        assertEquals(LauncherIntent.ACTION_MAIN, intent.action)
        assertEquals(setOf("android.intent.category.LAUNCHER"), intent.categories)
        assertEquals(ComponentRef("com.android.chrome", "com.google.android.apps.chrome.Main"), intent.component)
        assertEquals("com.android.chrome", intent.targetPackage)
        assertTrue(intent.opensApp)
        assertNull(intent.shortcutId)
    }

    @Test fun shortComponent_isExpanded() {
        val intent = LauncherIntent.parse("#Intent;component=org.example/.ui.Main;end")!!
        assertEquals(ComponentRef("org.example", "org.example.ui.Main"), intent.component)
        assertTrue(intent.opensApp)
    }

    @Test fun deepShortcut_withAnEncodedId() {
        val intent = LauncherIntent.parse(
            "#Intent;action=android.intent.action.MAIN;category=com.android.launcher3.DEEP_SHORTCUT;launchFlags=0x10200000;" +
                "package=com.google.android.gm;S.shortcut_id=compose%3Bnew%20mail%2F%CE%B1;end",
        )!!
        assertEquals("com.google.android.gm", intent.targetPackage)
        assertNull(intent.component)
        assertEquals("compose;new mail/α", intent.shortcutId)
    }

    @Test fun dataBeforeTheMarker_isNotAnApp() {
        val link = LauncherIntent.parse("https://example.org/a#Intent;action=android.intent.action.VIEW;package=com.android.chrome;end")!!
        assertTrue(link.hasData)
        assertFalse(link.opensApp)
        val scheme = LauncherIntent.parse("intent://example.org#Intent;scheme=https;package=com.android.chrome;end")!!
        assertTrue(scheme.hasData)
        val none = LauncherIntent.parse("intent:#Intent;action=android.intent.action.MAIN;package=org.example;end")!!
        assertFalse(none.hasData)
        assertTrue(none.opensApp)
    }

    @Test fun otherActions_areNotApps() {
        val call = LauncherIntent.parse("#Intent;action=android.intent.action.CALL;component=com.android.phone/.Call;end")!!
        assertFalse(call.opensApp)
        // No package at all.
        assertFalse(LauncherIntent.parse("#Intent;action=android.intent.action.MAIN;end")!!.opensApp)
    }

    @Test fun bareUri_isAView() {
        val intent = LauncherIntent.parse("tel:123")!!
        assertEquals(LauncherIntent.ACTION_VIEW, intent.action)
        assertTrue(intent.hasData)
        assertFalse(intent.opensApp)
    }

    @Test fun nothingAfterEnd_andJunkTokens_areIgnored() {
        val intent = LauncherIntent.parse("#Intent;;=x;novalue;package=a.b;end;package=c.d;")!!
        assertEquals("a.b", intent.targetPackage)
        assertEquals("a.b", LauncherIntent.parse("#Intent;package=a.b")!!.targetPackage)
    }

    @Test fun blankOrOverlong_isNull() {
        assertNull(LauncherIntent.parse(""))
        assertNull(LauncherIntent.parse("   "))
        assertNull(LauncherIntent.parse("#Intent;package=a.b;S.x=" + "y".repeat(LauncherIntent.MAX_LENGTH) + ";end"))
    }

    @Test fun malformedEscapes_stayAsTheyAre() {
        assertEquals("100%", percentDecode("100%"))
        assertEquals("%zz and %4", percentDecode("%zz and %4"))
        assertEquals("a+b", percentDecode("a+b"))
        assertEquals("é", percentDecode("%C3%A9"))
    }

    @Test fun componentParsing() {
        assertEquals(ComponentRef("a.b", "a.b.C"), ComponentRef.parse("a.b/a.b.C"))
        assertEquals(ComponentRef("a.b", "a.b.C"), ComponentRef.parse("a.b/.C"))
        assertEquals("a.b/a.b.C", ComponentRef.parse("a.b/.C")!!.flatten())
        assertNull(ComponentRef.parse("a.b"))
        assertNull(ComponentRef.parse("/a.b.C"))
        assertNull(ComponentRef.parse("a.b/"))
        assertNull(ComponentRef.parse("a/b/c"))
    }
}
