# Any number of panel pages, and Google Discover after Google app 17.82 (design, L21)

**Pages part withdrawn in 2.4.3.** The owner wants exactly the three pages (Cards, News, Google Discover), on or off
and in order, as in 2.3.0: no adding pages, no second Cards page. 2.4.3 restores 2.3.0's model; `PanelPages.decode`
reads 2.4.x's `+KIND:id` strings by ignoring the ids (the first of each kind counts). The cards keep a `panel.page`
extra from 2.4.x, which nothing reads any more. The Google Discover part below still holds.

Asked for by the owner on 2026-12-18: "I need the functionality where I can have any number of side panels that I
want, and I can slide to the left or right in order to navigate through these pages", and: Google Discover doesn't
appear.

## Google Discover

- On the owner's phone (Google app 17.84.16) the Google app's overlay service answered PocketLauncher Feed with no
  binder (`dumpsys activity services`: `binder=null`, `received=true`). Since Google app 17.82 (December 2026) the
  overlay is served only to system apps; Lawnchair, Nova and Smart Launcher lost it the same week.
- 2.4.0 opened Google's Discover as a screen of its own instead (the minus-one activity refused PocketLauncher with a
  permission error; the Google app itself opened). It was a separate window that couldn't be swiped back from, which
  is not what a panel page is: 2.4.1 removed it. Discover is only ever Google's overlay.
- The Google app's factory version (16.41.36 on the owner's phone, `pm uninstall-system-updates`) gives the bridge
  its overlay again (checked on the phone: a real binder). The owner keeps the Google app on it, auto-update off.
- A refusal (Google gave no binder to a binding that never had one) is remembered with the Google app's and the
  bridge's versions and shown in Settings (`ModeBlock.GOOGLE_REFUSED`); the overlay is asked for again when either
  app is installed, updated, downgraded or removed (a package receiver), and on resume while unbound.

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
