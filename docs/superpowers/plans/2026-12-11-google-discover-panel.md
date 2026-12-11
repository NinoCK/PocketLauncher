# Google Discover Panel Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A *Google Discover* choice in Settings › Panel that makes the left-panel swipe open Google's Discover overlay, through a small debuggable bridge app, with our panel taking over whenever Google's can't be reached.

**Architecture:** Pure rules (choices, route, versions, flags, progress) live in `:core` and are JVM-tested. The app gets a hand-written binder client for Google's `ILauncherOverlay` (`feed/`), a `GoogleFeedClient` owned by `HomeActivity`, and an `ExternalPanel` seam in `HomeState` that the panel swipe, *Open panel* and HOME go through. A new `:feedbridge` application module forwards binder transactions to the Google app.

**Tech Stack:** Kotlin, Android Binder/Parcel, Jetpack Compose, DataStore settings registry, JUnit4 (`:core`), androidTest (on the phone).

**Spec:** `docs/superpowers/specs/2026-12-11-google-discover-panel-design.md`

## Global Constraints

- Google app package `com.google.android.googlequicksearchbox`; overlay action `com.android.launcher3.WINDOW_OVERLAY`; Uri `app://<package>:<uid>?v=7&cv=9`; meta-data key `service.api.version` (default 1).
- `ILauncherOverlay` descriptor `com.google.android.libraries.launcherclient.ILauncherOverlay`; codes `startScroll` 1, `onScroll` 2, `endScroll` 3, `windowAttached` 4, `windowDetached` 5, `closeOverlay` 6, `onPause` 7, `onResume` 8, `openOverlay` 9, `windowAttached2` 14, `setActivityState` 16; all sent `FLAG_ONEWAY`.
- `ILauncherOverlayCallback` descriptor `com.google.android.libraries.launcherclient.ILauncherOverlayCallback`; `overlayScrollChanged(float)` 1, `overlayStatusChanged(int)` 2.
- `client_options` = `1 or 2 or 4 or 8`; activity state bits: 1 started, 2 resumed; `windowAttached2` from API 3, `setActivityState` from API 4.
- Bridge: package `io.github.ninock.pocketlauncher.feed`, service `io.github.ninock.pocketlauncher.feed.FeedBridgeService`, descriptor `io.github.ninock.pocketlauncher.feed.IFeedBridge` (code 1 `connect(IBinder callback)`), callback descriptor `io.github.ninock.pocketlauncher.feed.IFeedBridgeCallback` (1 `onConnected(IBinder overlay)`, 2 `onDisconnected()`); every caller must pass `checkSignatures(callingUid, myUid) == SIGNATURE_MATCH`.
- Bridge release build `isDebuggable = true`, minify off, signed with `keystore.properties`, versionName 1.0.0, versionCode 1. PocketLauncher 2.2.0, versionCode 14.
- Strings in `values`, `values-el`, `values-fr`. No new permission in PocketLauncher (ManifestPermissionsTest).
- Our own code only; nothing copied from Lawnchair/Lawnfeed.

## Review Focus

1. Google selected, then the Google app is disabled or updated mid-session: the swipe must open our panel at once (ready goes false on disconnect or a status without bit 0). → Task 3 `GoogleFeedClient` resets on `onServiceDisconnected` and `bindingDied`; Task 1 test `ready_needsConnectionAndBit0`.
2. Google selected while the bridge isn't installed (restored backup, bridge uninstalled): the setting stays GOOGLE but the swipe opens our Cards panel, never nothing. → Task 1 test `panelTabs_google_fallsBackToCards`; Task 4 `HomeState` routes through our panel when `externalPanel` is null.
3. A swipe cut off by HOME or Back mid-drag: Google must get `endScroll`, not a dangling scroll. → Task 4 test (androidTest `GoogleRoutingTest.homeMidSwipe_endsScroll`).
4. Rotation / configuration change: `windowDetached(true)` then attach again with fresh `layout_params`. → Task 3.
5. An app other than PocketLauncher binding the bridge: refused with `SecurityException`. → Task 2 manual check via `adb shell` is impossible without a second signed app; covered by code review and the signature check on both binders.

