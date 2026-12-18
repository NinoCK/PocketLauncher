# Changelog

What changed in each PocketLauncher release, newest first. The reasons behind each choice are in
[docs/notes/release-1-decisions.md](docs/notes/release-1-decisions.md).

## 2.4.5 (versionCode 21) — 2026-12-18, and PocketLauncher Feed 1.0.1
- Fixed: after the Google app refused Discover and its page was turned off, the page couldn't be turned on again
  until the launcher restarted, even once the Google app's updates were uninstalled.
- Fixed: tapping Google Discover's dot opened it over the page in view; it now goes to the last page first, so closing
  Discover lands there.
- Fixed: Back or HOME during a swipe between panel pages no longer leaves the panel to reopen on page 2.
- Fixed: Google's Discover always hears a swipe end, even when it stopped being available mid-swipe.
- Fixed: closing the panel with a swipe can no longer carry on into opening Google's Discover in the same gesture.
- Fixed: with TalkBack, a Cards page with no cards can enter edit mode (to add one).
- Settings › Panel › Google Discover says *Available* rather than *Connected* (it is shown before anything connects);
  Most used and Recently installed say *No letter bar*.
- PocketLauncher Feed 1.0.1: a binding to the Google app it was refused could be left behind, keeping Google's
  service (and its refusal) alive; it is let go now.

## 2.4.4 (versionCode 20) — 2026-12-18
- **Settings, trimmed:** the subtitles that only said what a row's name already says are gone, from the sections on
  the first screen down to each option; the rest are a few words. No notes above lists (Pages, Search bar items,
  Open-source licenses). A row says more only when something is missing or blocked.
- **Settings, regrouped:** the Dock is a group in Home (its one slider), not a section of its own. Drawer is split
  into Layout, Apps and Tabs, with usage access under Apps. Panel is split into Pages, News and Cards.

## 2.4.3 (versionCode 19) — 2026-12-18
- **The panel's pages are the three again:** Cards, News and Google Discover, each turned on or off and put in order
  in Settings › Panel › Pages, as in 2.3.0. 2.4.0's extra pages are gone: no *Add a Cards page*, no *Add a News page*,
  no second Cards page and no *Move to page*. A panel with several Cards pages comes back with one, every card on it.

## 2.4.2 (versionCode 18) — 2026-12-18
- **No more Edit / Add card row under the cards.** It took room at the end of every Cards page. *Add card* is now in
  edit mode's header, beside *Done*: long-press a card to get there (on a page with no cards, long-press anywhere).

## 2.4.1 (versionCode 17) — 2026-12-18
- **Google Discover is the panel again, never a separate screen.** 2.4.0's stand-in, which opened the Google app's
  Discover in a window of its own, couldn't be swiped back from; it is gone. Discover is only ever Google's own panel,
  following the finger and closed with a swipe left. Google app 17.82 and later gives that panel only to system apps;
  with the Google app's updates uninstalled (its factory version), PocketLauncher Feed gets it again. While the Google
  app refuses it, Settings › Panel says so and how to bring it back.
- The launcher asks for Google's panel again as soon as the Google app or PocketLauncher Feed is installed, updated,
  downgraded or removed, without waiting for home to be left and come back.

## 2.4.0 (versionCode 16) — 2026-12-18
- **Any number of panel pages** (withdrawn in 2.4.3): Settings › Panel › Pages now adds and removes pages: as many Cards and News pages as
  you like (up to 12), in any order, with Google Discover as the last. Several of a kind are numbered (Cards 1,
  Cards 2). Each Cards page has its own cards: *Add card* adds to the page you are on, and in edit mode a card's new
  *Move to page* button moves it to another Cards page. Removing a Cards page moves its cards to the first one left.
  Your current pages carry over as they were.
- **Fixed: Google Discover didn't appear.** Google app 17.82 and later no longer gives its Discover panel to launchers
  that aren't system apps, PocketLauncher Feed included. Google Discover is now a page of the panel that opens Google's
  own Discover screen as soon as you swipe onto it (Back returns to the panel, or to home). If the Google app ever
  gives its panel again (an older version, or the bridge as a system app), the panel that follows the finger comes
  back by itself. Settings › Panel › Google Discover says which way it is reached.

