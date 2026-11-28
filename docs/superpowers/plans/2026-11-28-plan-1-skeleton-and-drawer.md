# PocketLauncher Plan 1 — Skeleton and Drawer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** an installable PocketLauncher that can become the default home app. It shows the wallpaper, opens a complete app drawer with a swipe up, and launches apps. It also includes the gesture-arbiter prototype the spec asks for in milestone 1.

**Architecture:**
- **Two modules.** `:core` is pure Kotlin on the JVM and holds every rule that can be tested without Android: app keys, drawer ordering and sections, recents, HOME-press classification, the layer stack and swipe classification. `:app` holds the Android side.
- **One window.** `HomeActivity` hosts a single Compose tree. A `HomeState` holder owns the layer stack and the drawer's progress, and one root gesture modifier decides who owns each touch.
- **The data side** is a small hand-written `AppGraph` that owns the app catalog (`LauncherApps`), the icon cache, the launch log, system usage and settings.

**Tech Stack:** Kotlin 2.4.21, AGP 9.5.3, Gradle 9.9.3, Compose BOM 2026.11.01 (Material 3 1.5 Expressive), DataStore Preferences 1.3.0, coroutines 1.11.0, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-11-28-pocketlauncher-design.md`. This plan covers milestone 1 of §8, plus the drawer features of §5.2 except search and long-press. The roadmap at the end assigns everything else.

## Global Constraints

- **App ID:** `io.github.ninock.pocketlauncher`, with the debug suffix `.debug`. Namespace and root package are `io.github.ninock.pocketlauncher`. `:core`'s package is `io.github.ninock.pocketlauncher.core`.
- **SDK levels:** `minSdk 29`, `targetSdk 36`, compile SDK `release(37) { minorApiLevel = 2 }`, the same as PocketNews.
- **Versions** are copied from `../PocketNews/gradle/libs.versions.toml`: agp 9.5.3, kotlin 2.4.21, composeBom 2026.11.01, activityCompose 1.13.0, coreKtx 1.19.1, lifecycle 2.11.1, datastore 1.3.0, coroutines 1.11.0, junit 4.13.2.
- **Compatibility:** Java/Kotlin target 17 for both modules.
- **License:** `LICENSE` is the MIT text with "Copyright (c) 2026 PocketLauncher Contributors". No dependency may be under a copyleft license.
- **Permissions:** no `INTERNET` permission, now or later. Plan 1's manifest declares only `PACKAGE_USAGE_STATS`; it also carries `<queries>` for MAIN/LAUNCHER and the PocketSearch action (package visibility, not permissions), and `dataExtractionRules` excludes everything from cloud backup and device transfer. Pausing the work profile needs no permission, because the foreground default home app may call `requestQuietModeEnabled`.
- **Home activity:** `singleTask`, `clearTaskOnLaunch`, `stateNotNeeded`, `resumeWhilePausing`, `taskAffinity=""`, `screenOrientation="portrait"`, `windowSoftInputMode="adjustNothing"`.
  - Its `configChanges` is `orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|navigation|layoutDirection`. It never includes `uiMode`, `density`, `fontScale` or `locale`.
- **No new windows:** no `Popup`, `Dialog` or `ModalBottomSheet` inside `HomeActivity`. Everything is drawn in the one Compose tree.
- **Main thread:** no icon rendering, package scans or disk access on the main thread. Debug builds turn on `StrictMode` to flag them.
- **Clean room:** nothing is copied, translated or mirrored from Supernova. Write every file fresh.
- **Build environment** (Git Bash):
  - `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`;
  - `export JAVA_TOOL_OPTIONS="-Djdk.net.unixdomain.tmpdir=C:/Users/Konstantinos/Desktop/Pocket/PocketLauncher/.gradle/uds"`, with that folder created first. Java on Windows makes its local-connection socket files in `%TEMP%`, which the agent sandbox can't write to, so without this every Gradle run fails with "Unable to establish loopback connection". `.gradle/` is git-ignored. Gradle runs inside the sandbox; never disable the sandbox for it.
  - the SDK is at `C:\Users\Konstantinos\AppData\Local\Android\Sdk`, written to `local.properties` as `sdk.dir=C\:\\Users\\Konstantinos\\AppData\\Local\\Android\\Sdk`. `local.properties` is git-ignored.
- **Device steps** need a phone with USB debugging, or an emulator. If `adb devices` lists none, stop and ask the user before creating an emulator; the system image is a large download.

## Review Focus

These are the five conditions most likely to bite someone using this build that no feature test naturally covers. Each line names the task that owns the test.

1. **HOME pressed while the drawer is mid-drag or mid-settle.** The drawer must end fully closed, never stuck partly open. *Task 9, `homeWhileDragging_endsClosed`.*
2. **Launching an app that was uninstalled after its tile was drawn,** or is disabled. `launch` returns false and nothing crashes. *Task 5, `launchMissingApp_returnsFalse`.*
3. **Unusual labels:** empty, starting with emoji or digits, Greek with tonos, Arabic. Sections and sorting stay correct and stable. *Task 2, the label-edge tests.*
4. **Usage events from the launcher itself, PocketSearch's overlay, uninstalled apps, or after usage access was revoked.** These are excluded or fall back to the launcher's own record. *Task 3, `excludesOwnAndSearchPackages`; Task 7, `noAccess_usesOwnRecordOnly`.*
5. **The work profile removed or paused while the Work tab is showing.** The tab falls back to All, or greys out with a Resume button. *Task 2, `resolveTab_fallsBackWhenWorkGone`.*

---

## File Structure

```
PocketLauncher/
  settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/libs.versions.toml
  gradle/wrapper/*, gradlew, gradlew.bat        (copied from ../PocketNews)
  .gitignore, LICENSE, README.md
  core/build.gradle.kts
  core/src/main/kotlin/io/github/ninock/pocketlauncher/core/
    apps/AppKey.kt            stable identity of a launchable activity in a profile
    apps/AppEntry.kt          an app as the drawer sees it
    drawer/DrawerModel.kt     ordering, sections, tabs
    usage/Recents.kt          recent apps from own launches + system usage
    home/HomePress.kt         HOME intent classification
    home/LayerStack.kt        what is open above home, Back/HOME rules
    gestures/Swipe.kt         distance-only swipe classification
  core/src/test/kotlin/...    one test file per main file
  app/build.gradle.kts, app/proguard-rules.pro
  app/src/main/AndroidManifest.xml
  app/src/main/res/...        themes, strings, launcher icon
  app/src/main/java/io/github/ninock/pocketlauncher/
    PocketLauncherApp.kt      Application, owns AppGraph, StrictMode in debug
    AppGraph.kt               hand-written dependency graph
    prefs/Prefs.kt            settings registry (object Prefs) + SettingsStore
    apps/AppCatalog.kt        LauncherApps scan, profiles, changes, launching
    icons/IconCache.kt        off-main icon rendering + memory LRU
    usage/LaunchLog.kt        the launcher's own launch record
    usage/SystemUsage.kt      UsageStatsManager access
    usage/RecentsRepository.kt
    home/HomeRole.kt          RoleManager helpers
    home/HomeActivity.kt
    home/HomeState.kt         layer stack + drawer progress, the one state holder
    home/HomeViewModel.kt     data flows for the home screen
    home/HomeScreen.kt        root composable
    home/HomeGestures.kt      root gesture modifier
    home/RolePromptCard.kt
    setup/SetupActivity.kt    LAUNCHER entry: explains and requests the home role
    drawer/DrawerLayer.kt     the drawer surface and its motion
    drawer/AppGrid.kt         recents row + A–Z grid + tiles
    drawer/FastScroller.kt
    drawer/WorkTab.kt
    ui/theme/Theme.kt
  app/src/test/java/...       JVM tests for SettingsStore
  app/src/androidTest/java/...  device tests for catalog, icons, home state
  app/src/debug/AndroidManifest.xml + java/.../lab/GestureLabActivity.kt
  docs/notes/2026-11-28-gesture-lab.md   findings of the prototype
```

---

### Task 1: Project scaffold that installs as a home app

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `.gitignore`, `LICENSE`, `README.md`, `local.properties` (not committed)
- Copy from `../PocketNews`: `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`, `gradlew`, `gradlew.bat`
- Create: `core/build.gradle.kts`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/{strings,themes}.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`, `app/src/main/res/drawable/ic_launcher_{foreground,background}.xml`
- Create: `app/src/main/java/io/github/ninock/pocketlauncher/PocketLauncherApp.kt`, `home/HomeActivity.kt`, `ui/theme/Theme.kt`

**Interfaces:**
- Produces:
  - `PocketLauncherTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit)`;
  - `HomeActivity`, registered for `MAIN` + `HOME` + `DEFAULT`;
  - `class PocketLauncherApp : Application` with `lateinit var graph: AppGraph`. `AppGraph` arrives in Task 5; until then the field is absent.

- [ ] **Step 1: Write the Gradle files**
  - **`settings.gradle.kts`:**
    - the same `pluginManagement` and `dependencyResolutionManagement` blocks as PocketNews;
    - `rootProject.name = "PocketLauncher"`;
    - `include(":app", ":core")`.
  - **`libs.versions.toml`:** PocketNews's versions for the libraries in Tech Stack, plus:
    - the plugin `kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }`;
    - the libraries `androidx-test-ext-junit` (1.3.0), `androidx-test-runner` (1.7.0) and `compose-ui-test-junit4` (from the BOM).
  - **Root `build.gradle.kts`:** declares `android.application`, `kotlin.compose` and `kotlin.jvm`, each with `apply false`.
  - **`gradle.properties`:** a copy of PocketNews's.
  - **`core/build.gradle.kts`:** `kotlin.jvm`, `jvmTarget = JVM_17`, `testImplementation(libs.junit)`.
  - **`app/build.gradle.kts`:**
    - PocketNews's structure: keystore properties, the release signing config, minify on release, `.debug` suffix, compose and buildConfig on, and the same Material 3 Expressive opt-ins;
    - `versionCode = 1`, `versionName = "0.1.0"`;
    - `testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"`;
    - dependencies: `implementation(project(":core"))`, core-ktx, activity-compose, lifecycle runtime/viewmodel compose, datastore-preferences, the compose BOM + ui + graphics + tooling-preview + material3, coroutines-android; `androidTestImplementation` of test-ext-junit, test-runner and compose-ui-test-junit4; `testImplementation(libs.junit)`.

- [ ] **Step 2: Write the manifest, theme and resources**
  - **`AndroidManifest.xml`:**
    - `<application android:name=".PocketLauncherApp" android:allowBackup="false" android:fullBackupContent="false" android:dataExtractionRules="@xml/data_extraction_rules">`, with `res/xml/data_extraction_rules.xml` excluding every domain from cloud backup and device transfer. The layout must not go through Android backup (spec §6.6); on targetSdk 31+ `allowBackup="false"` alone doesn't stop device-to-device transfer, so the extraction rules are what keep it out (added in the final fix wave).
    - `HomeActivity` with the attributes from Global Constraints and an intent filter `MAIN` + `HOME` + `DEFAULT`. It has no `LAUNCHER` filter; that's Task 8.
  - **`themes.xml`:** `Theme.PocketLauncher`, parent `@android:style/Theme.Material.Wallpaper.NoTitleBar`, with `windowShowWallpaper=true`, a transparent `windowBackground`, and transparent status and navigation bars.
  - **Launcher icon:** an original adaptive vector. Suggested: a rounded "pocket" shape with a small grid of four dots.
  - **`LICENSE`:** the standard MIT text with the holder line above.
  - **`README.md`:** what it is, the Pocket family, build commands, MIT.
  - **`.gitignore`:** a copy of PocketNews's.

- [ ] **Step 3: Write `Theme.kt` and `HomeActivity`**
  - **`PocketLauncherTheme`:**
    - `MaterialExpressiveTheme(colorScheme, motionScheme = MotionScheme.expressive(), typography)`;
    - dynamic colour on API 31+, otherwise a light/dark scheme from a brand seed (the builder picks one cool blue-violet seed and fills the M3 roles);
    - typography with PocketNews's Expressive weights (copy the values from `PocketNews/.../ui/theme/Theme.kt`, the same owner's code).
  - **`HomeActivity.onCreate`:** `enableEdgeToEdge()`, then `setContent { PocketLauncherTheme { Box(Modifier.fillMaxSize()) } }`.
  - **`PocketLauncherApp.onCreate`:** in `BuildConfig.DEBUG`, `StrictMode.setThreadPolicy(detectDiskReads().detectDiskWrites().penaltyLog())`.

- [ ] **Step 4: Build**

Run: `./gradlew :core:build :app:assembleDebug`
Expected: `BUILD SUCCESSFUL`. The APK is at `app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 5: Verify on a device**

Run: `adb install -r app/build/outputs/apk/debug/app-debug.apk && adb shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.HOME | grep pocketlauncher`
Expected: a line naming `io.github.ninock.pocketlauncher.debug/io.github.ninock.pocketlauncher.home.HomeActivity`. Pressing Home on the phone then offers PocketLauncher, and picking it shows the wallpaper, edge to edge.

- [ ] **Step 6: Commit**

```bash
git add -A && git commit -m "Scaffold PocketLauncher: Gradle, :core, :app, theme, home activity"
```

---

### Task 2: `:core` — app identity, drawer ordering, sections, tabs

**Files:**
- Create: `core/src/main/kotlin/.../core/apps/AppKey.kt`, `apps/AppEntry.kt`, `drawer/DrawerModel.kt`
- Test: `core/src/test/kotlin/.../core/apps/AppKeyTest.kt`, `drawer/DrawerModelTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class AppKey(val packageName: String, val activityName: String, val userSerial: Long) {
      fun flatten(): String          // "pkg/activity#serial"
      companion object { fun parse(s: String): AppKey? }   // null on malformed input
  }
  enum class ProfileKind { PERSONAL, WORK }
  data class AppEntry(val key: AppKey, val label: String, val profile: ProfileKind, val suspended: Boolean)
  data class Section(val letter: String, val firstIndex: Int)
  enum class DrawerTab { ALL, WORK }
  data class DrawerModel(
      val all: List<AppEntry>, val allSections: List<Section>,
      val work: List<AppEntry>?,            // null when there is no work profile
      val workSections: List<Section>, val workPaused: Boolean,
  )
  fun sectionLetter(label: String): String
  fun drawerModel(apps: List<AppEntry>, hasWorkProfile: Boolean, workPaused: Boolean,
                  labelOrder: Comparator<String>): DrawerModel
  fun resolveTab(requested: DrawerTab, model: DrawerModel): DrawerTab
  ```

- [ ] **Step 1: Write the failing tests**

```kotlin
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

class DrawerModelTest {
    private val order = java.text.Collator.getInstance(java.util.Locale.ENGLISH).apply { strength = java.text.Collator.PRIMARY }
    private fun app(label: String, pkg: String = label.lowercase().ifEmpty { "x" }, work: Boolean = false) =
        AppEntry(AppKey("p.$pkg", "p.$pkg.Main", if (work) 10 else 0), label, if (work) ProfileKind.WORK else ProfileKind.PERSONAL, false)

    @Test fun sortsCaseAndAccentInsensitive_tiesByPackage() {
        val m = drawerModel(listOf(app("éclair", "b"), app("Eclair", "a"), app("apple")), false, false, order)
        assertEquals(listOf("p.apple", "p.a", "p.b"), m.all.map { it.key.packageName })
    }
    @Test fun sectionLetters() {
        assertEquals("E", sectionLetter("éclair"))
        assertEquals("Ε", sectionLetter("Έκθεση"))   // Greek capital epsilon, tonos removed
        assertEquals("#", sectionLetter("7-Zip"))
        assertEquals("#", sectionLetter("😀 Smile"))
        assertEquals("#", sectionLetter(""))
        assertEquals("ع", sectionLetter("عربي"))
    }
    @Test fun sectionsPointAtFirstIndex() {
        val m = drawerModel(listOf(app("Bee"), app("ant"), app("Bob"), app("9gag")), false, false, order)
        assertEquals(listOf(Section("#", 0), Section("A", 1), Section("B", 2)), m.allSections)
    }
    @Test fun workAppsSeparated() {
        val m = drawerModel(listOf(app("Mail"), app("Mail", "wm", work = true)), true, false, order)
        assertEquals(1, m.all.size); assertEquals(1, m.work!!.size)
    }
    @Test fun noWorkProfile_workIsNull() {
        assertNull(drawerModel(listOf(app("Mail")), false, false, order).work)
    }
    @Test fun resolveTab_fallsBackWhenWorkGone() {
        val m = drawerModel(listOf(app("Mail")), false, false, order)
        assertEquals(DrawerTab.ALL, resolveTab(DrawerTab.WORK, m))
    }
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew :core:test`
Expected: compilation fails because `AppKey`, `drawerModel` and the rest are not defined.

- [ ] **Step 3: Implement the files in the Interfaces block**
  - **`sectionLetter`:**
    - take the first code point, NFD-normalise it and drop combining marks;
    - if `Character.isLetter`, return it uppercased with `Locale.ROOT`;
    - otherwise return `"#"`.
  - **`drawerModel`:**
    - sort by `labelOrder` on the label, breaking ties by package, then activity, then serial;
    - personal apps go to `all` and work apps to `work`;
    - sections are listed in order of first appearance.

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core && git commit -m "core: app keys, drawer ordering, sections and tabs"
```

---

### Task 3: `:core` — recents

**Files:**
- Create: `core/src/main/kotlin/.../core/usage/Recents.kt`
- Test: `core/src/test/kotlin/.../core/usage/RecentsTest.kt`

**Interfaces:**
- Consumes: `AppKey`, `AppEntry`, `ProfileKind` (Task 2)
- Produces:
  ```kotlin
  data class LaunchRecord(val key: AppKey, val atMillis: Long)
  data class UsageEvent(val packageName: String, val atMillis: Long)   // system: an activity of this package resumed
  fun recentApps(own: List<LaunchRecord>, system: List<UsageEvent>, installed: List<AppEntry>,
                 excludedPackages: Set<String>, limit: Int): List<AppKey>
  ```

- [ ] **Step 1: Write the failing tests**

```kotlin
class RecentsTest {
    private fun e(pkg: String, act: String = "Main", serial: Long = 0, work: Boolean = false) =
        AppEntry(AppKey(pkg, "$pkg.$act", serial), pkg, if (work) ProfileKind.WORK else ProfileKind.PERSONAL, false)
    private val installed = listOf(e("a"), e("b"), e("c"), e("c", "Second"), e("w", serial = 10, work = true))

    @Test fun newestFirst_distinct_limited() {
        val own = listOf(LaunchRecord(installed[0].key, 1), LaunchRecord(installed[1].key, 3), LaunchRecord(installed[0].key, 5))
        assertEquals(listOf(installed[0].key, installed[1].key), recentApps(own, emptyList(), installed, emptySet(), 5))
        assertEquals(listOf(installed[0].key), recentApps(own, emptyList(), installed, emptySet(), 1))
    }
    @Test fun systemEventsMapToPersonalLauncherActivity() {
        val r = recentApps(emptyList(), listOf(UsageEvent("b", 9)), installed, emptySet(), 5)
        assertEquals(listOf(installed[1].key), r)
    }
    @Test fun packageWithSeveralActivities_prefersOneLaunchedByUs_elseFirstInstalled() {
        val own = listOf(LaunchRecord(installed[3].key, 1))
        assertEquals(installed[3].key, recentApps(own, listOf(UsageEvent("c", 9)), installed, emptySet(), 5).first())
        assertEquals(installed[2].key, recentApps(emptyList(), listOf(UsageEvent("c", 9)), installed, emptySet(), 5).first())
    }
    @Test fun excludesOwnAndSearchPackages_andUninstalled() {
        val sys = listOf(UsageEvent("io.github.ninock.pocketlauncher", 9), UsageEvent("com.bestassistant.app", 8), UsageEvent("gone", 7), UsageEvent("a", 1))
        assertEquals(listOf(installed[0].key),
            recentApps(emptyList(), sys, installed, setOf("io.github.ninock.pocketlauncher", "com.bestassistant.app"), 5))
    }
    @Test fun ownLaunchOfUninstalledAppIsDropped() {
        assertEquals(emptyList<AppKey>(), recentApps(listOf(LaunchRecord(AppKey("gone", "gone.Main", 0), 1)), emptyList(), installed, emptySet(), 5))
    }
    @Test fun workLaunchesComeOnlyFromOwnRecord() {
        val own = listOf(LaunchRecord(installed[4].key, 2))
        assertEquals(listOf(installed[4].key), recentApps(own, listOf(UsageEvent("w", 9)), installed, emptySet(), 5))
    }
}
```

The last test pins this: a system event for package `w` must not invent a personal key, because `w` is installed only in the work profile.

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew :core:test --tests '*RecentsTest'`
Expected: compilation fails.

- [ ] **Step 3: Implement `recentApps`**
  - Map each system event to a personal-profile `AppEntry` of that package:
    - with several, prefer the one that appears in `own`, otherwise the first in `installed`;
    - with none, drop the event.
  - Merge with `own`, dropping keys that are not installed or whose package is excluded.
  - Order by time, newest first, keep each key once, and take `limit`.

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core && git commit -m "core: recent apps from own launches and system usage"
```

---

### Task 4: `:core` — HOME press, layer stack, swipe classification

**Files:**
- Create: `core/src/main/kotlin/.../core/home/HomePress.kt`, `home/LayerStack.kt`, `gestures/Swipe.kt`
- Test: `core/src/test/kotlin/.../core/home/HomePressTest.kt`, `home/LayerStackTest.kt`, `gestures/SwipeTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  enum class HomeEvent { PRESSED_ON_HOME, RETURNED_TO_HOME }
  const val FOCUS_SETTLE_MS = 300L
  /** focusHeldForMs: how long the home window has held focus; null when it doesn't have it. */
  fun classifyHomeIntent(stoppedSinceResume: Boolean, broughtToFront: Boolean, focusHeldForMs: Long?): HomeEvent

  enum class Layer { DRAWER, PANEL, FOLDER, MENU, WIDGET_PICKER, EDIT, SEARCH }
  data class LayerStack(val layers: List<Layer> = emptyList()) {
      val top: Layer?
      fun push(layer: Layer): LayerStack        // moves an already-open layer to the top
      fun close(layer: Layer): LayerStack
      fun back(): LayerStack                    // closes the top layer; empty stays empty
      fun home(event: HomeEvent): LayerStack    // PRESSED_ON_HOME: back(); RETURNED_TO_HOME: empty
  }

  enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }
  /** null until the finger has moved [slop] px; then the dominant axis wins (ties go vertical). */
  fun classifySwipe(dx: Float, dy: Float, slop: Float): SwipeDirection?
  ```

- [ ] **Step 1: Write the failing tests**

```kotlin
class HomePressTest {
    @Test fun stopped_isReturn() = assertEquals(HomeEvent.RETURNED_TO_HOME, classifyHomeIntent(true, false, 5_000))
    @Test fun broughtToFront_isReturn() = assertEquals(HomeEvent.RETURNED_TO_HOME, classifyHomeIntent(false, true, 5_000))
    @Test fun noFocusYet_isReturn() = assertEquals(HomeEvent.RETURNED_TO_HOME, classifyHomeIntent(false, false, null))
    @Test fun focusNotSettled_isReturn() = assertEquals(HomeEvent.RETURNED_TO_HOME, classifyHomeIntent(false, false, 299))
    @Test fun settledFocus_isPressOnHome() = assertEquals(HomeEvent.PRESSED_ON_HOME, classifyHomeIntent(false, false, 300))
}

