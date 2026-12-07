# Launcher-state contract, version 1: what PocketLauncher shares with PocketSearch

PocketSearch lists apps from the system, so on its own it shows the apps hidden in PocketLauncher's drawer, the apps'
own names rather than the ones given in the launcher, and none of the apps' shortcuts. With this contract PocketLauncher
shares those three things, and opens the shortcuts on PocketSearch's behalf, so PocketSearch's app results match the
drawer.

The launcher is the provider and the source of truth; PocketSearch only reads. Both repositories keep this file, the
same in both but for where each app's names live:

- PocketLauncher: `core/src/main/kotlin/io/github/ninock/pocketlauncher/core/sharing/LauncherState.kt`
  (`LauncherStateContract`), pinned by `LauncherStateTest`.
- PocketSearch: `core/src/main/java/com/fastsearch/launcher/LauncherState.kt` (`LauncherStateContract`), pinned by
  `LauncherStateTest`.

There is no shared library: each app keeps its own copy of the names.

## Finding the launcher

| What | Value |
| --- | --- |
| Packages | `io.github.ninock.pocketlauncher` (release), `.preview` and `.debug` builds of it |
| Authority | the package name + `.launcherstate` |
| Permission | none: the provider checks its caller (below) |
| Contract version | `1` (from `info`) |

- PocketSearch reads only the launcher that is the **home app** now: the package `resolveActivity(MAIN + HOME)`
  answers, when it is one of the packages above, and when `resolveContentProvider("<pkg>.launcherstate")` is that same
  package. Any other home app means nothing is shared. Its `<queries>` lists the three authorities and the home intent.
- The launcher answers only **PocketSearch**: the calling package (`ContentProvider.getCallingPackage()`, which Android
  checks against the calling uid) must be `com.bestassistant.app`, signed with PocketSearch's release key (SHA-256
  `e4b7c03a1e5b6ed52c57c7453a86c18df35857c1aad4939b22b701f74873cb8e`, checked with `hasSigningCertificate`, so a
  rotated key still counts) or with the launcher's own key (debug builds of both, made on the same machine). Anything
  else gets a `SecurityException`. A key-rotation lineage is followed; a new key without one needs a new launcher.

## `call("info")`

| Key | Type | Meaning |
| --- | --- | --- |
| `contract_version` | Int | `1`. Missing or below 1: too old, read as nothing shared |
| `sharing` | Boolean | true while Settings › Search › *Share with PocketSearch* is on (the default) and the launcher is the home app |

While `sharing` is false every path answers no rows and `shortcut_intent` no intent. PocketSearch then forgets what it
kept, at once.

## Paths

`content://<authority>/<path>`; projection, selection and sort order are ignored, and the rows come in the order below.

| Path | Columns | Rows |
| --- | --- | --- |
| `hidden` | `package` (String), `activity` (String), `user_serial` (Long) | each app hidden from the drawer |
| `labels` | `package`, `activity`, `user_serial`, `label` (String, trimmed, never blank) | each app renamed in the launcher, hidden ones left out |
| `shortcuts` | `package`, `id` (String), `user_serial`, `activity` (String or null), `short_label` (String, never blank), `long_label` (String or null), `enabled` (Int, 1 or 0) | the shortcuts of the apps the drawer shows |

- An app is the launcher's `AppKey`: package, the launcher activity's full class name, and the profile's user serial
  number (`UserManager.getSerialNumberForUser`), the same numbers in both apps. PocketSearch maps it to its own key, the
  component's short form and the serial.
- **Shortcuts** are the apps' manifest and dynamic shortcuts and those pinned on home (`LauncherApps` with
  `FLAG_MATCH_MANIFEST | FLAG_MATCH_DYNAMIC | FLAG_MATCH_PINNED`), in the profiles the launcher shows (personal and
  work, never private space), each once: by profile and package, then manifest, dynamic and pinned, each in the app's
  rank order. Cached (conversation) shortcuts are not shared. A shortcut's `activity` is the one it belongs to; when it
  is null the shortcut counts as hidden when any of its app's activities in that profile is hidden. A locked profile
  has none. `short_label` falls back to the long label, then the id.
- No icons are shared: PocketSearch shows the app's icon, marked as a shortcut.

## `call("shortcut_intent", <id>, extras)`

Extras: `package` (String) and `user_serial` (Long). Answers `contract_version` and, when the launcher will open it,
`intent`: a `PendingIntent`.

- Only the default home app may start another app's shortcuts (`LauncherApps.startShortcut`), so PocketSearch can't
  start them itself. The intent starts the launcher's `ShortcutTrampolineActivity` (not exported), an empty see-through
  activity that checks again (sharing still on, the shortcut still there and enabled, its app not hidden), starts the
  shortcut while it is in front and finishes, without an animation of its own. When the shortcut can't be opened then,
  the launcher shows *This app can't be opened*.
- No intent when nothing is shared, or the shortcut is gone, disabled, or its app hidden or in a profile the launcher
  doesn't show.
- The intent is made on demand, one per shortcut (`Intent.setIdentifier`), never for every row: the system keeps only
  so many PendingIntents per app. It is **immutable**, so PocketSearch can't redirect it. Turning sharing off makes
  intents already handed out do nothing (the trampoline checks again).

### Starting activities from the background (Android 14 and later)

- **PocketSearch sends** the intent from its overlay, in front, and lends its own right to start an activity:
  `ActivityOptions.setPendingIntentBackgroundActivityStartMode` with `MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE`
  on Android 16, `MODE_BACKGROUND_ACTIVITY_START_ALLOWED` on Android 14 and 15 (before 14 nothing is needed).
- **The launcher, which made it,** lends nothing: it is made with
  `setPendingIntentCreatorBackgroundActivityStartMode(MODE_BACKGROUND_ACTIVITY_START_DENIED)` on Android 14+ (the
  default from Android 15 for apps targeting 35+), so a home app's privileges never reach PocketSearch, and the intent
  can't be used from the background.
- **The trampoline**, in front, starts the shortcut with the launcher's own options
  (`MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS` on Android 16, `ALLOWED` on 14 and 15), as Launcher3 does for
  shortcuts and as the launcher does for widgets and the media card: Android starts a shortcut's activity on the
  publishing app's behalf and counts the launcher's right only when it says so.

## Change notices

The launcher calls `notifyChange` on `content://<authority>` (the root) when the hidden apps, the labels or the setting
change, and, about a second after the last of a burst, when apps' shortcuts change (`LauncherApps.Callback`). While
nothing is shared only the setting's own changes are told. The notices start the first time PocketSearch reads, for the
life of the launcher's process. Becoming or no longer being the home app sends no notice.

PocketSearch observes the root (with descendants) while its overlay is in front, and reads everything again on a
notice, each time the overlay comes up, and once when its process starts.

## PocketSearch's side

- Reading never holds up a search: results show from what was kept (in its private storage, never backed up) while a
  read runs in the background. A launcher that is missing, refuses (`SecurityException`), is too old, or isn't sharing
  means nothing shared, and what was kept is dropped; a read that fails otherwise (the launcher died mid-read) keeps the
  last state.
- Hidden apps are left out of the results and the suggestions. A renamed app shows the launcher's name and matches
  both it and its own name.
- Enabled shortcuts of the apps shown join the app results, in the same ranking, for typed queries (not for commands
  such as "open …"), matched by their short and long labels.