## 2.3.0 (versionCode 15) — 2026-12-13
- **Panel pages:** the left panel is now a stack of pages, Cards, News and Google Discover, each turned on or off and
  put in order in Settings › Panel › Pages (which replaces *Show in the panel*). Swipe sideways to move between them;
  a small indicator at the top shows where you are. Page 1 opens with the swipe right on home, every time, and a swipe
  left on it closes the panel. Google Discover can be the last page after your own: a swipe right on the last page
  slides it in, and its own swipe left brings you back. Your old choice carries over (Cards and news becomes Cards
  then News).

## 2.2.0 (versionCode 14) — 2026-12-11
- **Google Discover as the left panel:** Settings › Panel › Google Discover opens Google's own Discover panel with the
  panel's swipe, *Open panel* and HOME. It needs the Google app and **PocketLauncher Feed** (new, 1.0.0), a small
  bridge app built from `feedbridge/`, signed with PocketLauncher's key and installed with adb. Whenever Google's panel
  can't be reached, the swipe opens our panel's cards instead.

## 2.1.0 (versionCode 13) — 2026-12-07
- **Split swipe down:** a swipe down on the right half of the home screen can do something other than one on the left
  half, such as the notifications on the left and quick settings on the right. Settings › Gestures › Swipe down on the
  right; until you choose, it does what a swipe down on the left does, so nothing changes until then. The existing
  setting is now called Swipe down on the left.