---

### Task 1: Core rules for Google Discover

**Files:**
- Create: `core/src/main/kotlin/io/github/ninock/pocketlauncher/core/panel/GoogleDiscover.kt`
- Modify: `core/src/main/kotlin/io/github/ninock/pocketlauncher/core/panel/PanelMode.kt` (`PanelMode.GOOGLE`, `ModeBlock.INSTALL_GOOGLE_APP`, `ModeBlock.INSTALL_FEED_BRIDGE`, `panelModeChoices(feed, google)`, `panelTabs` GOOGLE → `[CARDS]`)
- Test: `core/src/test/kotlin/io/github/ninock/pocketlauncher/core/panel/GoogleDiscoverTest.kt`, `PanelModeTest.kt`

**Interfaces (produces):**
- `object GoogleOverlayContract { GOOGLE_PACKAGE; ACTION; API_META; OVERLAY_DESCRIPTOR; CALLBACK_DESCRIPTOR; transaction code consts; CLIENT_OPTIONS = 15; BRIDGE_PACKAGE; BRIDGE_SERVICE; BRIDGE_DESCRIPTOR; BRIDGE_CALLBACK_DESCRIPTOR; BRIDGE_CONNECT = 1; BRIDGE_ON_CONNECTED = 1; BRIDGE_ON_DISCONNECTED = 2 }`
- `fun overlayUri(packageName: String, uid: Int): String`
- `enum class GoogleRoute { DIRECT, BRIDGE }`; `enum class GoogleFeedStatus { AVAILABLE, NO_GOOGLE_APP, NO_BRIDGE }`
- `data class GoogleCheck(val status: GoogleFeedStatus, val route: GoogleRoute?)`
- `fun googleCheck(selfDebuggable: Boolean, googleServiceFound: Boolean, bridgeFound: Boolean, bridgeSigned: Boolean): GoogleCheck`
- `fun usesWindowAttached2(apiVersion: Int): Boolean` (≥ 3); `fun usesActivityState(apiVersion: Int): Boolean` (≥ 4)
- `fun overlayActivityState(started: Boolean, resumed: Boolean): Int`
- `fun overlayReady(connected: Boolean, status: Int): Boolean`
- `fun overlayScroll(travelFraction: Float): Float` (clamped 0..1)
- `fun panelModeChoices(feed: FeedStatus?, google: GoogleFeedStatus?): List<ModeChoice>`

- [ ] **Step 1: Write the failing tests** — `GoogleDiscoverTest`: `overlayUri("a.b", 10123) == "app://a.b:10123?v=7&cv=9"`; `googleCheck`: no Google service → `NO_GOOGLE_APP, null` whatever else; debuggable self → `AVAILABLE, DIRECT`; bridge found and signed → `AVAILABLE, BRIDGE`; bridge found unsigned or missing → `NO_BRIDGE, null`; API thresholds at 2/3/4; `overlayActivityState` 0/1/2/3; `ready_needsConnectionAndBit0` (connected+1 → true, connected+2 → false, disconnected+1 → false); `overlayScroll(-0.2f)==0f`, `(0.4f)==0.4f`, `(1.7f)==1f`. `PanelModeTest`: GOOGLE enabled only for `AVAILABLE`, blocked `INSTALL_GOOGLE_APP` / `INSTALL_FEED_BRIDGE` / `CHECKING` (null); the News blocks unchanged; `panelTabs_google_fallsBackToCards`.
- [ ] **Step 2: Run** `./gradlew :core:test --tests '*GoogleDiscoverTest*' --tests '*PanelModeTest*'` — FAIL (unresolved).
- [ ] **Step 3: Implement** the interfaces above; fix every existing caller of `panelModeChoices` (pass `google`).
- [ ] **Step 4: Run** `./gradlew :core:test` — PASS.
- [ ] **Step 5: Commit** `core: Google Discover rules (L19)`.