class LayerStackTest {
    @Test fun backClosesTopOnly() {
        val s = LayerStack().push(Layer.DRAWER).push(Layer.MENU)
        assertEquals(listOf(Layer.DRAWER), s.back().layers)
        assertEquals(emptyList<Layer>(), LayerStack().back().layers)
    }
    @Test fun pushExistingMovesToTop() =
        assertEquals(listOf(Layer.PANEL, Layer.DRAWER), LayerStack().push(Layer.DRAWER).push(Layer.PANEL).push(Layer.DRAWER).layers)
    @Test fun homePressedClosesTop_returnClearsAll() {
        val s = LayerStack().push(Layer.DRAWER).push(Layer.FOLDER)
        assertEquals(listOf(Layer.DRAWER), s.home(HomeEvent.PRESSED_ON_HOME).layers)
        assertEquals(emptyList<Layer>(), s.home(HomeEvent.RETURNED_TO_HOME).layers)
    }
}

class SwipeTest {
    @Test fun belowSlop_isNull() = assertNull(classifySwipe(3f, 4f, 10f))
    @Test fun directions() {
        assertEquals(SwipeDirection.UP, classifySwipe(2f, -20f, 10f))
        assertEquals(SwipeDirection.DOWN, classifySwipe(-2f, 20f, 10f))
        assertEquals(SwipeDirection.LEFT, classifySwipe(-20f, 2f, 10f))
        assertEquals(SwipeDirection.RIGHT, classifySwipe(20f, -2f, 10f))
    }
    @Test fun exactDiagonal_goesVertical() = assertEquals(SwipeDirection.UP, classifySwipe(10f, -10f, 10f))
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew :core:test`
Expected: compilation fails.

- [ ] **Step 3: Implement the three files.** The rules are fully pinned by the signatures and tests.

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `./gradlew :core:test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add core && git commit -m "core: HOME press classification, layer stack, swipe classification"
```

---

### Task 5: App catalog and the app graph

**Files:**
- Create: `app/src/main/java/.../AppGraph.kt`, `apps/AppCatalog.kt`
- Modify: `PocketLauncherApp.kt` (create `graph` in `onCreate`)
- Test: `app/src/androidTest/java/.../apps/AppCatalogTest.kt`

**Interfaces:**
- Consumes: `AppKey`, `AppEntry`, `ProfileKind` (Task 2)
- Produces:
  ```kotlin
  class AppGraph(val app: Application) {
      val scope: CoroutineScope        // SupervisorJob + Dispatchers.Default
      val catalog: AppCatalog          // lazy
      // Tasks 6–8 add: icons, settings, launchLog, systemUsage, recents
  }
  data class WorkProfileState(val userSerial: Long, val paused: Boolean)
  data class CatalogState(val loaded: Boolean, val apps: List<AppEntry>, val work: WorkProfileState?)
  class AppCatalog(context: Context, scope: CoroutineScope) {
      val state: StateFlow<CatalogState>             // starts CatalogState(false, emptyList(), null)
      fun activityInfo(key: AppKey): LauncherActivityInfo?
      fun requestRescan()
      fun launch(key: AppKey, sourceBounds: Rect?, options: Bundle?): Boolean
      fun setWorkPaused(paused: Boolean): Boolean     // result of requestQuietModeEnabled
      val packageChanges: SharedFlow<String>          // package names, for icon eviction
  }
  ```

- [ ] **Step 1: Write the failing device test**

```kotlin
@RunWith(AndroidJUnit4::class)
class AppCatalogTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun listsSettingsApp() = runBlocking {
        val c = AppCatalog(ctx, this + Dispatchers.Default)
        val s = withTimeout(10_000) { c.state.first { it.loaded } }
        assertTrue(s.apps.any { it.key.packageName == "com.android.settings" && it.profile == ProfileKind.PERSONAL })
        assertNotNull(c.activityInfo(s.apps.first().key))
        coroutineContext.cancelChildren()
    }
    @Test fun launchMissingApp_returnsFalse() = runBlocking {
        val c = AppCatalog(ctx, this + Dispatchers.Default)
        assertFalse(c.launch(AppKey("com.example.missing", "com.example.missing.Main", 0), null, null))
        coroutineContext.cancelChildren()
    }
}
```

- [ ] **Step 2: Run the test and confirm it fails**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*AppCatalogTest'` (needs a device)
Expected: compilation fails because `AppCatalog` is not defined.

