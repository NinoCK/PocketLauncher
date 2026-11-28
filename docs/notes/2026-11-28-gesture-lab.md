# Gesture lab: root gestures vs. real widgets

Status: lab built, experiments PENDING-DEVICE (no device was available, again at Milestone D). No results below are measured; the rule Milestone D implemented is recorded under "Rules".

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

To be filled once the table above has real data.

### Rule implemented in release 1, Milestone D (provisional until the protocol runs)

Not measured: the phone was unreachable. Compose's root sees each pointer event in the Initial pass before the widget's
view does (an `AndroidView` dispatches moves to its view only in the Final pass, unless it has been asked not to
intercept), so the root can't wait for the widget to report scrolling. The rule is decided once, when the root
classifies the swipe at touch slop (`core swipeOwnerOverWidget`, `WidgetTouch`):

- the widget keeps the swipe when a view under the down point can scroll for it (`core keepingScrolls`): for a
  vertical swipe, `canScrollVertically` either way at all, so a list keeps every vertical swipe, at its top and its
  end too (ruled in Milestone E's fix round); for a sideways swipe, `canScrollHorizontally` the way the finger moves.
  A `StackView` counts as vertical. Or a child already called `requestDisallowInterceptTouchEvent(true)` in this
  gesture. The root then declines and calls
  `requestDisallowInterceptTouchEvent(true)` on the host view, so the interop dispatches first and consumes for real,
  and the pager can't page on that gesture;
- otherwise the root claims the vertical swipes it wants, and sideways swipes page;
- a long press is detected in the host view (a timer from each down) and reported to Compose: the widget's menu opens
  (with its resize handles, when it can be resized) and a drag is armed; from then on the root consumes, and the
  widget's content gets a cancel;
- in edit mode the widget's content is blocked, and it never keeps a swipe.

What the protocol should confirm: answers 1 to 4 below, with question 1 now "does a list widget keep every vertical swipe,
at its top and its end too, and a horizontal list give sideways swipes back at its end?", and question 4 "does the reported long press open the menu, and
does moving on start the drag?".

Questions that need a recorded answer:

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
