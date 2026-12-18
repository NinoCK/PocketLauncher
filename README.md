# PocketLauncher

PocketLauncher is a fast, private home screen for Android phones, written from scratch in Kotlin with Jetpack Compose
and Material 3 Expressive. It has what a full launcher needs (pages, a dock, folders, widgets, an app drawer, gestures
and a side panel), and keeps everything it knows on the phone. Its only network use is the search bar's optional
weather, from Open-Meteo; with the weather off it never goes online.

It is the home screen of the Pocket family of small Android apps: search opens PocketSearch, and the left panel can show
PocketNews's headlines. It also stands on its own. Without the other Pocket apps it is a complete launcher with its own
app search.

The app is in English, Greek and French. On Android 13 and later its language can also be set on its own, in the
system's per-app language settings.

## Features

### Home screen
- Pages of icons and widgets, with a page indicator, a dock, and a search bar under the dock or at the top, which can
  be turned off.
- An adjustable grid: columns 3–8 and rows 3–10, or Auto from the screen size. Icon size goes from 70% to 130%, and
  app names can be turned off or resized (80–130%).
- Changing the grid never loses a layout. The layout is fitted to the new grid and shown, and going back to the old
  grid before any edit restores it exactly. Nothing is ever hidden or dropped: what doesn't fit moves to new pages.
- A default page, which the Home button returns to.
- Optionally (Settings › Home › Add new apps to home, off by default), a newly installed app gets its icon on home by
  itself: on the default page if it has a free cell, else the next page with one, else a new page at the end. An
  update, a re-enabled or restored app, hidden apps and a locked home never get one, and neither does an app that
  was already on home. Work-profile installs count.
- A first-run layout: phone, messages, browser and camera in the dock, and a few common apps on the first page.

### Editing
- **Long press an app** for its menu: with notification dots on, its newest notifications (up to three; tap one to
  open it, or dismiss it), then its app shortcuts (tap to open, or pin to home), App info, Edit (rename, or tap its
  icon to choose another), Hide, Remove and Uninstall.
- **Drag and drop** apps, shortcuts, folders and widgets across pages and the dock. Other items move out of the way,
  holding at a screen edge flips the page, and *Remove* and *Uninstall* targets appear at the top. Removals offer Undo.
- **Folders:** drop an app on an app to make one. A folder opens in place out of its icon; rename it, reorder its apps,
  or drag them out. A folder left with one app turns back into that app. From its menu a folder can also be made
  *Large · 4* or *Large · 9* (2×2 cells): its apps open straight from it, and when it holds more than its grid, the
  last slot shows the rest as tiny icons and opens the whole folder full screen: its apps fly out to three columns
  low on the screen, within the thumb's reach, over the wallpaper (home fades out); a tap on empty space closes it.
  Behind it the wallpaper is blurred, left as it is, or under a colour of your opacity (Settings › Home › Folders).
