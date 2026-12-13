# Panel pages (design, L20)

Asked for by the owner on 2026-12-13: split the left panel's tabs into separate pages, so the panel is a stack whose
pages and order are chosen in Settings, swiped between sideways, and Google's Discover can sit next to our own pages.

## Constraint

Google's Discover is a window of the Google app over the launcher. Once it shows it takes every touch and only tells
us when it closes, so we can slide into it from our panel but never swipe out of it onto another of our pages.
**Google's Discover is always the last page.**

## Design

- `PanelPage { CARDS, NEWS, GOOGLE }`, stored as `panel_pages` (`+CARDS,+NEWS,-GOOGLE`, core `PanelPages`); Google is
  always last, at least one page is on. Unset, the pages come from 2.2's `panel_mode` (Cards only, News only, Both →
  Cards then News, Google → Google alone), which is read only from now on. The last-tab setting is gone.
- `panelStack` (core): our pages in order (News left out while PocketNews is missing and another page is on), then
  Google while it can be used; Google alone is the whole panel (as in 2.2); unreachable alone, the Cards.
- Home: Google alone is `HomeState.externalPanel`, as before. Google after our pages is `HomeState.panelEndExternal`:
  a swipe right on our last page drives its `startScroll` / `onScroll` / `endScroll`. HOME and Back close it too.
- Panel: pages side by side, page 1 nearest home, each next one a width further left; it always opens on page 1. A
  sideways swipe (decided after the children, as the old close swipe) moves one page, following the finger; left on
  page 1 closes the panel; while the cards are being edited, only closing. A dot indicator replaces the tab buttons;
  a tap on a dot goes there (Google's opens it). Only the page in view connects its sources.
- Settings › Panel › Pages replaces *Show in the panel*: a switch and Move up / Move down per page (none for Google),
  News and Google turned on only while they work, each saying what is missing otherwise.

## Not done

Several Cards pages with different cards; Google anywhere but last.
