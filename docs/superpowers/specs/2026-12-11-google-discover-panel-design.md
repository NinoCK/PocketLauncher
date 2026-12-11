# Google Discover as the left panel (design)

Approved by the owner in chat on 2026-12-11 ("Ναι, φτιάξ' το"), after the approach and the design below were laid out.

## Intent

The owner wants to choose, in Settings, between PocketLauncher's own left panel and Google's Discover panel (the page
the Google app draws when you swipe right on a Pixel's home screen).

- **Goal:** a fourth choice, *Google Discover*, in Settings › Panel. With it, the swipe that opens our panel (right on
  the first page, or from the left edge) opens Google's instead, following the finger; *Open panel* actions too.
- **Non-goals:** Google's search box, voice hotword, `startSearch`, or anything else of the Google app's launcher API.
- **Anti-goals:** a launcher that breaks when Google changes something. Our panel must always take over when Google's
  can't be reached; nothing else of home may depend on the Google app.

## Constraints

- Google has no public API for this. The Google app (`com.google.android.googlequicksearchbox`) serves its overlay
  service (action `com.android.launcher3.WINDOW_OVERLAY`) only to system launchers, Google-signed ones, and apps
  marked **debuggable**. Every third-party launcher (Nova, Lawnchair, Smart Launcher) uses a small debuggable
  companion app, a *bridge*, that binds Google's service and forwards calls. It can't be on the Play Store, which
  is no problem here: every Pocket app is installed with adb.
- Google may break it in any update.
- PocketLauncher is MIT. The protocol facts (descriptors, transaction codes, intent, bundle keys) come from reading
  Lawnchair's and Lawnfeed's sources; the code is our own.

## Approaches

1. **A bridge app (chosen).** A tiny separate app, `io.github.ninock.pocketlauncher.feed`, built debuggable, signed
   with PocketLauncher's key. The launcher stays a normal release build.
2. **Make PocketLauncher's release build debuggable.** No second app, but it opens the launcher's data to `adb
   run-as`, turns off optimisations, and marks the whole home app as a debug build. Rejected.
3. **Neo Feed or another Discover replacement.** It isn't Google's panel, which is what the owner asked for. Rejected.

## Design

### The bridge (new module `:feedbridge`)

- No activity, no icon. One exported service, `FeedBridgeService`.
- Its binder takes one call, *connect(callback)*. The caller must have the bridge's own signing certificate
  (`checkSignatures(callingUid, myUid)`), otherwise it gets a `SecurityException`.
- On connect it binds Google's overlay service with `app://<bridge package>:<bridge uid>?v=7&cv=9` and hands the
  launcher a forwarding binder: each transaction is passed through unchanged (same code, data, reply, flags). The
  forwarding binder checks its caller the same way.
- When the launcher unbinds, the bridge unbinds from Google.
- Release build: `isDebuggable = true`, minify off, signed with `keystore.properties`. Version 1.0.0.

### The launcher

- **`GoogleFeed` (app, `feed/`):** finds the route — the launcher itself when it is debuggable (debug builds),
  else the bridge when it is installed and signed with the launcher's certificate — and Google's service and its
  `service.api.version` meta-data. It binds while home is started, and keeps:
  - a hand-written `ILauncherOverlay` proxy: `startScroll` 1, `onScroll` 2, `endScroll` 3, `windowAttached` 4,
    `windowDetached` 5, `closeOverlay` 6, `onPause` 7, `onResume` 8, `openOverlay` 9, `windowAttached2` 14,
    `setActivityState` 16, all one-way, descriptor `com.google.android.libraries.launcherclient.ILauncherOverlay`;
  - an `ILauncherOverlayCallback` binder (`overlayScrollChanged` 1, `overlayStatusChanged` 2);
  - the window's attach: API ≥ 3 sends `windowAttached2` with `layout_params`, `configuration` and
    `client_options` = 1|2|4|8, else `windowAttached`; API ≥ 4 sends `setActivityState` (1 started, 2 resumed),
    else `onResume`/`onPause`; `windowDetached` when the window goes.
  - **ready** = connected and the last status had bit 0 set.
- **Gestures:** in Google mode, while ready, a claimed panel swipe sends `startScroll`, then `onScroll(p)` with p the
  swipe's travel as a fraction of the width (0–1), then `endScroll`; Google settles it. *Open panel* sends
  `openOverlay(1)`. Home (the HOME button, a screen-off return) sends `closeOverlay(1)`.
- **Home under it:** Google's `overlayScrollChanged(p)` moves and fades home's content exactly as our panel's
  progress does.
- **Fallback:** in Google mode while not ready, everything opens our panel (Cards), as before.

### Settings › Panel

- `PanelMode.GOOGLE` (*Google Discover*, "Google's own panel, from the Google app"). It can be chosen only when the
  Google app's overlay service is there and a route exists; otherwise its row says why: *Install the Google app*,
  *Install the PocketLauncher Feed bridge*, or *Checking…*.
- An info row, *Google Discover*: Connected / Not connected / the missing piece.
- Strings in English, Greek and French.

## Left to the builder

File layout, names, the exact strings, how the claim reaches `GoogleFeed`, and tests: the routing and choice logic
in `:core` (JVM), the binder parcels by unit tests where Android allows, and the whole on the phone.
