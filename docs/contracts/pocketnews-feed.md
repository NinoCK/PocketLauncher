# PocketNews feed contract, version 1: what PocketLauncher relies on

PocketLauncher's News tab (the left panel, spec §5.4) draws PocketNews's headlines itself, from data PocketNews
shares (spec §6.9). This is the launcher's copy of that contract: only what the launcher uses and assumes. PocketNews's
own doc (`docs/contracts/pocketnews-feed.md` in the PocketNews repo, on its `launcher-feed` branch) is the full
description and the source of truth; where the two differ, PocketNews's implementation wins and this file is fixed.

The launcher's names live in one file, `core/src/main/kotlin/io/github/ninock/pocketlauncher/core/news/Feed.kt`
(`FeedContract`), pinned by `FeedTest`. There is no shared library: each app keeps its own copy.

## Where the launcher differs from spec §6.9

The launcher follows PocketNews's implementation, which differs from the spec in one place:

- **Two permission names.** The spec names one permission, `com.pocketnews.permission.READ_FEED`. PocketNews's
  release build declares that name, but its debug build declares `com.pocketnews.debug.permission.READ_FEED`, so a
  debug and a release PocketNews can be installed side by side (Android refuses two apps with different signing keys
  declaring the same permission). The launcher requests both, and checks the one of the build it found.

Everything else (paths, columns, calls, keys, the open-article intent) is as the spec says, with the types and
defaults PocketNews pinned (below).

## Finding PocketNews

| What | Value |
| --- | --- |
| Packages, in the order looked for | `com.pocketnews.app` (release), then `com.pocketnews.app.debug` |
| Authority | the package name + `.feed` |
| Permission | `com.pocketnews.permission.READ_FEED` (release), `com.pocketnews.debug.permission.READ_FEED` (debug); `protectionLevel="normal"` |
| Contract version needed | `1` (from `info`) |

- **Manifest.** Both packages are in `<queries>` (`<package>`), and both permissions are `<uses-permission>`. The
  launcher has no `QUERY_ALL_PACKAGES`. Its `INTERNET` (batch I) is for the search bar's Open-Meteo weather only; the
  feed and its thumbnails never go over the network.
- **Presence, on every home resume:** `PackageManager.resolveContentProvider("<pkg>.feed", 0)`, release first, then
  debug, and `checkSelfPermission` with that build's permission. When no feed provider resolves,
  `PackageManager.getPackageInfo(<pkg>, 0)` (release, then debug; visible through the same `<queries>`) tells an
  installed PocketNews older than 1.3.0, which has no provider yet, from no PocketNews at all. No provider call is made
  for any of this, so PocketNews isn't started just because home came back.
- **The version, when the News tab connects:** `call("info")`. Its `contract_version` (Int) below 1, a missing key or
  a `null` bundle (a provider without `info`) means *too old*. Version 1 is the first with a provider, so in practice
  *too old* is the installed-but-no-provider case above.
- **The states the launcher shows** (`core` `feedStatus`):

  | Provider? | Package installed? | Permission? | `info` | State | The tab and settings say |
  | --- | --- | --- | --- | --- | --- |
  | no | no | – | – | missing | *Install PocketNews* |
  | no | yes (older than 1.3.0) | – | – | too old | *Update PocketNews* |
  | yes | yes | denied | – | permission missing | *Reinstall PocketLauncher to connect to PocketNews* |
  | yes | yes | granted | `SecurityException` | permission missing | the same |
  | yes | yes | granted | throws anything else | missing | *Install PocketNews* |
  | yes | yes | granted | version < 1 | too old | *Update PocketNews* |
  | yes | yes | granted | version ≥ 1 | ready | the headlines |

- **Why "permission missing" happens:** a normal permission is granted when the requesting app is installed or
  updated. If PocketLauncher was installed before any PocketNews 1.3.0+, it doesn't hold `READ_FEED` until it is
  reinstalled or updated.