- [ ] **Step 3: Implement `AppCatalog`**
- **Profiles:** go through `UserManager.userProfiles`.
  - On API 35+, read `LauncherApps.getLauncherUserInfo(user)?.userType`:
    - `USER_TYPE_PROFILE_PRIVATE` → skip;
    - `USER_TYPE_PROFILE_MANAGED` → `WORK`;
    - anything else (for example clone profiles) → `PERSONAL`.
  - Below 35: `Process.myUserHandle()` → `PERSONAL`, and any other profile → `WORK`.
- **Entries:**
  - The serial comes from `UserManager.getSerialNumberForUser`.
  - The label is `info.label.toString()`.
  - `suspended` is `(info.applicationInfo.flags and ApplicationInfo.FLAG_SUSPENDED) != 0`.
  - `work` reports the first WORK profile's paused state from `UserManager.isQuietModeEnabled`.
- **One rescan loop:** a `Channel<Unit>(CONFLATED)`, consumed by one coroutine on `scope`, rescans everything and replaces `state` and the internal `AppKey → LauncherActivityInfo` map. A burst of change events therefore causes at most one extra scan, and an older scan can never overwrite a newer one.
- **What triggers a rescan:**
  - every `LauncherApps.Callback` method; package names also go to `packageChanges`;
  - a receiver for `ACTION_MANAGED_PROFILE_AVAILABLE`, `UNAVAILABLE` and `UNLOCKED`, registered on the application context;
  - the initial scan.
