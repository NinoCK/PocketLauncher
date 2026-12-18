# Any number of panel pages, and Google Discover after Google app 17.82 (design, L21)

Asked for by the owner on 2026-12-18: "I need the functionality where I can have any number of side panels that I
want, and I can slide to the left or right in order to navigate through these pages", and: Google Discover doesn't
appear.

## Google Discover

- On the owner's phone (Google app 17.84.16) the Google app's overlay service answered PocketLauncher Feed with no
  binder (`dumpsys activity services`: `binder=null`, `received=true`). Since Google app 17.82 (December 2026) the
  overlay is served only to system apps; Lawnchair, Nova and Smart Launcher lost it the same week. Nothing a
  non-system app does brings it back.
- The Google app still has its minus-one screen, `MinusOneActivity` (action `com.android.launcher3.WINDOW_OVERLAY`),
  exported. PocketLauncher opens it as an activity of its own, sliding in from the left; without it, the Google app
  itself, which opens on Discover.
- `GoogleReach { NONE, OVERLAY, SCREEN }`: the overlay still wins when it can be had (an older Google app, or the bridge
  as a system app). As SCREEN, Google's Discover is a page of our panel (`GOOGLE_PAGE`, last): once the panel rests
  fully open on it, the screen opens; when home's window stops, the panel goes back to the page before it (or closes
  when it was the only page), so Back lands where the swipe began. The page has an *Open Discover* button meanwhile.
- A refusal (Google gave no binder to a binding that never had one) is remembered with the Google app's and the
  bridge's versions, and the overlay isn't asked for again until one changes.

## Pages

- `PanelPages(pages: List<PanelPageEntry>, google: Boolean)`; an entry is `(id, kind)`, kind Cards or News, ids unique,
  at most 12. Stored in `panel_pages` as `+CARDS:cards,+NEWS:news,+CARDS:3f9a…,-GOOGLE`. 2.3.0's `+CARDS,-NEWS,-GOOGLE`
  reads as before: pages on keep their kind's first id (`cards`, `news`), pages off are dropped.
- Settings › Panel › Pages: each page with Move up, Move down and Remove (never the only page); Google Discover's
  switch; *Add a Cards page*, *Add a News page* (only while PocketNews works).
- Each Cards page has its own cards. The cards stay one list in the layout database; a card names its page in its
  extras (`panel.page`, no schema change). A card naming no page, or a page that is gone, is on the first Cards page
  (`cards` while it is there), so 2.3.0's cards stay where they were and a removed page's cards are never lost.
- *Add card* (built-in, people, shortcuts, Pocket and widget cards) adds to the page it was opened on; a drag reorders
  that page's cards only, the others keeping their places in the list; edit mode's *Move to page* moves a card to the
  end of another Cards page. Built-in cards (media, calendar, screen time) stay one each for the whole panel.

## Not done

News pages with topics of their own (every News page shows PocketNews's topic as chosen); names chosen by the user.