### Task 2: The feed bridge app

**Files:**
- Modify: `settings.gradle.kts` (`include(":feedbridge")`)
- Create: `feedbridge/build.gradle.kts`, `feedbridge/src/main/AndroidManifest.xml`, `feedbridge/src/main/java/io/github/ninock/pocketlauncher/feed/FeedBridgeService.kt`, `feedbridge/src/main/res/values/strings.xml` (+ `values-el`, `values-fr`: `app_name` "PocketLauncher Feed"), `docs/contracts/feed-bridge.md`

**Interfaces:** consumes nothing from `:core` (constants copied, the contract doc names `GoogleOverlayContract` as their source). Produces the bridge contract in Global Constraints.

- [ ] **Step 1:** Module: `com.android.application`, namespace/applicationId `io.github.ninock.pocketlauncher.feed`, minSdk 29, targetSdk 36, same compileSdk as `:app`; release `isDebuggable = true`, `isMinifyEnabled = false`, signing from `keystore.properties` like `:app`; no dependencies beyond the platform. Manifest: `<queries><package android:name="com.google.android.googlequicksearchbox"/></queries>`; no activity; `<service android:name=".FeedBridgeService" android:exported="true"/>`; `android:icon` the launcher's mipmap is not needed (no launcher entry); `tools:ignore="HardcodedDebugMode"` not needed (set in Gradle).
- [ ] **Step 2:** `FeedBridgeService.onBind` returns a `Binder` whose `onTransact(BRIDGE_CONNECT)` enforces the caller's signature, `enforceInterface(BRIDGE_DESCRIPTOR)`, reads the callback binder, binds Google (`Intent(ACTION).setPackage(GOOGLE).setData(overlayUri(packageName, Process.myUid()))`, `BIND_AUTO_CREATE or BIND_IMPORTANT`), and on connect sends the callback `BRIDGE_ON_CONNECTED` with a `ForwardingBinder(google)`; on disconnect / binding died `BRIDGE_ON_DISCONNECTED`. `ForwardingBinder.onTransact` checks the caller's signature, then `target.transact(code, data, reply, flags)`. `onUnbind` unbinds every Google connection.
- [ ] **Step 3: Verify** `./gradlew :feedbridge:assembleRelease` succeeds; `aapt2 dump xmltree --file AndroidManifest.xml` shows `debuggable=true`; `apksigner verify --print-certs` shows the PocketLauncher certificate.
- [ ] **Step 4: Commit** `feedbridge: the PocketLauncher Feed bridge to Google's Discover overlay (L19)`.

### Task 3: The overlay client in the launcher

**Files:**
- Create: `app/src/main/java/io/github/ninock/pocketlauncher/feed/GoogleOverlay.kt` (`class GoogleOverlay(binder: IBinder)` proxy; `class OverlayCallback(onScroll: (Float) -> Unit, onStatus: (Int) -> Unit) : Binder()`; `class BridgeCallback(onOverlay: (IBinder?) -> Unit) : Binder()`)
- Create: `app/src/main/java/io/github/ninock/pocketlauncher/feed/GoogleFeedClient.kt`
- Create: `app/src/main/java/io/github/ninock/pocketlauncher/home/ExternalPanel.kt`
- Modify: `app/src/main/AndroidManifest.xml` (`<queries>`: both packages)
- Test: `app/src/androidTest/java/io/github/ninock/pocketlauncher/feed/GoogleOverlayTest.kt`