- **`launch`:**
  - resolve the user from the serial (`getUserForSerialNumber`);
  - call `LauncherApps.startMainActivity`;
  - catch `ActivityNotFoundException`, `SecurityException` and `IllegalStateException`, returning false. A missing user also returns false.

- [ ] **Step 4: Run the test and confirm it passes**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*AppCatalogTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app && git commit -m "app: app catalog with profiles, coalesced rescans and launching"
```

---

### Task 6: Icon cache

**Files:**
- Create: `app/src/main/java/.../icons/IconCache.kt`
- Modify: `AppGraph.kt` (add `val icons: IconCache`, wired to `catalog.packageChanges` for eviction)
- Test: `app/src/androidTest/java/.../icons/IconCacheTest.kt`

**Interfaces:**
- Consumes: `AppCatalog.activityInfo`, `AppCatalog.packageChanges` (Task 5)
- Produces:
  ```kotlin
  class IconCache(context: Context, catalog: AppCatalog) {
      val sizePx: Int                                  // 56dp × density: the largest icon size in Plan 1
      fun cached(key: AppKey): ImageBitmap?            // memory only, safe on the main thread
      suspend fun load(key: AppKey): ImageBitmap?      // renders on the icon dispatcher; null if unknown
      suspend fun warm(keys: List<AppKey>)
      fun evict(packageName: String)
  }
  @Composable fun rememberAppIcon(key: AppKey): ImageBitmap?   // starts from cached(), then load()
  ```

- [ ] **Step 1: Write the failing device test**

```kotlin
@RunWith(AndroidJUnit4::class)
class IconCacheTest {
    @Test fun rendersOnceThenCaches() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = AppCatalog(ctx, this + Dispatchers.Default)
        val key = withTimeout(10_000) { catalog.state.first { it.loaded } }.apps.first { it.key.packageName == "com.android.settings" }.key
        val icons = IconCache(ctx, catalog)
        assertNull(icons.cached(key))
        val bmp = icons.load(key)!!
        assertEquals(icons.sizePx, bmp.width); assertEquals(icons.sizePx, bmp.height)
        assertSame(bmp, icons.cached(key))
        icons.evict("com.android.settings"); assertNull(icons.cached(key))
        coroutineContext.cancelChildren()
    }
}
```

- [ ] **Step 2: Run the test and confirm it fails**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*IconCacheTest'`
Expected: compilation fails.