## 2.0.1 (versionCode 12) — 2026-12-07
- Fixed: choosing or saving a gesture's action could fail when the first action the app touched was one of its own
  (Nothing, say, as a setting's default), because the list of actions was built before that action existed.
- White-box tests for the 2.0.0 code: 98 % of the new `:core` branches are now taken both ways (from 87 %), and
  branch coverage reports for the JVM tests (`./gradlew :core:jacocoTestReport :app:createDebugUnitTestCoverageReport`).

## 2.0.0 (versionCode 11) — 2026-12-07

### Home
- **Widget stacks:** several widgets in one spot, one shown at a time. Hold a dragged widget over the middle of
  another widget for a moment to stack them, or use *Add to stack* in a widget's menu. Swipe up or down on a stack to
  change the widget. A stack's menu resizes, pads, reorders, edits and removes the whole stack.
- **At a glance:** the launcher's own widget, in the widget list and usable as a panel card. It shows today's date, the
  next calendar event within 24 hours, the next alarm and, when the search bar's Weather item is on, the last forecast.
- **Page transitions:** Slide (the default), Fade, Depth, Cube or Stack, in Settings › Home › Page transition. With the
  system's animations off it is always Slide.
- **New apps on home:** Settings › Home › Add new apps to home puts a newly installed app on the default page, or the
  next page with room. Off by default, and nothing is added while home is locked.

### Gestures
- **Any action for any gesture:** Nothing, Lock screen, Notifications, Quick settings, Search, App drawer, Panel,
  Recent apps, Flashlight, Edit home screen, PocketLauncher settings, an app or an app shortcut.
- **New gestures:** two-finger swipe up, two-finger swipe down, pinch in and pinch out. Pinch in opens edit mode by
  default; the others start as Nothing.
- **Icon swipe actions:** an app or shortcut on a home page or in the dock can run its own action when swiped up or
  down (*Swipe actions* in its menu).

### Icons and look
- **Notification dots:** a dot or a count on app icons, on home, in the dock, in folders and in the drawer
  (Settings › Icons & look, off by default; needs notification access). An app's long-press menu lists its three newest
  notifications, opens them with a tap and closes the clearable ones.
- **Icon packs:** any installed icon pack made for Nova, ADW, Go and similar launchers, from Settings › Icons & look.
  Any app on home can also get a custom icon from any pack: tap its icon in the *Edit* dialog.
- **Accent colour:** the wallpaper's colours (Android 12 and later, the default) or one of eight colours.
- **Font:** System default, Sans serif, Serif, Monospace or Condensed.
- **Drawer background:** Theme (the default), Blur, Dim or Transparent.

### Drawer and search
- **Top row:** Recent (the default), Suggested or Off, in Settings › Drawer › Top row. Suggested predicts apps on the
  phone from the time of day and the kind of day (weekday or weekend), using the launcher's own launches and, with usage access, the
  system's record of the last week. The search lists the same apps when nothing is typed.
- **Sort:** A to Z (the default), Most used or Recently installed. The letter bar shows with A to Z only.
- **Custom tabs:** tabs of chosen apps, personal and work mixed, made in Settings › Drawer.
- **Drawer folders:** *Add to folder* in an app's drawer menu groups personal apps into named folders in the All tab.
- **New apps marked:** an app installed since the drawer last looked shows a "new" mark until it is opened or three
  days pass.
- **App shortcuts in search:** the built-in search and the drawer's field list matching app shortcuts below the apps
  (Settings › Search › App shortcuts in search, on by default).

### Left panel
- **People card:** up to 8 contacts, picked with the system's contact picker, so the launcher needs no contacts
  permission. A tap offers Call, Message and Contact.
- **Shortcuts card:** up to 12 apps or app shortcuts. An app shortcut's row in a long-press menu has *Add to panel*
  beside the pin.
- **Screen time card:** today's total screen time and the five apps with the most (needs usage access).
- **Pocket cards:** small cards from the other Pocket apps, drawn in the panel's style. They come from PocketNews
  (saved stories), PocketConnect (a paired computer: ring it, play or pause its media, send it the clipboard),
  PocketRemote (a remote's buttons) and PocketSearch (reminders, parking and routines). Added from *Add card*.
- *Add card* now always opens a menu, so adding a widget card takes two taps.

### Focus
- **Focus schedules:** a name, days and a time span; while one is on, the chosen apps are paused (shown greyed).
  Opening a paused app from the launcher asks first and offers *Open for 5 minutes*.
- **Focus now:** 30 minutes, 1 hour, 2 hours or until turned off, from Settings › Focus.

### Privacy
- **Locked hidden apps:** Settings › Hidden apps › Require fingerprint or screen lock. Hidden apps then show only in a
  Hidden apps container at the end of the drawer, and lock again when the screen goes off or after a minute away.
- **Private space** (Android 15 and later, while PocketLauncher is the home app): a Private space container in the
  drawer, locked and unlocked with a button. Its apps are never stored or shared.

### Backup and import
- **Back up and restore:** Settings › Backup & restore saves home, the panel's cards and the settings to a
  `.plbackup` file where you choose, and restores one after a confirmation that lists what comes back and what is left
  out. Widgets come back as *Tap to add* placeholders. Nothing is backed up automatically.
- **Import from another launcher:** Settings › Home › Import from another launcher brings over a home screen from a
  Nova Launcher backup (`.novabackup`) or a Lawnchair backup (`.lawnchairbackup`, or Lawnchair 2's `.shed`). A
  preview comes first; widgets are listed by name to add again.

### PocketSearch
- PocketSearch 1.8.0 and later can read the launcher's hidden apps, renamed labels and app shortcuts, so its results
  match the launcher's. Only the signed PocketSearch app is let in.

### Other changes
- The notification access entry is now called "PocketLauncher notification dots and media card", and it reads
  notifications only while dots are on, in memory only.
- The layout database moves to version 4 by itself on the first start.

## 1.6.2 (versionCode 10) — 2026-12-06
- A folder's blur starts at the tap.

## 1.6.1 (versionCode 9) — 2026-12-06
- A folder's blur shows on the first open after the screen comes on.

## 1.6.0 (versionCode 8) — 2026-12-06
- Background styles for the full-screen folder, and the bottom bar centred.

## 1.5.0 (versionCode 7) — 2026-12-06
- A folder backdrop of the wallpaper alone, and the drawer's search field at the bottom.

## 1.4.0 (versionCode 6) — 2026-12-05
- Order the News topics, kept in step with PocketNews or set on their own.
- The panel's long-press edit mode, covered by the home screen lock.
- Faster start-up and scrolling (the performance audit's top ten fixes); News headlines open in the default browser.

## 1.3.0 (versionCode 5) — 2026-11-29
- A large folder's last slot is always a mini grid, and a compact folder size.
- Widget corners follow the widget's own background.
- The Pocket apps' new outlined-pocket icon and splash.

## 1.2.0 (versionCode 4) — 2026-11-29
- The full-screen folder sits within thumb reach over a blurred home; a tap on empty space closes it.
- The News tab shows PocketNews's own tabs.
- Fixes to widget padding and sizes, the home screen lock and the weather refresh.

## 1.1.0 (versionCode 3) — 2026-11-29
- The search bar at the top or the bottom, with its own items, including Open-Meteo weather.
- Large folders' overflow slot and full-screen view, a letter bar option, and calmer motion.
- Home columns down to 4, widget padding, resize and reconfigure on home and the panel, and the home screen lock.

## 1.0.0 (versionCode 2) — 2026-11-28
- The first release: home pages and dock, folders, widgets, the app drawer, search and the left panel.
