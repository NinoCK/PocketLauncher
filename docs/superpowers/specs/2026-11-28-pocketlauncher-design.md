# PocketLauncher — Design

Date: 2026-11-28 · Status: approved

## 1. What this is, and why

PocketLauncher is an Android home screen for the Pocket family of apps (PocketSearch, PocketNews,
PocketCode). The Pocket apps are separate apps that work together, and the launcher is where they
meet:

- **Search is PocketSearch.** Every search entry point in the launcher opens PocketSearch's own
  overlay, the same one the assistant gesture opens.
- **The left panel can be PocketNews.** Swiping right from the first home page reveals a panel with
  two tabs: *Cards* (widgets, media, calendar) and *News* (PocketNews headlines, drawn by the
  launcher from data PocketNews shares).

PocketLauncher has the feature set of a full modern launcher: grid, dock, pages, widgets, folders,
drawer, gestures, a side panel. It is written from scratch in Jetpack Compose with **Material 3
Expressive** and released under the **MIT license**, so anyone can do anything with it.

It must also stand on its own. Someone who installs only PocketLauncher gets a complete launcher.
Search falls back to a built-in app search, and the News tab is hidden until PocketNews is
installed.

**Success** is the owner using it every day as their default home screen. Swiping right gives cards
and news, and search is PocketSearch. It should feel Expressive (spring motion, shape morphing) and
never lose a layout or stall.

## 2. Goals, non-goals, anti-goals

### Goals (first release)

- **Home:** becomes the default home app (role prompt on first run).
  - Pages with an adjustable icon grid (columns, rows, icon size, labels on/off).
  - A dock and a page indicator.
  - A search pill under the dock (can be turned off).
- **Editing:**
  - Drag and drop of apps, shortcuts, folders and widgets across pages and the dock; other items
    move out of the way.
  - Folders: drop an app on an app; rename; reorder inside; drag out.
  - Widgets: add from a picker, move, resize, remove, reconfigure.
  - Add and remove pages. Empty pages are dropped automatically.
- **Drawer:**
  - Opened by swiping up; vertical A–Z grid with a fast scroller and letter bubble.
  - A row of recent apps at the top.
  - A Work tab when a work profile exists, greyed with a resume toggle when paused.
  - Hidden apps, managed in settings.
  - Drag from the drawer onto home.
- **Long-press menu on an app:** its app shortcuts (pinnable to home), App info, Uninstall, Hide,
  and *Edit* (rename the label).
- **Search:**
  - Entry points: the home pill, the drawer's search field, a swipe-down gesture (when set to
    search) and typing on a hardware keyboard on home.
  - All of them open PocketSearch's overlay, with any typed text prefilled.
  - Without PocketSearch installed, a built-in search shows on top of the drawer and filters apps.
- **Left panel:**
  - Two tabs, Cards and News. A setting picks *Cards only*, *News only* or *Both (tabs)*.
  - **Cards:** media controls, calendar (next 7 days), and any widget as a card. Reorder by
    long-press drag, set a widget card's height, remove with undo.
  - **News:** PocketNews headlines with topic chips and pull to refresh. Tap opens the article in
    PocketNews's reader; long-press offers *Save for later* and *Share*.
- **Look:**
  - `MaterialExpressiveTheme` with wallpaper (dynamic) colours, plus light, dark or follow-system.
  - Expressive spring motion and shape morphing, e.g. a folder opening out of its icon.
  - Icon shapes: system, circle, squircle, rounded square, and a few Material shapes.
  - Themed (monochrome) icons on Android 13+.
- **Gestures:**
  - Swipe up opens the drawer.
  - Swipe down opens notifications or search (a setting; notifications by default).
  - Double-tap locks the screen. It is off by default and needs the accessibility service, which
    is explained when it's enabled.
  - Swipe right on page 1 opens the panel.
  - The Home button while on home closes whatever is open, then goes to the default page.
- **Settings:** its own screen, with sections Home, Dock, Drawer, Search, Panel, Icons & look,
  Gestures, Hidden apps and About. Sliders that change the grid show a live preview.
- **Safety:** automatic rolling snapshots of the layout. A snapshot is taken before any reset. A
  layout the app can't read is never overwritten.