- **Edit mode:** long press empty space. Pages shrink, with buttons for Widgets, Wallpaper and Settings (the whole
  app's settings), and a slot that adds a page. Empty pages are removed automatically.
- **Widgets:** a picker grouped by app, with search and a Work label for work-profile widgets. A placed widget can be
  moved, resized with handles, reconfigured, brought to front or sent to back, and removed.
- **At a glance:** the launcher's own widget, in the picker like any other (and usable as a panel card). It shows
  today's date (a tap opens the calendar at today), the next calendar event within 24 hours with its time (a tap opens
  it), the next alarm (a tap opens its clock) and, when the search bar's Weather item is on, the weather from the last
  forecast kept. It reads the calendar only if the calendar permission was given (from the panel's calendar card), and
  never fetches the weather. Text is light or dark with the launcher's theme; a short widget shows one line under the date.
- **Widget stacks:** several widgets in one spot, one shown at a time. Hold a widget over the middle of another widget
  (or a stack) until it lights up and drop it there, or choose *Add to stack* in a widget's menu and pick one that fits
  (it joins at the stack's size). Swipe up or down on a stack for the next or previous widget, with a small position
  indicator at its side; nothing rotates by itself. The stack's menu has *Edit stack* (reorder its widgets, show one,
  or take one out, with Undo), *Resize* and *Padding* for the whole stack, and *Remove* for all of it. A stack left with
  one widget turns back into that widget. With the home screen locked, a stack still swipes but can't be changed.
- **"Add to home screen"** requests from other apps, for shortcuts and widgets.
- Accessibility actions on icons: move to the previous or next page, to or from the dock, out of a folder.
- **Swipe actions on icons:** from the long-press menu of an app or shortcut on home or in the dock, *Swipe actions*
  gives a swipe up and a swipe down on that icon an action of its own: typically another app, or one of the app's own
  shortcuts, or any of the gesture actions below. An icon without one swipes like the rest of home. Not while home is
  locked.

### Importing from another launcher
- **Settings › Home › Import from another launcher** brings over a home screen from a Nova Launcher backup
  (`.novabackup`) or a Lawnchair backup (`.lawnchairbackup`, and Lawnchair 2's `.shed`). Make the backup in that
  launcher first, then pick the file.
- A preview comes first, and nothing changes until you tap *Replace home layout*: which launcher and grid the backup
  was made on, its pages, apps and folders, the apps that aren't installed here, the widgets to add again, and anything
  left out.
- Pages keep their order, the old dock becomes the dock, and folders keep their names and the order of their apps.
  Apps are matched to those installed, and app shortcuts that still exist are pinned again. Widgets aren't imported
  (their ids belong to the old launcher); they are listed by name so you can add them from the widget list. A
  different grid is fitted as a grid change is: what doesn't fit moves to the nearest free cell or onto a new page.
- Your current layout is saved as a snapshot first, as for a reset. The file is read on the phone only, never kept:
  its database is copied to the cache, read and deleted.

### App drawer
- Swipe up for an A–Z grid with a fast scroller and letter bubble, a search field, and a row of recent apps at the top.
  Drag an app out of it onto home. The letter bar can be hidden (Settings › Drawer).
- With the optional **usage access**, the recent apps include those opened from notifications, PocketSearch or other
  apps, not only from home.
- **Top row** (Settings › Drawer): Recent (the default), Suggested or Off. Suggested ranks apps by when you tend to
  open them: recent launches count more, and those near this time of day and on the same kind of day (weekday or
  weekend) count most, so the row changes through the day. The app you just came from is left out, and the built-in
  search lists the same apps before you type. It is worked out on the phone from the launcher's own launch log
  (the last 50 launches) and, with usage access, the system's events of the last week; nothing is stored beyond those.
- A small dot in the theme's colour before the name of an app installed in the last three days and not opened
  since (in the grid, the recents and the search results); it goes the first time the app is opened from the launcher.
- **All | Work** tabs when there is a work profile. A paused work profile shows greyed, with a button to resume it.
  Work apps outside the Work tab carry the system's work badge.
- **Hidden apps** are left out of the drawer, its letters, the Work tab, recents and the built-in search. Settings
  lists them, each with Unhide.
- **Locked hidden apps** (Settings › Hidden apps › Require fingerprint or screen lock): a **Hidden apps** container at
  the very end of the All tab opens them after your fingerprint, face or screen lock, through the system's own prompt.
  They stay open until the screen goes off, you tap Lock, or PocketLauncher has been out of view for a minute; nowhere
  else shows them. Long-press one for its shortcuts, App info, Unhide and Uninstall.
- **Private space** (Android 15 and later, while PocketLauncher is the home app): a **Private space** container after
  it, locked and unlocked with a button (the system asks for the private space's own lock). Its apps show only while
  it is unlocked, never in recents, search, suggestions or on home, and nothing about them is stored. While unlocked:
  Install apps (the app store, inside the private space) and, from Android 16, a gear for its settings. From Android
  16, the system's "Hide private space when it's locked" hides the container while it is locked; there is no search
  for it, so turn that off in the system's settings to see the container again.
- Its search field always filters the drawer in place, with the built-in search's matching, whatever search is used
  elsewhere; Enter opens the top match. With PocketSearch installed and chosen, a last row passes the text on to it.
- It also finds **app shortcuts** ("New message", "Scan QR code"…), up to four, in rows under the matching apps; see
  [Search](#search).
- Optionally (Settings › Drawer), the keyboard comes up as soon as the drawer has opened.
- The search field can sit at the bottom instead (Settings › Drawer › Search bar position), above the keyboard: its
  results then line up from the bottom too, the best match right over the field, within one thumb's reach.
- A drawer column setting (3–7).
- Its background (Settings › Drawer › Background): the theme's surface, the wallpaper blurred behind the apps, the
  wallpaper dimmed, or the wallpaper as it is. Over the wallpaper the names, the search field and the status bar's
  icons switch to light or dark text, whichever is legible; where the phone can't blur across windows, Blur is a
  heavier dim.
- **Sort** (Settings › Drawer): A to Z (the default), **Most used** (launches from the launcher, plus other apps' use
  with usage access, over the last week) or **Recently installed**. The letter bar and fast scroller come with A to Z
  only; the other sorts use the whole width.
- **Your own tabs** after All and Work (Settings › Drawer › Tabs): add, rename, reorder and delete them, and choose
  their apps from a searchable list. A tab mixes personal and work apps, work ones with the work badge; the search
  field searches the tab that shows.
- **Folders in the drawer:** an app's long-press menu › Add to folder puts it in a folder (or a new one) in the All
  grid; the folder opens in place like home's, and sits among the apps by its name. Its apps aren't loose in All, but
  search still finds them. Remove from folder takes an app out; the last one out removes the folder. Hidden and
  uninstalled apps drop out of tabs and folders by themselves.

### Search
- Every way into search on home (the search bar, a swipe down when set to search, and typing on a hardware keyboard)
  opens one search, with any typed text filled in.
- With [PocketSearch](#pocketsearch) installed, that is PocketSearch's overlay. It leaves out the apps hidden from the
  drawer, shows the names given to apps here and finds the apps' shortcuts, unless Settings › Search › *Share with
  PocketSearch* is off.
- Without it, or when chosen in Settings, the built-in search takes over and opens over home. It matches app names by
  prefix, word start, substring and initials, then allows one typo, and ignores case and accents (Greek included).
  Enter opens the top result. It also has a small calculator, and a "Search the web" row when an app on the phone
  handles web searches.
- It finds **app shortcuts** too, the manifest and dynamic shortcuts of the apps it shows (not hidden apps, not a paused
  work profile), by their short and long labels with the same matching as apps. Up to four sit in rows under the
  matching apps, each with its icon, its label and its app's name; a tap starts it, a long press offers Add to home.
  Apps always rank above shortcuts, and Enter still opens the top app. The drawer's search field shows them under its
  matching apps too, whatever search is used elsewhere. They are read the first time search or the drawer opens and
  kept until an app's shortcuts change. Settings › Search › App shortcuts in search turns them off.

### Search bar
- Settings › Search bar puts it **under the dock** (the default) or **at the top**, under the status bar; the grid is
  the same either way. Edit mode's buttons and the in-home hints follow it.
- **Items:** small buttons on the bar, opposite its hint. Turn each on or off and put them in order; up to three show at
  once.
  - **Weather** (off by default): the temperature and an icon. A tap shows a card with the conditions now (feels-like,
    high and low, wind, humidity), the next 12 hours and the next 5 days. It is for your approximate location or a city
    you choose, in °C or °F (by default your region's). Data by [Open-Meteo.com](https://open-meteo.com), free and
    without an account. It is fetched only while home is in view and the item is on, at most every 30 minutes, and the
    last forecast is kept for when you're offline.
  - **Voice search** (on by default): the phone's speech recogniser; what you say is searched like typed text.
  - **Today's date**: opens your calendar at today.
  - **Flashlight**: on and off, following the quick settings tile.
  - **Settings**: opens PocketLauncher's settings.

### Left panel
- Swipe right on the first page, or from the left edge of any page. Back, Home or a swipe left on its first page
  closes it.
- **Cards:** a media card (what's playing, with its controls), a calendar card (the next 7 days, up to 5 events) and any
  widget as a card, with an adjustable height. Reorder cards by long-press drag; removing one offers Undo.
- **People card:** up to 8 people as avatars with first names (their photo, or an initial on a coloured circle). Tap
  one to call, message or open the contact. You add people with Android's own contact picker, so the launcher never
  gets to read your contacts: it keeps just the name, number and small photo of the people you pick, on the phone.
  In the panel's edit mode, the card shows its people with a handle to reorder them, Remove, and *Add person*.
- **Shortcuts card:** a grid of up to 12 apps and app shortcuts you pick (*Add* lists the apps, then an app's shortcuts),
  with the same icons as home. Apps you uninstall drop out; hidden apps are listed (marked) so you can still pick one on
  purpose. An app shortcut's row in its long-press menu also has *Add to panel*.
- **Screen time** (added from *Add card*): today's total screen time and the five apps with the most, each with a calm
  bar, from the system's usage events. It needs the optional usage access; without it the card says so and its button
  opens that setting. A tap opens Digital Wellbeing when the phone has it, else the usage access setting. It is read only
  while the card shows, once a minute, and nothing is kept.
- **Pocket cards:** cards the other Pocket apps offer, drawn by the launcher in the panel's style, added from *Add
  card* (see [Pocket cards](#pocket-cards)).
- **Edit mode:** long-press a card (or anywhere on a page with no cards). Its header has *Add card* and *Done*; nothing
  under the cards takes room. *Add card* offers People, Shortcuts, Screen time (until it is on the panel), Widget, any
  built-in card you removed, and the cards the other Pocket apps offer.
- **News:** [PocketNews](#pocketnews)'s headlines.
- **Pages:** the panel has as many pages as you like (up to 12), Cards and News in any mix, plus *Google Discover*
  as the last (see [Google Discover](#google-discover)). Settings › Panel › Pages adds them (*Add a Cards page*, *Add
  a News page*), removes them and puts them in order; several of a kind are numbered (Cards 1, Cards 2). Each Cards page
  has its own cards: *Add card* adds to the page it is on, and in edit mode a card's *Move to page* button moves it to
  another Cards page. Removing a Cards page moves its cards to the first one left, so nothing is lost. Swipe sideways
  to move between pages; a small indicator at the top shows where you are, and a tap on a dot goes there. Page 1 is
  the one nearest home: the panel always opens on it, and a swipe left on it closes the panel. A News page can be
  added only while PocketNews works, and News pages are left out while PocketNews isn't installed (unless the panel
  has no Cards page).
- The panel's sources connect only while it is showing.

### Focus
- Settings › Focus. **Schedules** have a name, days of the week and a start and an end time; an end before the start
  runs into the next morning (a Friday 22:00–07:00 ends on Saturday morning). Times are wall-clock times, so a schedule
  keeps its hours across a daylight-saving change. **Focus now** starts Focus for 30 minutes, 1 hour, 2 hours, or until
  you turn it off. Focus is on while any schedule is active or Focus now runs.
- **Paused apps** are chosen from a list of every app, with search. While Focus is on, their icons are greyed on home, in
  the dock, in folders and in the drawer (as a suspended app is), and opening one (from anywhere in the launcher,
  including its shortcuts) asks first: "Mail is paused until 18:00", with *Open for 5 minutes* (for that app) and *Not
  now*.
- A small ring on the search bar, with the time Focus ends, shows that it is on; a tap opens Settings › Focus.
- Nothing runs in the background. Focus is worked out when home comes back and once a minute while it is showing, so a
  schedule takes effect within a minute of the screen showing it. It pauses the launcher's own ways in only: an app
  opened from a notification, another launcher or the recents screen isn't stopped.

### Gestures and buttons
| Input | What it does |
|---|---|
| Swipe up | Opens the drawer |
| Swipe down | Any action (Settings › Gestures); the notifications by default |
| Swipe down on the right half | Its own action once chosen (quick settings, say), so the left half and the right half do different things; until then, what swipe down does |
| Double tap on empty space | Any action; nothing by default |
| Two-finger swipe up or down | Any action; nothing by default |
| Pinch in | Any action; edit mode by default |
| Pinch out | Any action; nothing by default |
| Swipe up or down on an icon with swipe actions | That icon's own action (its menu › Swipe actions) |
| Swipe right on the first page, or from the left edge | Opens the panel |
| Home, while on home | Closes what's open, else goes to the default page |
| Back | Closes what's open |

The actions: Nothing, Notifications, Quick settings, Search, App drawer, Panel, Recent apps, Lock screen, Flashlight,
Edit home screen, PocketLauncher settings, an app, or an app's shortcut (chosen from the drawer's apps). Two fingers
work on home's empty space and over icons, never on a widget, and only while a two-finger gesture has an action.

Locking and showing the recent apps, and opening the notifications or quick settings on phones where the status bar
can't be pulled down directly, need the launcher's own accessibility service. It is explained when one of those actions
needs it, and it is never required.

### Look
- Material 3 Expressive throughout: calm spring motion with no bounce, shape morphing (a folder grows out of its icon,
  menus unfold from a Material shape).
- A light, dark or follow-system theme, in the colours of your wallpaper (Android 12 and later) or of one of eight
  seed colours (Settings › Icons & look › Colours): a full light and dark Material 3 scheme is made from the seed,
  and before Android 12 the seed colours are the only choice (blue-violet by default).
- A font for all the launcher's text, icon names included (Settings › Icons & look › Font): the phone's own, or one
  of its sans-serif, serif, monospace and condensed families. Nothing is bundled or downloaded.
- Page transitions (Settings › Home › Page transition): Slide, Fade, Depth, Cube or Stack, drawn from how far the
  finger has dragged the pages, so a drag stays under the finger. With the system's animations off it is always
  Slide, and edit mode and dragging an item across pages keep Slide too.
- Icon shapes: Device (the phone's own mask), Circle, Squircle, Rounded square, Cookie, Scallop, Clover and Sunny.
  Adaptive icons are reshaped from their layers; older icons sit on a plate.
- Themed icons on Android 13 and later: off, for the apps that provide a monochrome icon (the others keep their own),
  or for all apps, where those without one get a themed icon made from their own artwork.
- Icon packs (Settings › Icons & look › Icon pack): System icons, or any installed pack made for ADW, Nova, Apex, GO
  and the like. The apps it covers show its icons as the pack drew them (never themed); the others keep the shape and
  themed icons, or, with *Style unthemed icons with the pack* (offered when the pack has them), its background, mask
  and overlay.
- Custom icons: Edit in an app's, a pinned shortcut's or a small folder's menu, then tap its icon to pick one from
  any installed pack, searchable by name, with the pack's icons for that app first; *Default icon* goes back. An
  app's custom icon shows on home, in the dock, in folders and in the drawer. A small folder with one shows it
  instead of its apps.
- Notification dots (Settings › Icons & look), off by default: a dot, or a dot with the count, in the theme's colour
  on the icons of apps that have notifications, on home, in the dock, in folders and in the drawer. A folder shows
  one dot for all its apps; a large folder dots each app it shows, and its last slot for the apps inside it. Ongoing
  notifications (players, downloads, calls) and those whose channel has dots turned off don't count. Dots need
  notification access, and turning them on leads you to it.

### Settings
- Its own screen, opened by a long press on the search bar, from the drawer, from edit mode, from the search bar's
  gear, or from the system's "app settings" link.
- Sections: Home, Dock, Drawer, Search, Search bar, Panel, Icons & look, Gestures, Focus, Hidden apps, Backup & restore
  and About, with a search across all of them.
- A live preview of home while you drag the grid, icon-size and label-size sliders, and in the icon-shape picker.
- Reset home layout, which saves a snapshot first, and Import from another launcher (see above).
- Hidden apps: the list, each with Unhide, and **Require fingerprint or screen lock** (off by default). With it on, the
  list opens only after your fingerprint, face or screen lock, and turning it on or off asks for them too. Without a
  screen lock it explains that one is needed, with a link to the system's security settings.
- About: the version, the MIT license, and the licenses of every library in the app.

### First run
A short, skippable introduction shown once: welcome, setting PocketLauncher as the home app, the optional usage access,
and a few tips.

### Backup and restore
Settings › Backup & restore saves home to one file and brings it back, on the same phone or another one.
- **Back up** writes a file such as `PocketLauncher-2026-12-06.plbackup` wherever you choose with the system's file
  picker. It holds every home page, the dock and the folders, the panel's cards, and every setting except a few that
  belong to the phone (how far the first-run introduction got, hints already shown, whether the home-app question was
  asked, the panel's last tab). Widgets are kept by kind, size and place; a widget itself can't move between phones,
  so it is added again on restore.
- **Restore** opens a backup and checks it: a damaged file, or one made by a newer PocketLauncher, is refused with the
  reason. It then shows what comes back (pages, apps, widgets) and what is left out: apps not installed on this phone,
  widgets whose app isn't, and work-profile items when this phone has no work profile. Only once you confirm are home,
  the panel's cards and the settings replaced, after a snapshot of the current layout, as for a reset.
- Restored widgets wait at their places as "Tap to add …" placeholders; a tap adds the widget again (with the
  system's permission and the widget's own setup screen, when it has one). A long press removes one you don't want.
- Work-profile items go to this phone's work profile. The file stays where you saved it: nothing is uploaded, and
  Android's own cloud backup stays off.

### Keeping the layout safe
- The layout is saved after every change, with rolling snapshots of the last few versions, and a snapshot before a
  reset or before an edit replaces a layout fitted to a new grid.
- A restore from a backup also saves a snapshot first, then replaces the layout and the panel's cards together: one
  that fails changes nothing.
- A layout database the app can't read is kept aside, never overwritten, and the newest snapshot is restored.
- An app's items are removed from home only when it is really uninstalled, not while it is updating, disabled,
  suspended, archived or in a paused profile; those show greyed.

## The Pocket family

### PocketSearch
Every search entry point opens PocketSearch's overlay, the same one its assistant gesture opens, with any typed text
filled in. The launcher finds it through the `com.fastsearch.action.SEARCH` intent, checked again each time home comes
back, so installing or removing PocketSearch takes effect straight away. Settings › Search shows whether it is installed
and can switch to the built-in search even when it is.

While PocketLauncher is the home app, it shares with PocketSearch (1.8.0 or later) what PocketSearch needs for its app
results to match the drawer:
- the **hidden apps**, which PocketSearch leaves out of its results and suggestions;
- the **renamed apps**, which PocketSearch shows by the name given here and still finds by their own;
- the **shortcuts** of the apps the drawer shows (the ones in their long-press menus, and those placed on home), which
  PocketSearch lists among the app results. Only the home app may open another app's shortcuts, so a tap goes through
  the launcher, which opens it.

It goes through a read-only content provider that answers PocketSearch alone, checked by its package and signing
certificate, and nothing else; nothing leaves the phone. *Share with PocketSearch* in Settings › Search (on by default)
turns it off, and PocketSearch forgets what it had. The contract is in
[`docs/contracts/pocketsearch-launcher-state.md`](docs/contracts/pocketsearch-launcher-state.md).

### PocketNews
The panel's News page shows PocketNews's headlines, drawn by the launcher in its own style from data PocketNews shares:
- the same tabs as PocketNews, in its order and with its labels (with PocketNews 1.4.0: its All tab and the topics
  turned on in it; with 1.3.0: All plus those topics), and a list of headlines with thumbnails, sources and times, each
  tab holding what it holds in PocketNews (its languages, its language filter, its top story first). It follows
  PocketNews's settings as soon as they change;
- a button beside the tabs chooses the topics and their order (with PocketNews 1.6.0). *Sync with PocketNews* keeps both
  apps the same, whichever you change; turned off, the panel has its own topics and order;
- pull to refresh, and a refresh request when the headlines are more than 15 minutes old;
- a tap opens the article in PocketNews's reader; a long press offers *Save for later* and *Share*.

PocketNews shares its headlines through a content provider, from version 1.3.0. Thumbnails come through it
too, so the launcher shows images without any network access. The launcher's side of that contract (names, states,
columns, calls and the open-article intent) is in [`docs/contracts/pocketnews-feed.md`](docs/contracts/pocketnews-feed.md).

Without PocketNews the panel shows the cards alone, and Settings › Panel says *Install PocketNews* or *Update
PocketNews* instead of letting the News page be turned on. Android grants the feed permission when PocketLauncher is installed, so
if PocketNews is installed later, reinstall or update PocketLauncher to connect them; the app says so when it happens.

### Google Discover
Settings › Panel › Pages › *Google Discover* adds Google's own Discover panel, drawn by the Google app, to the left
panel. As the only page, it is where the left panel is: the same swipe right on the first page (or from the left edge),
*Open panel* and HOME open and close it, and home moves aside as it comes in. After other pages, it is always the last
one: a swipe right on the last of your pages slides it in, and its own swipe left closes it onto that page again. It
can't be anywhere else, because Google's panel is a window of the Google app: once it shows it takes every touch, and
only says when it closes.

Google has no public way to do this. The Google app shows its panel only for system launchers, Google's own and apps
built as *debuggable*, so a release PocketLauncher reaches it through **PocketLauncher Feed**, a tiny debuggable app
with no icon, built from `feedbridge/` and signed with PocketLauncher's key. It works only for an app signed like it,
and can't be on the Play Store; install it with `adb install` like the rest. A debug build needs no bridge.

- **Google app 17.82 and later (December 2026) gives its panel only to system apps**, bridge or not (Lawnchair, Nova
  and Smart Launcher lost it the same way). The Google app's factory version still serves it: uninstall the Google
  app's updates (Settings › Apps › Google › Uninstall updates, or `adb shell pm uninstall-system-updates
  com.google.android.googlequicksearchbox`) and turn off its auto-update in the Play Store. While the Google app
  refuses it, Settings › Panel says so; the refusal is remembered until the Google app or the bridge changes, and the
  panel is asked for again as soon as either is installed, updated, downgraded or removed.
- The page can be turned on only with the Google app and the bridge installed and the panel not refused; otherwise it
  says what is missing, and Settings › Panel › *Google Discover* shows how it is reached.
- Whenever Google's panel can't be reached (the Google app updating, stopped or refusing), its page is left out, and if
  it was the only page, the swipe opens our panel's cards instead, so it never does nothing.
- Google can change or stop this in any update of its app. The bridge's contract is in
  [`docs/contracts/feed-bridge.md`](docs/contracts/feed-bridge.md).

### Pocket cards
PocketNews, PocketConnect, PocketRemote and PocketSearch can each offer a few small cards for the panel (PocketNews's
saved stories, a paired computer, a remote's buttons, reminders, parking and routines). The apps send only data; the launcher
draws it in its own style, like the News tab:
- *Add card* lists the cards each installed app offers, under its icon and name; a card already on the panel is
  checked;
- a card shows a title and subtitle (a tap opens it in its app), up to 5 lines (each with its own tap) and up to 4
  buttons, dimmed when what they act on isn't available (a computer that is offline, say);
- when an app's *Show cards in PocketLauncher* is off, its cards say so, with a button to open the app; a card whose
  app is gone, or that its app no longer offers, says *No longer available* and offers Remove.

The launcher asks an app for its cards only while one of them is on the showing panel (and once when *Add card*
opens), waits at most 2 seconds, and keeps showing the last answer when a later one fails. The apps answer only the
default home app, so nothing is ever shared with another app. The contract, the same in every Pocket app, is in
[`docs/contracts/pocket-cards.md`](docs/contracts/pocket-cards.md). Debug builds include a sample card to try it.

## Permissions and privacy

A launcher sees every app and every launch, so PocketLauncher keeps all of that on the phone. Its **only network use
is the search bar's weather**, which is off until you turn it on:
- it asks Open-Meteo (`api.open-meteo.com`) for the forecast of your approximate location, rounded to about a
  kilometre, or of the city you chose, and nothing else: no analytics, no accounts, no other hosts;
- the settings' city search asks Open-Meteo's geocoding (`geocoding-api.open-meteo.com`) for the name you type;
- only over HTTPS (cleartext traffic is off), one request at a time, and only while home is in view with the weather
  shown on the bar;
- with the weather off, nothing is sent at all.

It doesn't ask for `QUERY_ALL_PACKAGES`, contacts, phone or precise-location permissions (the people card uses Android's
contact picker, which hands over only the contact you pick, and the dialer and messaging apps do the calling and
texting), and Android's backup is turned off for it, so its data stays on the phone. A backup file exists only when you
save one, where you choose (Settings › Backup & restore).

With **notification dots** on (they are off by default), it reads which apps have notifications, and their titles
and texts only to list them in each app's menu. It keeps them in memory only, never stores or sends them, and keeps
none while dots are off.

| Permission or service | What it's for |
|---|---|
| `PACKAGE_USAGE_STATS` (usage access) | Optional, granted in the system settings: recent apps include launches from anywhere, and the screen-time card can show today's screen time |
| `REQUEST_DELETE_PACKAGES` | Uninstall, through the system's own confirmation |
| `EXPAND_STATUS_BAR` | Gestures that open the notification shade or the quick settings |
| `READ_CALENDAR` | The calendar card, asked for from the card |
| `INTERNET` | The search bar's weather only, from Open-Meteo, while it is turned on |
| `ACCESS_COARSE_LOCATION` | Optional: the weather for where you are, approximately. Asked for from Settings › Search bar, never on its own; or choose a city instead |
| `com.pocketnews.permission.READ_FEED` | The News tab (the debug PocketNews build uses `com.pocketnews.debug.permission.READ_FEED`) |
| `USE_BIOMETRIC` | Locked hidden apps: the system's fingerprint, face or screen-lock prompt. The launcher only hears "yes" or "no" |
| `ACCESS_HIDDEN_PROFILES` | Android 15's private space: the platform shows it to a launcher only with this and the home role. Its apps are never stored or shared |
| Notification listener, "PocketLauncher notification dots and media card" | Turned on by you, from the media card, Settings › Panel or the Notification dots setting: Android shows the playing media sessions only to an app with notification access. While notification dots are on, it also reads which apps have notifications, and their titles and texts for the apps' menus, in memory only, never stored or sent |
| Content provider `<package>.launcherstate` | Read-only, for PocketSearch alone (checked by package and signing certificate): the hidden apps, renamed labels and apps' shortcuts, so its results match the drawer. Off with Settings › Search › *Share with PocketSearch* |
| Accessibility service, "PocketLauncher gestures" | Turned on by you: gestures that lock the screen or show the recent apps, and that open the notifications or quick settings where the status bar can't be pulled down directly. It receives no events and can't read the screen |

Being the home app is a role you grant through Android's own prompt. It also lets the launcher pause and resume the
work profile, lock and unlock the private space, and pin shortcuts.

## Requirements

- Android 10 or later (`minSdk 29`, target SDK 36).
- Portrait phones. Home is locked to portrait. On tablets and unfolded foldables it stays usable, but it isn't designed
  for them.

## Building

You need a JDK, 17 or newer (the code targets Java 17), and the Android SDK. Android Studio's bundled JBR works as the
JDK: point `JAVA_HOME` at it when you build from a terminal, for example `"/c/Program Files/Android/Android Studio/jbr"`
in Git Bash on Windows, or `"/Applications/Android Studio.app/Contents/jbr/Contents/Home"` on macOS. The build compiles
against Android SDK platform 37, which Android Studio offers to install. The commands below use `./gradlew`; from cmd or
PowerShell on Windows, use `gradlew.bat`.

Tell Gradle where the SDK is in a `local.properties` file at the repository root (Android Studio writes it when it opens
the project). It is git-ignored.

```properties
sdk.dir=/path/to/Android/Sdk
```

### Debug build

```bash
./gradlew :app:assembleDebug
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`. Its application ID is `io.github.ninock.pocketlauncher.debug`, so
it installs beside a release build. Debug builds turn on StrictMode, and add a *Gesture Lab* launcher entry used to
test gestures over widgets and a sample Pocket card (*Add card* › PocketLauncher, while the debug build is the default
home app).

### Preview build

```bash
./gradlew :app:assemblePreview
```

The release build (minified and resource-shrunk with R8), signed with the Android SDK's debug key so it installs
without a keystore. It is for trying the real build on a phone: its application ID ends in `.preview` and its version
name in `-preview`. The APK is `app/build/outputs/apk/preview/app-preview.apk`. Never publish it.

### Signed release

Release signing reads `keystore.properties` at the repository root. It holds four keys:

```properties
storeFile=keystore/pocketlauncher.jks
storePassword=…
keyAlias=…
keyPassword=…
```

`storeFile` is resolved from the repository root. Keep the file and the keystore out of version control:
`keystore.properties`, `keystore/`, `*.jks` and `*.keystore` are already in `.gitignore`. If you don't have a keystore
yet, Android Studio's *Build › Generate Signed App Bundle or APK* can create one, as can the JDK's `keytool`.

```bash
./gradlew :app:assembleRelease
```

The signed APK is `app/build/outputs/apk/release/app-release.apk`. Without `keystore.properties` the build still runs
and produces an unsigned `app-release-unsigned.apk`.

PocketLauncher Feed, the Google Discover bridge, is signed with the same key:

```bash
./gradlew :feedbridge:assembleRelease     # feedbridge/build/outputs/apk/release/feedbridge-release.apk
```

## Tests

```bash
./gradlew :core:test                      # the pure-Kotlin logic: layout transforms, fitting, matching, ordering…
./gradlew :app:testDebugUnitTest          # the app's JVM tests
./gradlew :app:lintDebug                  # Android lint
./gradlew :app:connectedDebugAndroidTest  # instrumented tests, on a connected phone or emulator
```

Most of the logic lives in the `:core` module, plain Kotlin with no Android, so it is tested on the JVM. The
instrumented tests launch the debug build's real home screen. They back up the debug build's layout, panel cards and
settings first and put them back afterwards, so they are safe to run on a phone you use (and the debug build is a
separate app from a release build anyway).

## Project layout

- `core/`: pure Kotlin, JVM only. The layout model and its transforms, grid fitting, drag-and-drop rules, the app
  matcher and calculator, drawer and panel ordering, Focus's schedule matching and allowances, the screen-time
  arithmetic, and the PocketNews, PocketSearch and Pocket cards contracts' names and parsing.
- `app/`: the Android app. Activities, the Compose UI, Room (the layout) and DataStore (settings), icons, widgets, and
  the PocketSearch, PocketNews and Pocket cards seams.
- `feedbridge/`: PocketLauncher Feed, the debuggable bridge to Google's Discover panel.
- `docs/`: the design spec, the PocketNews, PocketSearch, Pocket cards and feed bridge contracts and the decision log.

## License

MIT. See [LICENSE](LICENSE). Copyright (c) 2026 PocketLauncher Contributors.

The libraries PocketLauncher uses are under the Apache-2.0 and BSD-3-Clause licenses. The app lists each one with its
license text, under Settings › About › Open-source licenses.