- [ ] **Step 3: Implement `IconCache`**
  - **Rendering:** on a single-thread dispatcher (`Dispatchers.Default.limitedParallelism(1)`), draw `activityInfo(key).getIcon(densityDpi)` into a `sizePx`-square `Bitmap` with a `Canvas`, then `asImageBitmap()`. Adaptive icons get the system's default mask; shapes come in a later plan.
  - **Memory cache:** an `LruCache<String, ImageBitmap>` keyed by `key.flatten()`, sized to an eighth of `maxMemory`, with `sizeOf` in KB from the backing bitmap's `byteCount`.
  - **Eviction:** `evict` removes every entry whose key starts with `"$packageName/"`.

- [ ] **Step 4: Run the test and confirm it passes**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*IconCacheTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app && git commit -m "app: off-main icon cache with memory LRU and package eviction"
```

---

### Task 7: Settings registry, launch log, system usage, recents repository

**Files:**
- Create: `app/src/main/java/.../prefs/Prefs.kt`, `usage/LaunchLog.kt`, `usage/SystemUsage.kt`, `usage/RecentsRepository.kt`
- Modify: `AppGraph.kt` (add `settings`, `launchLog`, `systemUsage`, `recents`), `AndroidManifest.xml` (add `PACKAGE_USAGE_STATS` with `tools:ignore="ProtectedPermissions"`)
- Test: `app/src/test/java/.../prefs/SettingsStoreTest.kt`, `app/src/test/java/.../usage/LaunchLogTest.kt`, `app/src/androidTest/java/.../usage/RecentsRepositoryTest.kt`

**Interfaces:**
- Consumes: `recentApps`, `LaunchRecord`, `UsageEvent` (Task 3); `AppCatalog.state` (Task 5)
- Produces:
  ```kotlin
  sealed class Setting<T>(val key: String, val default: T)
  class BoolSetting(key: String, default: Boolean) : Setting<Boolean>(key, default)
  class IntSetting(key: String, default: Int, val range: IntRange) : Setting<Int>(key, default)
  object Prefs {       // not "Settings": that clashes with android.provider.Settings
      val HomeRoleAsked = BoolSetting("home_role_asked", false)
      val UsageHintShown = BoolSetting("usage_hint_shown", false)
      val DrawerColumns = IntSetting("drawer_columns", 5, 3..7)
  }
  class SettingsStore(dataStore: DataStore<Preferences>) {
      fun <T> flow(s: Setting<T>): Flow<T>
      suspend fun <T> set(s: Setting<T>, value: T)    // IntSetting values are clamped to range
  }
  class LaunchLog(dataStore: DataStore<Preferences>) {
      val records: Flow<List<LaunchRecord>>           // newest last, at most 50
      suspend fun record(key: AppKey, atMillis: Long)
  }
  class SystemUsage(context: Context) {
      fun hasAccess(): Boolean
      fun recentEvents(sinceMillis: Long): List<UsageEvent>   // ACTIVITY_RESUMED, call off main
      fun accessSettingsIntent(): Intent
  }
  class RecentsRepository(catalog: AppCatalog, log: LaunchLog, usage: SystemUsage,
                          settings: SettingsStore, scope: CoroutineScope, excluded: () -> Set<String>) {
      val recents: StateFlow<List<AppKey>>
      fun refreshSystem()                                    // call when the drawer opens
  }
  ```

- [ ] **Step 1: Write the failing JVM tests.** Create the DataStore with `PreferenceDataStoreFactory.create { tmp.newFile("x.preferences_pb") }` and a JUnit `TemporaryFolder`.

```kotlin
class SettingsStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    @Test fun defaultsThenSet_andIntClamped() = runBlocking {
        val s = SettingsStore(PreferenceDataStoreFactory.create { tmp.newFile("s.preferences_pb") })
        assertEquals(5, s.flow(Prefs.DrawerColumns).first())
        s.set(Prefs.DrawerColumns, 99); assertEquals(7, s.flow(Prefs.DrawerColumns).first())
        s.set(Prefs.HomeRoleAsked, true); assertTrue(s.flow(Prefs.HomeRoleAsked).first())
    }
}
class LaunchLogTest {
    @get:Rule val tmp = TemporaryFolder()
    @Test fun keepsNewest50_andSurvivesMalformed() = runBlocking {
        val log = LaunchLog(PreferenceDataStoreFactory.create { tmp.newFile("u.preferences_pb") })
        repeat(60) { log.record(AppKey("p$it", "p$it.Main", 0), it.toLong()) }
        val r = log.records.first()
        assertEquals(50, r.size); assertEquals("p59", r.last().key.packageName)
    }
}
```

- [ ] **Step 2: Run the tests and confirm they fail**

Run: `./gradlew :app:testDebugUnitTest`
Expected: compilation fails.

- [ ] **Step 3: Implement the four classes**
  - **`LaunchLog`:** stores one string key `"launches"`, one record per line as `flatKey\tmillis`. Lines that fail to parse are skipped.
  - **`SystemUsage.hasAccess`:** `AppOpsManager.unsafeCheckOpNoThrow(OPSTR_GET_USAGE_STATS, myUid, packageName) == MODE_ALLOWED`.
  - **`SystemUsage.recentEvents`:** `queryEvents(since, now)`, keeping `ACTIVITY_RESUMED` events.
  - **`SystemUsage.accessSettingsIntent`:** `android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS` with `package:` + this package as data.
  - **`RecentsRepository`:**
    - combines `log.records`, the last system events (held in a `MutableStateFlow`, refreshed by `refreshSystem` on `Dispatchers.IO`, looking back 7 days), `catalog.state` and `settings.flow(Prefs.DrawerColumns)`;
    - calls `recentApps(..., limit = columns)`;
    - without access, the system list is empty.
  - **`AppGraph`:**
    - DataStore files `"settings"` and `"usage"` (two separate `preferencesDataStore` delegates on the application);
    - `excluded = { setOf(packageName) + packagesResolving("com.fastsearch.action.SEARCH") }`, where `packagesResolving` calls `queryIntentActivities`. The manifest gets a `<queries><intent><action android:name="com.fastsearch.action.SEARCH"/></intent></queries>` entry.

- [ ] **Step 4: Run the tests and confirm they pass**

Run: `./gradlew :app:testDebugUnitTest`
Expected: PASS.

- [ ] **Step 5: Write and run the device test for the no-access path**

```kotlin
@Test fun noAccess_usesOwnRecordOnly() = runBlocking {
    // On a fresh test device usage access is not granted.
    val graph = (ApplicationProvider.getApplicationContext<PocketLauncherApp>()).graph
    assumeFalse(graph.systemUsage.hasAccess())
    val settingsKey = withTimeout(10_000) { graph.catalog.state.first { it.loaded } }.apps.first { it.key.packageName == "com.android.settings" }.key
    graph.launchLog.record(settingsKey, System.currentTimeMillis())
    graph.recents.refreshSystem()
    assertEquals(settingsKey, withTimeout(5_000) { graph.recents.recents.first { it.isNotEmpty() } }.first())
}
```

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*RecentsRepositoryTest'`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add app && git commit -m "app: settings registry, launch log, usage access and recents"
```

---

### Task 8: Home role and the setup entry

**Files:**
- Create: `app/src/main/java/.../home/HomeRole.kt`, `setup/SetupActivity.kt`, `home/RolePromptCard.kt`
- Modify: `AndroidManifest.xml` (add `SetupActivity` with a `MAIN` + `LAUNCHER` filter, label "PocketLauncher", its own `taskAffinity`), `res/values/strings.xml`

**Interfaces:**
- Consumes: `SettingsStore`, `Prefs.HomeRoleAsked` (Task 7)
- Produces:
  ```kotlin
  object HomeRole {
      fun isHeld(context: Context): Boolean          // RoleManager.isRoleHeld(ROLE_HOME)
      fun requestIntent(context: Context): Intent    // RoleManager.createRequestRoleIntent(ROLE_HOME)
      fun goHome(context: Context)                   // starts MAIN + CATEGORY_HOME, NEW_TASK
  }
  @Composable fun RolePromptCard(onMakeDefault: () -> Unit, onDismiss: () -> Unit)
  ```

- [ ] **Step 1: Implement**
  - **`SetupActivity`:** the only entry in other launchers' app lists. An M3 Expressive screen with a title, one line on what PocketLauncher is, and one button:
    - if not held, "Set as home app" requests the role; on `RESULT_OK` it calls `goHome` and `finish()`;
    - if held, the button is "Go to home screen" and calls `goHome`.

    Because the HOME task is only ever started by the system, there is never a second home instance to clean up.
  - **`RolePromptCard`:** an in-tree card, shown on `HomeActivity` when `!HomeRole.isHeld && !Prefs.HomeRoleAsked`. This happens when the user picked "Just once" in the system chooser.
    - Its button launches the role request through `registerForActivityResult(StartActivityForResult())`.
    - Either button sets `Prefs.HomeRoleAsked` to true.

- [ ] **Step 2: Verify on a device**

Run: `./gradlew :app:installDebug`, open "PocketLauncher" from the current launcher, and tap *Set as home app*.
Expected: the system role dialog appears. Accepting it lands on PocketLauncher's home (the wallpaper), and `adb shell cmd role get-role-holders android.app.role.HOME` prints `io.github.ninock.pocketlauncher.debug`.

- [ ] **Step 3: Commit**

```bash
git add app && git commit -m "app: home role request, setup entry and in-home prompt"
```

---

### Task 9: Home shell — the one state holder, Back, HOME, root gestures

**Files:**
- Create: `app/src/main/java/.../home/HomeState.kt`, `home/HomeViewModel.kt`, `home/HomeScreen.kt`, `home/HomeGestures.kt`
- Modify: `home/HomeActivity.kt`
- Test: `app/src/androidTest/java/.../home/HomeStateTest.kt`

**Interfaces:**
- Consumes: `LayerStack`, `Layer`, `HomeEvent`, `classifyHomeIntent`, `FOCUS_SETTLE_MS`, `classifySwipe`, `SwipeDirection` (Task 4); `AppGraph` (Tasks 5–7)
- Produces:
  ```kotlin
  @Stable class HomeState(private val scope: CoroutineScope) {
      var layers: LayerStack                       // snapshot state
      val drawerProgress: Float                    // 0 = closed, 1 = open; backed by an Animatable
      fun dragDrawerBy(deltaFraction: Float)       // during a drag; clamps to 0..1
      fun settleDrawer(velocityFractionPerSec: Float)   // spring from MotionScheme; opens if past 0.5 or flung up
      fun openDrawer(); fun closeDrawer(animate: Boolean = true)
      fun onBack()                                 // layers.back(); keeps drawerProgress in step
      fun onHome(event: HomeEvent)                 // RETURNED_TO_HOME snaps everything closed, no animation
  }
  @Composable fun rememberHomeState(): HomeState
  class HomeViewModel(graph: AppGraph) : ViewModel() {
      val drawer: StateFlow<DrawerModel?>          // null until the catalog has loaded
      val recents: StateFlow<List<AppKey>>
      val drawerColumns: StateFlow<Int>
      fun launch(key: AppKey, sourceBounds: Rect?, options: Bundle?)   // catalog.launch + launchLog.record
      fun setWorkPaused(paused: Boolean)
      fun onDrawerOpened()                         // recents.refreshSystem()
  }
  /** Claims a gesture only once classifySwipe returns non-null; observes in PointerEventPass.Initial. */
  fun Modifier.homeGestures(onClaim: (SwipeDirection) -> Boolean, onDrag: (Offset) -> Unit, onRelease: (Velocity) -> Unit): Modifier
  ```

- [ ] **Step 1: Write the failing Compose test**

```kotlin
class HomeStateTest {
    @get:Rule val rule = createComposeRule()
    @Test fun homeWhileDragging_endsClosed() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.dragDrawerBy(0.5f) }
        rule.runOnIdle { s.onHome(HomeEvent.RETURNED_TO_HOME) }
        rule.waitForIdle()
        assertEquals(0f, s.drawerProgress); assertNull(s.layers.top)
    }
    @Test fun backClosesOpenDrawer() {
        lateinit var s: HomeState
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.openDrawer() }; rule.waitForIdle()
        rule.runOnIdle { s.onBack() }; rule.waitForIdle()
        assertEquals(0f, s.drawerProgress)
    }
    @Test fun pressedOnHome_whileSettling_closes() {
        lateinit var s: HomeState
        rule.mainClock.autoAdvance = false
        rule.setContent { s = rememberHomeState() }
        rule.runOnIdle { s.dragDrawerBy(0.7f); s.settleDrawer(0f) }
        rule.mainClock.advanceTimeBy(50)
        rule.runOnIdle { s.onHome(HomeEvent.PRESSED_ON_HOME) }
        rule.mainClock.autoAdvance = true; rule.waitForIdle()
        assertEquals(0f, s.drawerProgress)
    }
}
```

- [ ] **Step 2: Run the test and confirm it fails**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*HomeStateTest'`
Expected: compilation fails.