### Non-goals (later releases, in rough order)

- icon packs and notification badges;
- drawer tabs, groups and folders inside the drawer;
- more gestures (pinch, two-finger) and page scroll effects;
- backup and restore: to a file, through Android's own backup when moving to a new phone, and
  import from Nova, Lawnchair or Smart Launcher;
- starred contacts and custom app/shortcut cards in the panel; a multi-page dock;
- private space (Android 15);
- layouts designed for landscape, tablets and foldables;
- sharing hidden apps, renamed labels and app shortcuts with PocketSearch, so its results match
  the launcher;
- PocketNews (or other Pocket apps) drawing their own panel UI inside the launcher
  (`SurfaceControlViewHost`). This would be a later, more general plugin system.

### Anti-goals (a failure even if it works)

- **A derivative of Supernova.** Supernova (AGPL-3.0) was studied to learn how a launcher solves
  these problems. No code, strings, assets or names come from it, nothing is translated from it, and
  its file and class structure is not mirrored. PocketLauncher is written fresh.
- **Copyleft dependencies.** Only permissively licensed dependencies (Apache-2.0, MIT, BSD), so the
  MIT license holds.
- **Network access.** The launcher has no `INTERNET` permission. A launcher sees every app and
  every launch, so it should not be able to send anything anywhere. News images come through
  PocketNews (§6.9).
- **Mandatory accessibility.** The accessibility service is used only for actions that need it
  (lock, and the notifications fallback), and only when the user turns those on.
- **Feeling slow:** a blank first frame, icons popping in, a drawer stall after the system kills the
  app overnight, or dropped frames while swiping.
- **Losing a layout,** after an update, a crash or a grid change.

## 3. Constraints

- **Platform:** Android 10+ (`minSdk 29`, same as PocketSearch). `targetSdk`/`compileSdk` the same
  as PocketNews (target 36, compile 37).