- **Settings.** In Settings › Panel, *News only* and *Cards and news* can't be chosen unless PocketNews is ready; they
  say which of the above is missing instead. In *Cards and news* mode with PocketNews not installed at all, the panel
  shows the cards alone, without a tab row; a PocketNews that is too old (or hasn't let the launcher in) keeps the News
  tab, which says what to do. Settings › Panel checks once per resume, and only while its rows show (the other
  settings screens never call into PocketNews): presence, then `info` only when PocketNews is there and lets the
  launcher in, one check shared by both rows.

## Talking to the provider

Every call goes through an **unstable** `ContentProviderClient`
(`ContentResolver.acquireUnstableContentProviderClient`), never through `ContentResolver.query`/`call`/`openFile`
directly: those hold a *stable* reference while a cursor or a file is open, and Android kills a client holding a stable
reference when the provider's process dies. Every call is caught; nothing PocketNews does can crash the launcher.

While the News tab is shown, the launcher also holds one unstable client, which keeps PocketNews's process at the
launcher's priority while a refresh runs (PocketNews has no foreground service); it is released when the tab hides.

### `content://<authority>/topics`

Read columns, by name: `id` (TEXT, a `Category` name such as `WORLD`), `label` (TEXT, in PocketNews's language),
`position` (INTEGER). The chips are *All* (the launcher's own) and then these, by `position`. Rows without an id or a
label are skipped.

### `content://<authority>/headlines?topic=<id>&limit=50`

`topic` is left out for *All*. A topic that disappeared from `topics` (switched off in PocketNews) falls back to *All*.
The launcher always asks for 50 (PocketNews: 1–500, 100 when left out).

Read columns, by name (a missing column reads as absent):

| Column | Type | Use |
| --- | --- | --- |
| `id` | TEXT | the row's key, `OPEN_ARTICLE`'s `article_id`, `save`'s `arg`, the thumbnail path |
| `title` | TEXT | the headline |
| `source_name` | TEXT | shown with the time |
| `language` | TEXT | kept, not shown |
| `published_at` | INTEGER epoch ms, or NULL | "2 h", "3 d", or a date after a week; nothing when NULL |
| `link` | TEXT (http/https) | `OPEN_ARTICLE`'s `link`, and Share |
| `has_image` | INTEGER 0/1 | 1: a thumbnail is asked for |

Order is PocketNews's (newest first). Rows without an id, a title or an http(s) link are skipped, and an id is shown
once.

### `content://<authority>/thumbnails/<id>`

Opened with `ContentProviderClient.openFile(uri, "r")`. A cached thumbnail comes back as a file; otherwise as a pipe
PocketNews fills when the image is ready (up to 30 s). The launcher:

- asks for it only while the panel shows; hiding the panel cancels a load, and a read in progress stops within a
  quarter of a second (it polls in slices);
- reads it on a background dispatcher, at most four at a time, polling the descriptor with a 35 s deadline, at most
  2 MB, then calls `checkError()` (PocketNews closes the pipe with an error when an image can't be made);
- decodes it with `ImageDecoder` at the size it is shown (72 dp, shorter side), and keeps it in a 16 MB memory cache;
- treats `FileNotFoundException` (from `openFile`: no image, or one that failed lately), an `IOException` while
  reading, the deadline and anything else as *no image*, and doesn't ask again for that id for 5 minutes; a quiet
  placeholder shows meanwhile.

### Calls

`ContentProviderClient.call(method, arg, extras)`:

- **`info`** → `contract_version` (Int), `last_refreshed_at` (Long, epoch ms, 0 = never), `refreshing` (Boolean).
- **`refresh`** → the same bundle. Asked when the News tab opens and `last_refreshed_at` is more than 15 minutes old,
  and on pull to refresh. PocketNews refreshes only when its headlines are stale; when nothing was started
  (`refreshing` false) the launcher says the headlines are up to date, and when the call itself failed, that PocketNews
  couldn't be asked. While `refreshing` is true the pull indicator shows, until a change notice says the refresh ended
  (or, at most, 45 s).
- **`save`**, with the article id in `arg` → `saved` (Boolean). *Save for later* in a headline's long-press menu.

### Change notices

A `ContentObserver` on `content://<authority>/headlines` (descendants included), registered only while the News tab is
shown. Each burst of notices (merged over 250 ms) reloads the topics, the chosen topic's headlines and `info`.

## Opening an article

```kotlin
Intent("com.pocketnews.app.action.OPEN_ARTICLE")
    .setPackage(detectedPackage)          // com.pocketnews.app or com.pocketnews.app.debug
    .putExtra("article_id", headline.id)
    .putExtra("link", headline.link)      // the same row's link
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
```

PocketNews's reader opens in its own task, out of recents; Back returns to the launcher, whose panel is still open
(the panel closes on HOME, not when another app opens over it).

*Share* in a headline's menu is the launcher's own `ACTION_SEND` (text/plain: the link, the title as the subject),
through the system's chooser.

## Dormant while hidden

Nothing above runs while the News tab isn't shown, or while home's window is stopped with the panel open (after a
headline was tapped, say): no provider is held or called, no observer is registered and no thumbnail is read (a read
in flight stops within a quarter of a second when the tab disconnects), except the presence check on home's resume
(package manager only). The ages shown ("2 h") come from a clock read whenever the panel shows and every minute while
it does.