**Interfaces (produces):**
- `interface ExternalPanel { val progress: Float /* snapshot state */; fun startScroll(); fun scroll(progress: Float); fun endScroll(); fun open(); fun close() }`
- `GoogleOverlay`: `startScroll()`, `onScroll(Float)`, `endScroll()`, `windowAttached(LayoutParams, IBinder, Int)`, `windowAttached2(Bundle, IBinder)`, `windowDetached(Boolean)`, `closeOverlay(Int)`, `openOverlay(Int)`, `onPause()`, `onResume()`, `setActivityState(Int)`; each catches `RemoteException`/`RuntimeException` and returns.
- `class GoogleFeedClient(activity: ComponentActivity) : ExternalPanel` with `val ready: StateFlow<Boolean>`, `fun setEnabled(on: Boolean)`, lifecycle via `DefaultLifecycleObserver` (start/stop/resume/pause/destroy), window attach via the decor view's `OnAttachStateChangeListener`; `companion fun check(context: Context): GoogleCheck`.

- [ ] **Step 1: Write the failing androidTest** `GoogleOverlayTest`: an in-process recording `Binder` receives `GoogleOverlay(recorder).onScroll(0.25f)` → code 2, flags has `FLAG_ONEWAY`, token = overlay descriptor, float 0.25; `windowAttached2(bundle, cb)` → code 14, bundle with `client_options` 15 read back, then the callback binder; `setActivityState(3)` → code 16, int 3. `OverlayCallback` given a parcel (token + code 1 + 0.5f) calls `onScroll(0.5f)`; code 2 with 1 calls `onStatus(1)`; a wrong token is refused (returns false / throws `SecurityException`).
- [ ] **Step 2: Run** `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.ninock.pocketlauncher.feed.GoogleOverlayTest` — FAIL (unresolved). (Needs the phone; if it isn't connected, compile with `:app:compileDebugAndroidTestKotlin` and run it at install time.)
- [ ] **Step 3: Implement** `GoogleOverlay`, the callbacks, `GoogleFeedClient`: route from `check()`; DIRECT binds Google with the launcher's own `overlayUri`; BRIDGE binds `BRIDGE_SERVICE` explicitly and sends `BRIDGE_CONNECT` with a `BridgeCallback`; both use `BIND_AUTO_CREATE or BIND_IMPORTANT`. Once an overlay binder and the window's attributes are both there: `windowAttached2` (`layout_params`, `configuration`, `client_options`) or `windowAttached`, then the activity state (`setActivityState` or `onResume`/`onPause`). Callbacks post to the main thread; `progress` is a `mutableFloatStateOf`; `ready` = `overlayReady(connected, status)`. `open()` → `openOverlay(1)`, `close()` → `closeOverlay(1)`. `setEnabled(false)` and `onDestroy` → `windowDetached(isChangingConfigurations)` and unbind.
- [ ] **Step 4: Run** the androidTest — PASS; `./gradlew :app:testDebugUnitTest` — PASS.
- [ ] **Step 5: Commit** `feed: Google's Discover overlay client (L19)`.

### Task 4: Home routes the panel to Google

**Files:**
- Modify: `app/src/main/java/io/github/ninock/pocketlauncher/home/HomeState.kt` (`var externalPanel: ExternalPanel?`; `openPanel`, `dragPanelBy`, `settlePanel`, `onHome`; `val homePanelProgress: Float`)
- Modify: `app/src/main/java/io/github/ninock/pocketlauncher/home/HomeScreen.kt` (home content alpha/translation from `homePanelProgress`)
- Modify: `app/src/main/java/io/github/ninock/pocketlauncher/home/HomeActivity.kt` (owns `GoogleFeedClient`; collects `viewModel.panel.mode` + `ready` → `setEnabled(mode == GOOGLE)`, `state.externalPanel = feed.takeIf { mode == GOOGLE && ready }`)
- Test: `app/src/androidTest/java/io/github/ninock/pocketlauncher/feed/GoogleRoutingTest.kt`

**Interfaces:** consumes `ExternalPanel`, `GoogleFeedClient` (Task 3), `PanelMode.GOOGLE` (Task 1).

- [ ] **Step 1: Write the failing androidTest** `GoogleRoutingTest` with a fake `ExternalPanel` on a `HomeState`: `dragPanelBy(0.1f)` twice → `startScroll` once, scrolls 0.1, 0.2; `settlePanel(0f)` → `endScroll`, our `panelProgress` stays 0; `openPanel()` → `open()`; `homeMidSwipe_endsScroll`: drag then `onHome(PRESSED_ON_HOME)` → `endScroll` then `close()`; with `externalPanel = null` the same calls move our panel.
- [ ] **Step 2: Run** it — FAIL.
- [ ] **Step 3: Implement** in `HomeState`: a swipe's running travel (`externalTravel: Float?`), started on the first `dragPanelBy` while `externalPanel != null`; `scroll(overlayScroll(travel))`; `settlePanel` ends it; `onHome` ends a running one and calls `close()` when `progress > 0`; `homePanelProgress = max(panelProgress, externalPanel?.progress ?: 0f)`.
- [ ] **Step 4: Run** — PASS; `./gradlew :app:testDebugUnitTest :core:test` — PASS.
- [ ] **Step 5: Commit** `home: the panel swipe, Open panel and HOME reach Google's Discover in Google mode (L19)`.

### Task 5: Settings › Panel

**Files:**
- Modify: `app/src/main/java/io/github/ninock/pocketlauncher/settings/SettingsCatalog.kt` (a `ResumedCheck<GoogleCheck?>`, registered in `resumedChecks`; `panelModeOptions(feed, google)`; a new `InfoRow` `google_discover_state`)
- Modify: `app/src/main/res/values{,-el,-fr}/strings.xml`

Strings (en / el / fr):
- `settings_panel_mode_google` Google Discover / Google Discover / Google Discover
- `settings_panel_mode_google_summary` Google's own panel, from the Google app / Το panel της Google, από την εφαρμογή Google / Le panneau de Google, de l'application Google
- `settings_panel_install_google_app` Install the Google app / Εγκαταστήστε την εφαρμογή Google / Installez l'application Google
- `settings_panel_install_feed_bridge` Install PocketLauncher Feed / Εγκαταστήστε το PocketLauncher Feed / Installez PocketLauncher Feed
- `settings_google_discover` Google Discover; `settings_google_discover_summary` How the launcher reaches Google's panel / Πώς ο launcher φτάνει στο panel της Google / Comment le lanceur atteint le panneau de Google
- `settings_google_discover_ready` Available / Διαθέσιμο / Disponible; `settings_google_discover_ready_debug` Available (debug build, no bridge needed) / Διαθέσιμο (debug build, χωρίς γέφυρα) / Disponible (version de débogage, sans pont); `settings_google_discover_no_google` Google app missing / Λείπει η εφαρμογή Google / Application Google absente; `settings_google_discover_no_bridge` PocketLauncher Feed missing / Λείπει το PocketLauncher Feed / PocketLauncher Feed absent

- [ ] **Step 1:** Implement; `./gradlew :app:lintRelease :app:testDebugUnitTest` — PASS (MissingTranslation clean).
- [ ] **Step 2: Commit** `settings: Google Discover in Settings › Panel (L19)`.

### Task 6: Docs, versions, ship

- [ ] README (Left panel: the Google Discover choice and the bridge), CHANGELOG 2.2.0, `docs/notes/release-1-decisions.md` L19 entries, versionCode 14 / 2.2.0.
- [ ] `./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease :feedbridge:assembleRelease`.
- [ ] Merge `google-discover` into `main` with `--no-ff`, push both.
- [ ] `adb install -r` both release APKs; on the phone: choose Google Discover, swipe right on the first page, HOME closes it, and turning the Google app off falls back to our panel. Run the two androidTests.