- **Screens: portrait phones only** (the owner's decision).
  - Home is locked to portrait.
  - On large screens (tablets, unfolded foldables), Android 16 ignores that lock for apps
    targeting 36. There the launcher stays usable without being designed for it: the grid is
    computed from the screen size, and a size change is handled as a grid change (§5.1).
  - No landscape or wide-screen layouts, and nothing per orientation is stored.
- **Stack, matching PocketNews:**
  - Kotlin 2.4.21, AGP 9.5.3, KSP;
  - Compose BOM 2026.11.01 (Material 3 1.5: `MaterialExpressiveTheme`, `MotionScheme`);
  - Room 2.8.5, DataStore 1.3.0, coroutines 1.11, kotlinx.serialization 1.13;
  - a Gradle version catalog.
- **Identity:**
  - app ID `io.github.ninock.pocketlauncher`; debug builds use the `.debug` suffix and install
    side by side;
  - repo `github.com/NinoCK/PocketLauncher`;
  - `LICENSE`: MIT, "Copyright (c) 2026 PocketLauncher Contributors", the same pattern as
    PocketCode;
  - release signing: keystore and `keystore.properties` git-ignored, the same as PocketNews.
- **PocketSearch, as it is today:**
  - package `com.bestassistant.app`;
  - the overlay is `com.fastsearch.assist.AssistActivity`, reachable by the action
    `com.fastsearch.action.SEARCH`. It reads prefilled text from `SearchManager.QUERY`;
  - it is `singleTask` with an empty task affinity, and it decides by itself whether to listen
    when opened.
- **PocketNews, as it is today:**
  - package `com.pocketnews.app` (debug `com.pocketnews.app.debug`), `minSdk 26`;
  - headlines are cached in Room (`feed_items`); topics are the `Category` enum;
  - the reader opens by article id (`ReaderRoute(id)`);
  - it refreshes only while the app is open (`refreshIfStale`, 15 minutes), and it shares nothing
    with other apps. §6.9 adds the sharing.

## 4. Approaches considered

### 4.1 Search: PocketSearch's overlay (chosen by the owner)

- **Chosen: open PocketSearch's overlay** for every search entry point.
  - One search experience on the phone, whether started from the launcher or the assistant
    gesture.
  - No changes to PocketSearch.
- **Rejected: draw results inside the launcher, supplied by PocketSearch.** Results would look
  native, but it needs a results interface added to PocketSearch, and the owner wants the overlay
  as it is.
- **Consequence:**
  - A normal app can't see the launcher's hidden apps, renamed labels, app shortcuts or
    private-space apps. So in the first release PocketSearch still lists apps that are hidden in
    the launcher.
  - Sharing that list is a later release (§2).
  - When PocketSearch is missing, a built-in app search takes over (§6.8).

### 4.2 News panel: the launcher draws it from data PocketNews shares (chosen by the owner)

- **Chosen: PocketNews shares data, the launcher draws it.**
  - PocketNews adds a small read-only provider of topics, headlines and thumbnails, plus an intent
    that opens an article in its reader. The launcher draws the News tab in its own M3 Expressive
    style.
  - Swiping the panel in and out follows the finger exactly, and the panel looks like the rest of
    the launcher.
  - The changes to PocketNews are small.
  - The cost: the headline list is drawn twice (once in each app), so PocketNews redesigns don't
    carry over by themselves.
- **Rejected for now: PocketNews draws its own feed inside the panel** with `SurfaceControlViewHost`
  (Android 11+, similar to how Google's Discover feed is attached to Pixel launchers).
  - It is the truest plugin, but touches go to PocketNews, so swipe-to-close has to be handed back.
  - It needs Android 11 and a fragile service connection.
  - Kept as a later option (§2).
- **Rejected: a PocketNews widget filling the panel.** Widgets can't do Expressive motion and have
  limited scrolling and images.

### 4.3 UI: one window, all Compose (builder's direction, set here)

- **Chosen: one Compose tree in one window.** Home, drawer, panel, folders, menus, the widget picker
  and edit mode are all drawn there as layers.
  - No `Popup`, `Dialog` or `ModalBottomSheet` inside the home activity, since each of those opens
    a separate window.
  - The study showed that routing touches between windows is the largest single source of
    complexity and bugs in a launcher.
  - Widgets are the only Android Views, hosted through `AndroidView`.
- **Rejected: a classic View-based UI.** It has more existing examples, but it doesn't fit M3
  Expressive or the other Pocket apps.

### 4.4 Storage: Room for the layout, DataStore for settings

- **Chosen: Room for the layout.** Per-row writes and transactions mean a drop changes one or two
  rows.
- **Chosen: DataStore for settings,** declared once in a single settings registry.
- **Usage data (recents, launch counts) gets its own store,** so launching an app never rewrites
  the layout.
- **Rejected: the whole layout as one JSON document in DataStore.** It is simple, but every drop
  rewrites everything, and partial updates race.

## 5. The experience in detail

### 5.1 Home screen

```
┌──────────────────────────┐
│ 9:41               ▾ ◔ ▮ │  status bar (transparent, icons follow wallpaper)
│                          │
│   ▢    ▢    ▢    ▢    ▢  │  icon grid, page 1 of n
│   ▢    [ widget 4×2   ]  │
│        [              ]  │
│   ▢    ▢    ▢            │
│                          │
│           • ○ ○          │  page indicator
│   ▢    ▢    ▢    ▢    ▢  │  dock
│  ( G  Search…       🎤 )  │  search pill → PocketSearch
└──────────────────────────┘
```

- **Grid:**
  - Defaults come from the screen size (about 5 columns on a typical phone). Columns can be set
    from 3 to 8 and rows from 3 to 10.
  - Changing the grid never destroys a layout. *(My call; the reviewer asked.)*
    - **Fitting:** changing the grid first takes a snapshot. Stored positions stay as they are,
      and a fitted layout is computed for the new grid and shown.
    - **Going back** to the old grid before any edit restores the original exactly.
    - **The first edit** (any drop, resize or removal) while a fitted layout is showing saves the
      fitted positions of all items as the new layout. The original then lives only in that
      snapshot.
    - **What doesn't fit:** a widget wider or taller than the new grid shrinks to fit if its
      minimum size allows, otherwise it moves to a new page. Icons that run out of cells flow onto
      new pages, in reading order. Nothing is ever hidden or dropped.
- **First run:**
  - A short onboarding asks to become the default home app.
  - It builds a first layout: dock = phone, messages, browser and camera, resolved by role or
    intent; page 1 = a few common apps.
- **Long press:**
  - Long press on empty space enters **edit mode**: pages shrink, with *Widgets*, *Wallpaper*
    (system picker), *Home settings* and an add-page slot.
  - Long press on an icon opens its menu (§2). Moving the finger past a small threshold turns the
    same press into a drag; there is one gesture, not two.
- **Dragging:**
  - Other items move out of the way.
  - Dropping on an app makes a folder, and dropping on a folder adds to it.
  - Holding at a screen edge flips the page.
  - The top of the screen shows *Remove* and *Uninstall* targets.
  - The layout is written once, on drop.
- **Folders** open in place as a card that grows out of the folder icon (Expressive shape morph).
  The name can be edited, apps reordered inside and dragged out. A folder left with one app turns
  back into that app.
- **Widgets:**
  - The picker is an in-tree sheet, grouped by app, with search.
  - A placed widget shows resize handles after a long press. Its menu offers Remove, Resize and
    Reconfigure (when the widget supports it).

### 5.2 Drawer

- **Opening and closing:** swipe up anywhere on home outside a scrolling widget. The drawer follows
  the finger, and release settles with a spring based on the finger's speed. It closes by swiping
  down at the top of the list, by Back, or by the Home button.
- **Top:** a search field, then a recents row (the most recently launched apps), then the A–Z
  grid. *(1.5: the field can sit at the bottom instead, over the keyboard, its results then lined
  up from the bottom; Settings › Drawer › Search bar position.)*
- **Where recents come from** *(my call; the reviewer asked)*:
  - Apps opened from PocketSearch's overlay are started by PocketSearch, so the launcher never sees
    those launches.
  - With **usage access** granted (`PACKAGE_USAGE_STATS`, special access the user grants in system
    settings), the row uses the system's record (`UsageStatsManager`), so it covers launches from
    anywhere.
  - Without it, the row uses the launcher's own record.
  - A one-time hint in the recents row, and a row in *Settings › Drawer*, offer to grant it.
- **Tabs:** *All | Work* when a work profile exists.
- **Search field:** with PocketSearch, a tap opens its overlay. Without it, typing filters the
  drawer in place.
- **Long press** gives the same menu as on home; dragging out of the drawer drops onto home.

### 5.3 Search

- **One function.** Every entry point calls one `openSearch(initialText?)`.
- **With PocketSearch:** start the activity for action `com.fastsearch.action.SEARCH`, passing
  `SearchManager.QUERY` when there is text, with a custom enter animation.
  - **Hardware keyboard:** typing on home starts it with the first character.
- **Without PocketSearch** (no activity resolves for that action): the built-in search layer opens
  over the drawer.
  - Apps are matched by, in order: prefix, word start, substring, initials, then one-typo
    matches.
  - Enter launches the top result.
- **Setting:** *Settings › Search* shows which one is in use (*PocketSearch* or *Built-in*) and
  offers to switch to built-in even when PocketSearch is installed.

### 5.4 Left panel

```
┌──────────────────────────┐   ┌──────────────────────────┐
│   [ Cards ]     News     │   │    Cards     [ News ]    │
│ ┌──────────────────────┐ │   │ All · World · Tech · …   │  topic chips
│ │ ♪ Song — Artist ⏮⏯⏭ │ │   │ ┌───┐ Headline title …   │
│ └──────────────────────┘ │   │ │img│ Source · 2h        │
│ ┌──────────────────────┐ │   │ └───┘                    │
│ │ Today                │ │   │ ┌───┐ Another headline … │
│ │ 10:00 Stand-up       │ │   │ │img│ Source · 3h        │
│ └──────────────────────┘ │   │ └───┘                    │
│ ┌──────────────────────┐ │   │          …               │
│ │   (a widget card)    │ │   │                          │
│ └──────────────────────┘ │   │                          │
│        + Add card        │   │                          │
└──────────────────────────┘   └──────────────────────────┘
```

- **Opening:** a swipe right on page 1, or from the left edge of any page, pulls the panel in
  following the finger. Home fades and the wallpaper dims. It closes by swiping left, Back or Home.
- **Not a page:** the panel is a layer with its own 0–1 progress, not a page of the home pager.
- **Tabs:** an Expressive tab row, shown only in *Both* mode. The last tab used is remembered.
- **Cards tab:**
  - *Media* shows the playing session, with title, artist, artwork and controls. It needs
    notification access, and a button inside the card asks for it.
  - *Calendar* shows the next 7 days, up to 5 events. It needs calendar permission, asked for
    inside the card.
  - *Widget cards* hold any widget; their height can be adjusted.
  - *Add card* is at the bottom. Long-press drag reorders cards, and remove offers Undo.
- **News tab:**
  - Topic chips (*All* plus the topics enabled in PocketNews), then a list of headlines: thumbnail,
    title, source, relative time.
  - Pull to refresh shows the Expressive loading indicator.
  - Tap opens the article in PocketNews's reader. Long-press offers *Save for later* and *Share*.
  - **Refresh:** opening the tab asks PocketNews to refresh if the headlines are older than 15
    minutes.
  - **Missing or too-old PocketNews:** *News only* and *Both* can't be chosen. The setting says
    *Install PocketNews* or *Update PocketNews*.
- **Dormant while hidden:** panel data sources (media, calendar, news) connect only while the panel
  is visible.

### 5.5 Gestures and buttons

| Input | Default |
|---|---|
| Swipe up | Open drawer |
| Swipe down | Open notifications (setting: notifications / search) |
| Double tap | Off (setting: lock screen) |
| Swipe right on page 1, or from the left edge | Open panel |
| Home button, already on home | Close the top layer; if none, go to the default page |
| Home button, coming back from an app | Show home quietly, reset to the default page |
| Back | Close the top layer; never passed on to the system |

- **Opening notifications:**
  - First try the platform's status-bar expand with `EXPAND_STATUS_BAR`. This is a non-SDK call,
    so check it's available and turn it off after the first failure.
  - Otherwise fall back to the accessibility service's notifications action, when it's enabled.
- **Locking:** uses the accessibility service's lock-screen action.

### 5.6 Look and feel

- **Theme:**
  - `MaterialExpressiveTheme` with `MotionScheme.expressive()`.
  - Dynamic colour on Android 12+. On 10–11, a scheme from a fixed brand seed.
  - Light, dark or follow-system, switched without recreating the activity (widgets make
    recreation expensive).
- **Typography:** system font with the same Expressive weights PocketNews uses.
- **Icons:** baked off the main thread into a bitmap with the chosen shape (and the themed tint on
  13+).
  - Adaptive icons are reshaped from their layers.
  - Legacy icons are scaled onto a plate.
  - An app without a monochrome layer keeps its normal icon when themed icons are on. No
    generated glyphs.
- **Labels:** on or off, size, one line with a fade at the overflow.

### 5.7 Settings

- **Where it lives:** its own activity in its own task, reached from edit mode, a long press on the
  home pill, or the drawer.
- **Sections:** Home (grid, icon size, labels, default page), Dock, Drawer, Search, Panel (mode,
  cards), Icons & look (shape, themed icons, theme), Gestures, Hidden apps, About (version, MIT
  license, the open-source licenses of dependencies).
- **Live preview:** the grid and icon-size sliders show a preview of a home page that updates while
  dragging, without saving until the slider is released.

## 6. Architecture

### 6.1 Modules

- **`:core`:** pure Kotlin, JVM only, no Android. It holds:
  - the layout model and its transforms (place, move, reorder with push, nearest free cell,
    resize room, folder create/dissolve, page removal);
  - grid fitting;
  - the app matcher used by built-in search;
  - drawer ordering;
  - panel card ordering.

  Everything here is unit-tested on the JVM.
- **`:app`:** the Android application: activities, Compose UI, Room, DataStore, icons, widgets,
  and the PocketSearch/PocketNews seams.
- **The PocketNews contract** is described in `docs/contracts/pocketnews-feed.md` in this repo. Each
  app keeps its own small constants file for it; there is no shared library, to keep the two repos
  independent.

### 6.2 The home activity

- **Manifest:** one `HomeActivity`:
  - `singleTask`, `stateNotNeeded`, `resumeWhilePausing`;
  - `configChanges` covering orientation, screen size, keyboard and navigation, but not
    `uiMode` or density;
  - wallpaper shown through the theme; edge to edge.
- **One state holder:**
  - which layer is up: home, drawer, panel, folder, menu, widget picker, edit mode, search
    fallback;
  - the progress values of the drawer and panel;
  - which part currently owns the gesture.

  Fast-changing data (launch counts, current page, media position) is kept in separate flows, so a
  change there doesn't recompose the whole screen.
- **One gesture arbiter** at the root, observing in the initial pointer pass. It claims the gesture
  only once the finger has moved past touch slop, and the direction is fixed at that point:
  - horizontal: pager, or panel on page 1;
  - up: drawer;
  - down: notifications or search.

  Classification is by distance, not velocity. A widget that scrolls keeps its own gesture.
  **Prototype this first** (§8, M1): check whether Compose ancestors still see events after a
  widget's View disallows interception.
- **One action dispatcher** for everything a gesture, button, menu item or card can do: open
  drawer, open search(text), open panel, open notifications, lock, launch an app, launch a
  shortcut, open settings.
- **HOME intents:** tell a press made while already on home from a return from an app, using
  `FLAG_ACTIVITY_BROUGHT_TO_FRONT`, whether the activity was stopped, and window focus. Treating
  every HOME the same is a known source of bugs.
- **Default home:** `RoleManager` (always available at API 29+). The old instance finishes after
  the role is granted.

### 6.3 Data

- **Room tables:**
  - `pages`: id, position.
  - `items`, one row per placed thing:
    - identity: UUID id; type (app, shortcut, folder, widget); container (page, dock, folder) and
      container id;
    - position: cell x/y and span w/h, rank inside a folder, z order;
    - target: component, user **serial number** (never a `UserHandle`), shortcut id, widget id and
      provider;
    - edits: label override.
  - `panel_cards`: id, type (media, calendar, widget), widget id/provider, height, position.
- **One writer.** Every layout change is a `:core` transform, applied by a single serialized writer
  inside a transaction, off the main thread. The UI never writes from state that may lag behind
  the database.
- **Settings:** DataStore, through a single registry where each setting is declared once (key,
  type, default). Reading, writing, reset and, later, backup all go through it.
- **Usage** (recents, launch counts): its own small store.
- **Snapshots:**
  - the layout is exported to app storage automatically (rolling, the last few) and before any
    reset;
  - on startup, a database the app can't read is kept aside, never overwritten, and the newest
    snapshot is restored.

### 6.4 Apps, profiles, shortcuts

- **Listing apps:** `LauncherApps.getActivityList` for each profile, with a `LauncherApps.Callback`
  for changes. Bursts of package events are merged into one rescan, so an older scan never
  overwrites a newer one.
- **Removal:** a placed item is removed only when its app is really uninstalled. Not when it's
  suspended, disabled, updating, archived or in a paused profile; those show greyed.
- **Work profile:** shown in the drawer's Work tab, with quiet mode paused and resumed through
  `UserManager.requestQuietModeEnabled`.
- **Private space** is not shown and must not leak into anything stored or shared.
- **App shortcuts:**
  - The long-press menu uses `LauncherApps.getShortcuts`.
  - When the user places a shortcut on home, it is pinned by merging it into that app's existing
    pinned list. `pinShortcuts` replaces the list, so it must not be called with the new shortcut
    alone.
- **Pin requests from other apps** ("Add to home screen" for shortcuts and widgets) go to a small
  transparent activity handling `CONFIRM_PIN_SHORTCUT` / `APPWIDGET_CONFIRM_PIN`. A widget is
  bound before the request is accepted.

### 6.5 Icons

- **Rendering:** one background render pipeline produces each icon as an `ImageBitmap` at "largest
  size in use × density", with shape and themed tint baked in. The main thread only looks icons
  up.
- **Caches:**
  - a memory LRU sized from the heap;
  - a disk cache whose folders are keyed by the icon settings, with each entry checked against
    the app's APK path and modified time.
- **Eviction:** a settings change or package update evicts only what it affects.
- **Startup:** icons for the first visible page and the dock are warmed before home is revealed,
  using a splash-screen keep-on condition.
- **Shapes:** `androidx.graphics:graphics-shapes`, including Material shapes.
- Badges (a later release) will be an overlay on the icon, never baked in.

### 6.6 Widgets

- **Host:** one `AppWidgetHost` with a fixed host id. Listening starts in `onStart` and stops in
  `onStop`.
- **Host views:**
  - created with the application context (some widget kinds break with an activity's inflater);
  - inflated off the main thread with `setExecutor`;
  - kept in a registry keyed by widget id, outside composition. `AndroidView` takes the view from
    the registry and only detaches it on release; a view is never recreated on recomposition.
- **Shared:** panel widget cards use the same host and registry.
- **Adding:**
  1. Check there's room.
  2. Allocate an id.
  3. `bindAppWidgetIdIfAllowed`, else the bind-permission intent.
  4. The configure activity if the widget has one.
  5. Place it.

  The pending add is kept in `SavedStateHandle` so it survives process death. The id is freed on
  any cancel.
- **Sizes:** reported from the view's measured size (`updateAppWidgetSize`, size lists on 12+).
- **Restore onto a new device is not in the first release** (it belongs with backup and restore,
  §2).
  - The layout database is excluded from Android's backup (`dataExtractionRules`), so a half-working
    restore can't happen.
  - `ACTION_APPWIDGET_HOST_RESTORED` and the rest of the restore path come later: pending-install
    items, serial-number mapping and widget-id mapping.

### 6.7 Panel sources

- **Media:** `MediaSessionManager.getActiveSessions` with the launcher's own
  `NotificationListenerService` component as the permission gate. It prefers the playing session
  and caps artwork size, and changes only when the artwork actually changes.
- **Calendar:** `CalendarContract.Instances` for the next 7 days, refreshed by a content observer.
  All-day events are stored at UTC midnight, so convert them to local midnight (otherwise the
  weekday is wrong west of UTC) and start the query a day early.
- **News:** the PocketNews provider (§6.9), watched with a content observer.
- **Dormant while hidden:** all three connect when the panel becomes visible and disconnect when it
  hides.

### 6.8 PocketSearch seam

- **Discovery:** the manifest's `<queries>` declares the intent action `com.fastsearch.action.SEARCH`.
  PocketSearch counts as present when `resolveActivity` finds a handler. That is checked again on
  every resume, since PocketSearch can be installed or removed at any time.
- **Opening:** `openSearch(text)` starts that action with `SearchManager.QUERY` when there's text,
  and `ActivityOptions.makeCustomAnimation` for the transition.
- **No changes to PocketSearch,** but one thing needs **checking**: when the overlay is open and the
  user presses Home, the overlay should close. Otherwise it stays in its own task and comes back
  later. If it doesn't close, PocketSearch needs a one-line fix (finish on `onUserLeaveHint` or
  `onStop`). This is the only possible PocketSearch change.

### 6.9 PocketNews seam: the feed contract (new in PocketNews)

PocketNews adds the following, version **1** of the contract. Its authority is the PocketNews
package name plus `.feed`, so debug and release builds don't collide.

- **Permission:**
  - PocketNews declares `com.pocketnews.permission.READ_FEED` with `protectionLevel="normal"`, and
    the launcher requests it.
  - Only public data is shared: topics and headlines. Saved articles and notes are never exposed.
  - *(Why not signature: each Pocket app is signed with its own key, and forks will be signed by
    others.)*
- **Provider:** an exported `ContentProvider`.
  - `content://<authority>/topics` returns `id`, `label` (in PocketNews's language) and
    `position`, for the topics enabled in PocketNews.
  - `content://<authority>/headlines?topic=<id>&limit=<n>` returns `id`, `title`, `source_name`,
    `language`, `published_at`, `link` and `has_image`.
    - Newest first.
    - Filtered by the user's PocketNews sources, languages and topics, as in its *All* tab.
    - Leaving out `topic` means All.
  - `content://<authority>/thumbnails/<id>` via `openFile` returns a small JPEG or WebP (about
    256 px). PocketNews fetches and caches it on request; this is how the launcher shows images
    with no network permission.
- **Calls:**
  - `info` returns `contract_version`, `last_refreshed_at` and `refreshing`.
  - `refresh` starts a refresh in PocketNews's process if the headlines are stale, and returns at
    once.
  - `save(id)` saves the article for later, as Save does in the app.
- **Change notices:** PocketNews calls `notifyChange` on the headlines URI after every refresh or
  topic change.
- **Opening an article:** an explicit intent with action `com.pocketnews.app.action.OPEN_ARTICLE`
  and extras `article_id` and `link`. *(My call; the reviewer asked.)*
  - It is handled by a **new, small reader-only activity** in PocketNews that shows the existing
    reader screen for that id, in its own task, excluded from recents.
  - Back finishes that activity and returns to the launcher's panel.
  - It is not handled by `MainActivity`. That one is `singleTask`, so the reader would open on top
    of whatever PocketNews last showed, and Back would go there instead of to the launcher.
  - If the id is gone from the cache, the activity opens `link` in Custom Tabs.
- **Versioning:** the launcher reads `contract_version` from `info`. Without the provider, or with
  a version below what it needs, it treats PocketNews as missing or too old (§5.4).
- **Launcher side:** `<queries>` names the PocketNews packages (release and debug). Presence is
  checked with `resolveContentProvider` on resume.

### 6.10 Launcher permissions

- **Requested:**
  - `REQUEST_DELETE_PACKAGES` (uninstall);
  - `EXPAND_STATUS_BAR`;
  - `READ_CALENDAR` (asked from the calendar card);
  - `PACKAGE_USAGE_STATS` (optional usage access for the recents row; granted in system settings);
  - `com.pocketnews.permission.READ_FEED`.
- **Services:**
  - the notification listener (media card; the user enables it);
  - the accessibility service (lock and the notifications fallback; the user enables it).
- **Deliberately absent:** `INTERNET`, `QUERY_ALL_PACKAGES`, contacts and phone permissions.

## 7. Testing

- **`:core` unit tests on the JVM:** geometry and fitting, reorder and push, nearest free cell,
  folder rules, page removal, the app matcher and ordering. This is where most of the logic should
  live.
- **Room:** DAO tests and a migration test from the first schema on.
- **Compose UI tests** for drawer and panel open/close, the layer stack and Back, and the
  menu-then-drag gesture.
- **A device checklist** for each release:
  - set as default home;
  - HOME press, on home and from an app;
  - widgets: bind, configure, resize, after reboot;
  - a work profile, paused and resumed;
  - process death in the middle of adding a widget;
  - on a large-screen emulator, that home stays usable and the layout survives a size change;
  - PocketSearch present and absent;
  - PocketNews present, absent and too old;
  - a cold start after the app has been killed.
- **Debug builds:** `StrictMode` set to flag main-thread disk access, so icon or database work on
  the main thread shows up.

## 8. Build order

Milestones run in this order; the builder may split them finer.

1. **Skeleton:**
   - project, theme, MIT `LICENSE`, README;
   - the default-home role, `HomeActivity` as one window;
   - the app catalog, a basic drawer that launches apps;
   - **the gesture-arbiter prototype** with a real widget inside a pager.
2. **Home:** pages, grid, dock, Room layout, drag and drop, folders, the long-press menu, app
   shortcuts, pin requests.
3. **Widgets:** the host, registry, picker, add flow, resizing, restore.
4. **Search and gestures:** the PocketSearch seam, the built-in fallback, and every gesture in §5.5.
5. **Panel, Cards tab:** media, calendar, widget cards.
6. **PocketNews feed** (in the PocketNews repo): the provider, calls, the reader-only activity for
   the open-article intent, and the contract doc.
7. **Panel, News tab.**
8. **Polish:** icon shapes, themed icons, settings with live preview, onboarding, snapshots,
   release signing.

## 9. Left to the builder

- Exact sizes, spacing, animation specs (within the Expressive motion scheme) and default grid
  formulas.
- Package layout inside `:app`, and how dependencies are wired (a small hand-written app graph is
  enough; no DI framework needed).
- Preferences or Proto DataStore; how many snapshots and how often.
- How the built-in search ranks ties.
- How the News tab lays out headlines with and without images.