- [ ] **Step 3: Implement `HomeState`**
  - The drawer's progress is an `Animatable(0f)`.
  - Any new drag, settle, open or close cancels the running animation first. That is what makes the tests pass.
  - The `DRAWER` layer is pushed when progress leaves 0 and closed when it reaches 0.

- [ ] **Step 4: Implement `HomeActivity`'s lifecycle wiring**
  - **Back:** `onBackPressedDispatcher.addCallback(this, true) { homeState.onBack() }` always consumes Back.
  - **HOME intents:** `addOnNewIntentListener`. For a `CATEGORY_HOME` intent, call `classifyHomeIntent(stoppedSinceResume, intent.flags has FLAG_ACTIVITY_BROUGHT_TO_FRONT, focusHeldForMs)`, then `homeState.onHome`.
  - **Focus timing:** `stoppedSinceResume` is set in `onStop` and cleared at the end of `onResume`. `focusHeldForMs` comes from `SystemClock.uptimeMillis()` recorded in `onWindowFocusChanged(true)`; it is null while unfocused.
  - **Screen off:** an `ACTION_SCREEN_OFF` receiver, registered from `onCreate` to `onDestroy`, calls `homeState.onHome(RETURNED_TO_HOME)`.
  - **Wiring:** `HomeState` is created in `setContent` and handed to the activity through a field set from a `DisposableEffect`. The ViewModel comes from `viewModels { viewModelFactory { initializer { HomeViewModel(app.graph) } } }`.
  - **Status-bar icons:** on API 31+, read `WallpaperManager.getWallpaperColors(FLAG_SYSTEM)?.colorHints` with `HINT_SUPPORTS_DARK_TEXT`, refreshed through `addOnColorsChangedListener`. Before 31 they are light.

