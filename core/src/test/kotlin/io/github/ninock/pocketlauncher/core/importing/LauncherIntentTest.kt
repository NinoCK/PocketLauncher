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

    @Test fun opensApp_needsMainOrNoAction_noData_andAPackage() {
        assertTrue(LauncherIntent.parse("#Intent;package=a.b;end")!!.opensApp)
        assertTrue(LauncherIntent.parse("#Intent;action=android.intent.action.MAIN;package=a.b;end")!!.opensApp)
        assertFalse(LauncherIntent.parse("#Intent;action=android.intent.action.VIEW;package=a.b;end")!!.opensApp)
        assertFalse(LauncherIntent.parse("#Intent;action=android.intent.action.MAIN;end")!!.opensApp)
        assertFalse(LauncherIntent.parse("#Intent;end")!!.opensApp)
        // Data turns even a MAIN intent into something else than the launcher icon.
        assertFalse(LauncherIntent.parse("content://x/1#Intent;action=android.intent.action.MAIN;package=a.b;end")!!.opensApp)
        assertFalse(LauncherIntent(action = null, hasData = true, packageName = "a.b").opensApp)
    }

    @Test fun targetPackage_isTheComponentsBeforeThePackageAttribute() {
        assertEquals("a.b", LauncherIntent.parse("#Intent;package=x.y;component=a.b/.C;end")!!.targetPackage)
        assertEquals("x.y", LauncherIntent.parse("#Intent;package=x.y;end")!!.targetPackage)
        assertNull(LauncherIntent.parse("#Intent;end")!!.targetPackage)
        // A component that doesn't parse is no component: the package attribute is what is left.
        val broken = LauncherIntent.parse("#Intent;package=x.y;component=nonsense;end")!!
        assertNull(broken.component)
        assertEquals("x.y", broken.targetPackage)
    }

    @Test fun anEmptyPackage_isNoPackage() {
        val intent = LauncherIntent.parse("#Intent;package=;component=a.b/.C;end")!!
        assertNull(intent.packageName)
        assertEquals("a.b", intent.targetPackage)
        assertNull(LauncherIntent.parse("#Intent;package=;end")!!.targetPackage)
    }

    @Test fun repeatedParts_lastWinsForAttributes_firstForExtras_categoriesAdd() {
        val intent = LauncherIntent.parse(
            "#Intent;action=a.one;action=a.two;package=p.one;package=p.two;component=p.x/.A;component=p.y/.B;" +
                "category=c.one;category=c.two;category=c.one;S.k=first;S.k=second;end",
        )!!
        assertEquals("a.two", intent.action)
        assertEquals("p.two", intent.packageName)
        assertEquals(ComponentRef("p.y", "p.y.B"), intent.component)
        assertEquals(setOf("c.one", "c.two"), intent.categories)
        assertEquals(mapOf("k" to "first"), intent.stringExtras)
    }

    @Test fun aLaterBadComponent_replacesAnEarlierGoodOne() {
        // The last component= part is the one that counts, even when it doesn't parse.
        assertNull(LauncherIntent.parse("#Intent;component=a.b/.C;component=garbage;end")!!.component)
    }

    @Test fun shortcutId_emptyOrAbsent_isNull_andOnlyStringExtrasCount() {
        assertNull(LauncherIntent.parse("#Intent;package=a.b;S.shortcut_id=;end")!!.shortcutId)
        assertNull(LauncherIntent.parse("#Intent;package=a.b;S.other=x;end")!!.shortcutId)
        // An extra of another type (i. for an int, B. for a boolean) is not read, and the key is case-sensitive.
        assertNull(LauncherIntent.parse("#Intent;package=a.b;i.shortcut_id=5;B.shortcut_id=true;s.shortcut_id=x;end")!!.shortcutId)
        assertEquals("id", LauncherIntent.parse("#Intent;package=a.b;S.shortcut_id=id;end")!!.shortcutId)
    }

    @Test fun keysAndValues_arePercentDecoded() {
        val intent = LauncherIntent.parse("#Intent;p%61ckage=a%2Eb;action=x%3Dy;category=c%3Bd;S.k%20ey=v%20al;end")!!
        assertEquals("a.b", intent.packageName)
        assertEquals("x=y", intent.action)
        assertEquals(setOf("c;d"), intent.categories)
        assertEquals(mapOf("k ey" to "v al"), intent.stringExtras)
    }

    @Test fun anEqualsSignInAValue_staysInTheValue() {
        assertEquals("a=b", LauncherIntent.parse("#Intent;package=p.q;S.shortcut_id=a=b;end")!!.shortcutId)
    }

    @Test fun lengthLimit_isInclusive() {
        val prefix = "#Intent;package=a.b;S.x="
        val atLimit = prefix + "y".repeat(LauncherIntent.MAX_LENGTH - prefix.length - ";end".length) + ";end"
        assertEquals(LauncherIntent.MAX_LENGTH, atLimit.length)
        assertEquals("a.b", LauncherIntent.parse(atLimit)!!.targetPackage)
        assertNull(LauncherIntent.parse(atLimit + "x"))
    }

    @Test fun endMustBeTheWholeToken() {
        val intent = LauncherIntent.parse("#Intent;ending=1;S.endx=2;package=a.b;end")!!
        assertEquals("a.b", intent.targetPackage)
        assertEquals(mapOf("endx" to "2"), intent.stringExtras)
    }

    @Test fun theFirstMarker_splitsDataFromParts() {
        // A second marker inside the parts is just a token without a name.
        val intent = LauncherIntent.parse("#Intent;package=a.b;#Intent;package=c.d;end")!!
        assertEquals("c.d", intent.packageName)
        assertFalse(intent.hasData)
    }

    @Test fun percentDecode_escapesAtTheEdges() {
        assertEquals("A", percentDecode("%41"))
        assertEquals("AB", percentDecode("%41%42"))
        assertEquals("a%4", percentDecode("a%4"))
        assertEquals("%4z", percentDecode("%4z"))
        assertEquals("%z4", percentDecode("%z4"))
        assertEquals("%A", percentDecode("%%41"))
        assertEquals("%", percentDecode("%"))
        assertEquals("%%", percentDecode("%%"))
    }

    @Test fun percentDecode_lowercaseHex_andNonAsciiTextAround() {
        assertEquals("é", percentDecode("%c3%a9"))
        assertEquals("A😀", percentDecode("%41😀"))
        assertEquals("α%2", percentDecode("α%2"))
    }

    @Test fun percentDecode_aLoneSurrogateOrBrokenUtf8_becomesAReplacement() {
        assertEquals("A?", percentDecode("%41\uD83D"))
        assertEquals("�", percentDecode("%C3"))
    }

    @Test fun componentParsing_trimsAndExpands() {
        assertEquals(ComponentRef("a.b", "a.b.C"), ComponentRef.parse(" a.b / .C "))
        assertEquals(ComponentRef("a.b", "a.b.C.D"), ComponentRef.parse("a.b/.C.D"))
        // A class without a dot is kept as written, not read as inside the package.
        assertEquals(ComponentRef("a.b", "C"), ComponentRef.parse("a.b/C"))
    }

    @Test fun componentParsing_blankOrMissingHalves_areNull() {
        assertNull(ComponentRef.parse(""))
        assertNull(ComponentRef.parse("/"))
        assertNull(ComponentRef.parse(" /x"))
        assertNull(ComponentRef.parse("a/ "))
        assertNull(ComponentRef.parse("a/b/"))
        assertNull(ComponentRef.parse("/a/b"))
    }

    @Test fun componentParsing_aBareDotClass_isTheDotPastedOnThePackage() {
        // Nothing real writes it; it only has to not crash, and it matches no installed activity.
        assertEquals(ComponentRef("a.b", "a.b."), ComponentRef.parse("a.b/."))
    }
}
