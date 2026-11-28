# Gesture lab: root gestures vs. real widgets

Status: lab built, experiments PENDING-DEVICE (no device was available). No results below are measured.

## Purpose

Plans 2 and 3 put a root gesture modifier (`Modifier.homeGestures`, observing in `PointerEventPass.Initial`
and claiming after `classifySwipe`) around a `HorizontalPager` that will hold real `AppWidgetHostView`s.
The lab answers, on a real device, how the two coexist: who gets the events, and whether the root can
still claim or even see a gesture once the widget view has asked its parents not to intercept.

## How to open the lab

Debug builds only (`app/src/debug`, not in release). Install the debug build and launch "Gesture Lab"
from the app drawer (applicationId `io.github.ninock.pocketlauncher.debug`). Swipe left to page 1,
pick a provider from the list, accept the bind prompt if shown. A configure activity, if the provider
has one, is run (providers are not skipped). "Change widget" frees the id and returns to the list.
The bottom panel shows the last 20 events, newest first.

Root setup: a 2-page `HorizontalPager` wrapped in `homeGestures`, claiming `UP` and `DOWN` (claiming only logs);
`LEFT` and `RIGHT` are declined so paging stays with the pager.

Log lines: `claim <dir> -> <bool>`; `widget view requestDisallowIntercept(<bool>)`;
`gesture end: <ms> moves=N d=(dx,dy) disallowCalls=N rootMovesAfterDisallow=N page a->b`; `page -> n`.
The `page a->b` value in the gesture-end line is sampled at finger-up, before the pager settles; use the separate `page -> n` events for the final page.

## Protocol

Bind two widgets, one at a time: (A) a scrolling list (Calendar agenda, Gmail, or any list widget), and
(B) a static clock. For each, do these four interactions several times (at least 3) and note the log lines:

1. Swipe up starting on the widget (fast flick, then a slow drag).
2. Scroll the list vertically (for B, drag vertically anyway; expect nothing to scroll). Also scroll to the list's end and keep pushing.
3. Page horizontally from the widget (swipe left from the widget, then right back).
4. Long-press the widget (about 1 s without moving), then release; then long-press and drag.

Record per run: did the claim fire, did the widget scroll/act, did the pager page, was
`requestDisallowIntercept(true)` called, `rootMovesAfterDisallow`, and anything visually odd.

## Results

| Widget | Swipe up from widget | Vertical list scroll | Horizontal paging from widget | Long-press |
|---|---|---|---|---|
| A: scrolling list | PENDING-DEVICE | PENDING-DEVICE | PENDING-DEVICE | PENDING-DEVICE |
| B: static clock | PENDING-DEVICE | PENDING-DEVICE | PENDING-DEVICE | PENDING-DEVICE |

## Rules for Plans 2-3

To be filled once the table above has real data. Questions that need a recorded answer:

1. When may the root claim a gesture that starts over a widget? PENDING-DEVICE
   (Does the root's Initial pass claim before the widget's view sees the move? Does a claim cancel the
   widget's touch cleanly? Is claiming UP over a scrolling list acceptable, or must it be limited to
   the edge, the static widget, or a drag handle?)
2. How is widget scroll ownership detected? PENDING-DEVICE
   (Is `requestDisallowInterceptTouchEvent(true)` reliably called by list widgets, and does the root still
   see moves afterwards (`rootMovesAfterDisallow`)? If so, can "disallow was requested" be used as the signal
   that the widget owns the gesture, and must the root then decline for the rest of that gesture?)
3. Does horizontal paging still work from a widget, and does it differ between list and static widgets? PENDING-DEVICE
4. Does long-press reach the widget, or can the launcher use it for edit mode, without breaking a following drag? PENDING-DEVICE
