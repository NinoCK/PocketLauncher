# PocketLauncher Feed: the bridge to Google's Discover overlay

PocketLauncher Feed (`io.github.ninock.pocketlauncher.feed`, module `:feedbridge`) lets a release PocketLauncher show
Google's Discover panel (L19). The Google app (`com.google.android.googlequicksearchbox`) serves its launcher overlay
only to system launchers, Google-signed apps and **debuggable** apps. The bridge is a debuggable release build, signed
with PocketLauncher's own key; it can't be on the Play Store, and is installed with adb like every Pocket app.

A debug PocketLauncher is debuggable itself and binds the Google app directly; it never uses the bridge.

The launcher's side of these values is `GoogleOverlayContract` in `:core`; the bridge keeps its own copy.

## Finding it

- The launcher uses the bridge only when the package is installed **and** `checkSignatures(launcher, bridge)` is
  `SIGNATURE_MATCH`. Both apps list each other's packages in `<queries>` where needed.

## Binding

- Explicit component `io.github.ninock.pocketlauncher.feed/.FeedBridgeService`, flags
  `BIND_AUTO_CREATE | BIND_IMPORTANT`.
- Its binder, `io.github.ninock.pocketlauncher.feed.IFeedBridge`, has one call:
  - `1` `connect(IBinder callback)`, one-way.
- The bridge binds Google's service (action `com.android.launcher3.WINDOW_OVERLAY`, package
  `com.google.android.googlequicksearchbox`, data `app://io.github.ninock.pocketlauncher.feed:<bridge uid>?v=7&cv=9`)
  and calls `callback` (`io.github.ninock.pocketlauncher.feed.IFeedBridgeCallback`), one-way:
  - `1` `onConnected(IBinder overlay)`: a binder that passes every transaction to Google's `ILauncherOverlay`
    unchanged (same code, data, reply and flags);
  - `2` `onDisconnected()`: Google's service went, refused the binding, or couldn't be bound.
- When the launcher unbinds the bridge, or its process dies, the bridge unbinds Google.

## Who may call

- Every call on the bridge's binder and on each forwarding binder checks
  `checkSignatures(callingUid, bridgeUid) == SIGNATURE_MATCH`, and throws `SecurityException` otherwise.