- [ ] **Step 5: Implement `homeGestures` and `HomeScreen`**
  - **`homeGestures`:** `awaitEachGesture` in `PointerEventPass.Initial`.
    - Accumulate the movement without consuming it until `classifySwipe(dx, dy, viewConfiguration.touchSlop)` returns a direction.
    - If `onClaim(direction)` returns true, consume every following change and forward the movement to `onDrag`. On release, forward the velocity from a `VelocityTracker` to `onRelease`.
    - If it returns false, stop watching until the next gesture.
  - **`HomeScreen`:**
    - a root `Box` with `homeGestures`, claiming `UP` only when no layer is open;
    - drags upward map to `dragDrawerBy(-dy / heightPx)`;
    - the home content (empty in this plan) fades as `1 - drawerProgress`;
    - the `DrawerLayer` from Task 10, and the `RolePromptCard` when it applies.

- [ ] **Step 6: Run the test and confirm it passes**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*HomeStateTest'`
Expected: PASS.

- [ ] **Step 7: Commit**

```bash
git add app && git commit -m "app: home shell with layer stack, Back/HOME handling and root gestures"
```

---

### Task 10: The drawer

**Files:**
- Create: `app/src/main/java/.../drawer/DrawerLayer.kt`, `drawer/AppGrid.kt`, `drawer/FastScroller.kt`, `drawer/WorkTab.kt`
- Modify: `home/HomeScreen.kt` (add `DrawerLayer`)
- Test: `app/src/androidTest/java/.../drawer/DrawerTest.kt`

**Interfaces:**
- Consumes: `HomeState` and `HomeViewModel` (Task 9); `DrawerModel`, `DrawerTab`, `resolveTab`, `Section` (Task 2); `rememberAppIcon` (Task 6); `SystemUsage.accessSettingsIntent`, `Prefs.UsageHintShown` (Task 7)
- Produces:
  ```kotlin
  @Composable fun DrawerLayer(state: HomeState, vm: HomeViewModel)
  const val DRAWER_TAG = "drawer"; const val DRAWER_GRID_TAG = "drawer_grid"
  const val APP_TILE_TAG_PREFIX = "app:"   // test tags; a tile's tag is the prefix + key.flatten()
  ```

- [ ] **Step 1: Write the failing Compose test**

Use `createAndroidComposeRule<HomeActivity>()` on a device with Settings installed.

```kotlin
@Test fun swipeUpOpensDrawer_listsSettings_backCloses() {
    rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 10f) }
    rule.onNodeWithTag(DRAWER_TAG).assertIsDisplayed()
    rule.onNodeWithTag(DRAWER_GRID_TAG).performScrollToNode(hasTestTagStartingWith("app:com.android.settings/"))
    rule.onNode(hasTestTagStartingWith("app:com.android.settings/")).assertIsDisplayed()
    Espresso.pressBack()
    rule.onNodeWithTag(DRAWER_TAG).assertIsNotDisplayed()
}
```

`hasTestTagStartingWith` is a small `SemanticsMatcher` defined in the test file.

- [ ] **Step 2: Run the test and confirm it fails**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*DrawerTest'`
Expected: compilation fails because `DRAWER_TAG` is not defined.

- [ ] **Step 3: Implement `DrawerLayer`**
  - **Surface:** a full-screen `surfaceContainer` surface with a large top corner. It is positioned with `graphicsLayer { translationY = (1 - progress) * size.height }`, behind a scrim whose alpha is `0.32f * progress`.
  - **Composition:** while progress is 0, the drawer stays composed but `graphicsLayer.alpha = 0f` and it ignores touches.
  - **Opening:** `vm.onDrawerOpened()` runs each time progress first leaves 0.
  - **Closing by drag:** a `NestedScrollConnection` on the grid. When the grid is at its first item with offset 0 and the user drags down, `onPreScroll` feeds `dragDrawerBy` and consumes the scroll, and `onPreFling` calls `settleDrawer`.
  - **Tabs:** an M3 Expressive tab row, *All* | *Work*, shown only when `model.work != null`. The selected tab is `resolveTab(selected, model)` on every model change.

- [ ] **Step 4: Implement `AppGrid`, `FastScroller` and `WorkTab`**
  - **`AppGrid`:** a `LazyVerticalGrid(GridCells.Fixed(columns))` keyed by `key.flatten()`.
    - **Item 0** is a full-span recents row: up to `columns` tiles from `vm.recents`, left out when empty. Under it, when `!hasAccess && !Prefs.UsageHintShown`, a one-line hint "Show apps opened from anywhere" opens `accessSettingsIntent()`. Opening it or closing the hint sets `Prefs.UsageHintShown`.
    - **Test tags:** the grid carries `testTag(DRAWER_GRID_TAG)`, and each tile carries `testTag(APP_TILE_TAG_PREFIX + key.flatten())`.
    - **Then the A–Z tiles.** A tile is a 56dp icon (`rememberAppIcon`; until it loads, an empty circle in `surfaceVariant`) with a one-line label. Suspended apps draw greyed with a saturation-0 `ColorFilter`.
    - **Tapping a tile:**
      1. compute screen bounds from `boundsInWindow` plus `LocalView`'s `getLocationOnScreen`;
      2. call `vm.launch(key, bounds, ActivityOptions.makeScaleUpAnimation(view, x, y, w, h).toBundle())`;
      3. if `launch` returned false, show an in-tree snackbar host (not a window) saying the app can't be opened.

      The drawer stays open; the `RETURNED_TO_HOME` event closes it on return.
  - **`FastScroller`:** a column of `model.*Sections` letters on the right edge.
    - Pressing or dragging maps `y` to a section index (`floor(y / height * count)`, clamped) and calls `gridState.scrollToItem(section.firstIndex + headerItems)`.
    - While held, a letter bubble in an M3 `MaterialShapes` shape (for example `Cookie9Sided`) follows the finger.
  - **`WorkTab`:**
    - the same grid with `model.work`;
    - when `model.workPaused`, every tile is greyed and a top card says "Work apps are paused", with a *Resume* button calling `vm.setWorkPaused(false)`;
    - otherwise a *Pause work apps* text button sits at the end of the list.

- [ ] **Step 5: Run the test and confirm it passes**

Run: `./gradlew :app:connectedDebugAndroidTest --tests '*DrawerTest'`
Expected: PASS.

- [ ] **Step 6: Check by hand on a device**

Set PocketLauncher as home, then check:
- the drawer follows the finger and settles with a spring;
- the fast scroller jumps;
- tapping an app opens it with a scale-up from the tile;
- Home returns with the drawer closed;
- the Recents row fills after a few launches.

Record anything off in the task's PR notes.

- [ ] **Step 7: Commit**

```bash
git add app && git commit -m "app: app drawer with recents, fast scroller and work tab"
```

---

### Task 11: Gesture-arbiter prototype (spike)

This is a throwaway debug-only tool, not shipped. Its deliverable is the written findings, which Plans 2 and 3 depend on.

**Files:**
- Create: `app/src/debug/AndroidManifest.xml`, `app/src/debug/java/.../lab/GestureLabActivity.kt`, `docs/notes/2026-11-28-gesture-lab.md`

**Interfaces:**
- Consumes: `Modifier.homeGestures`, `classifySwipe` (Tasks 4 and 9)
- Produces: the findings document. No code API.

- [ ] **Step 1: Build the lab activity** (debug manifest only, launcher-visible as "Gesture Lab")
  - **Page structure:** a `HorizontalPager` with 2 pages, wrapped in `homeGestures` that claims `UP` and `DOWN`. Claiming DOWN only logs.
  - **The widget:** page 1 lists `AppWidgetManager.installedProviders` and binds the chosen one. It uses an `AppWidgetHost(applicationContext, 0x1AB)`, allocates an id, calls `bindAppWidgetIdIfAllowed` or falls back to `ACTION_APPWIDGET_BIND` through an activity-result launcher, then shows `host.createView(applicationContext, id, info)` in an `AndroidView` filling the page.
  - **An on-screen log** of the last 20 events:
    - each claim decision;
    - whether the root modifier still received move events after the widget's view called `requestDisallowInterceptTouchEvent(true)` (log from an `AppWidgetHostView` subclass that overrides it);
    - whether horizontal paging still works when the swipe starts on the widget.

- [ ] **Step 2: Run the experiments on a device and write the findings.** Bind two widgets: one with a scrolling list (for example Gmail or Calendar's agenda) and one static (a clock).
  - For each, record:
    - swipe up starting on the widget;
    - scrolling the list vertically;
    - paging horizontally from the widget;
    - long-pressing the widget.
  - Write the outcomes and the rule Plans 2 and 3 should follow in `docs/notes/2026-11-28-gesture-lab.md`. Rules that need an outcome: when the root may claim a gesture over a widget, and how widget scroll ownership is detected.

- [ ] **Step 3: Commit**

```bash
git add app/src/debug docs/notes && git commit -m "Gesture lab prototype and findings"
```

---

## Roadmap after Plan 1

Each later plan is written after the one before it has landed, from the code as it is then. This list says where every remaining spec item goes, so none is lost.

| Plan | Covers (spec section) |
|---|---|
| 2 — Home | Pages, grid, dock, page indicator, search pill placeholder (§5.1). Room layout, the single writer and snapshots (§6.3). Drag and drop, folders, the long-press menu with Hide and Edit, app shortcuts and pin requests (§5.1, §6.4). Hidden apps filtered out of the drawer. Icon warming before reveal (§6.5). The single action dispatcher (spec §6.2). |
| 3 — Widgets | Host, registry, picker, add flow with process-death safety, resize, remove, reconfigure (§6.6), using the gesture-lab findings. |
| 4 — Search and gestures | The PocketSearch seam, the built-in fallback, the drawer search field, type-to-search (§5.3, §6.8). All §5.5 gestures, the accessibility service, notifications expand. A check of PocketSearch's overlay on Home. |
| 5 — Panel: Cards | The panel layer and progress, media, calendar, widget cards (§5.4, §6.7). |
| 6 — PocketNews feed (PocketNews repo) | Provider, calls, reader-only activity, `docs/contracts/pocketnews-feed.md` (§6.9). |
| 7 — Panel: News | The News tab, the panel mode setting, missing or too-old states (§5.4). |
| 8 — Polish | Icon shapes and themed icons, a disk icon cache (§5.6, §6.5). The settings screen with live preview (§5.7). Onboarding first layout (§5.1). Release signing. |
