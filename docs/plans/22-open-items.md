# Plan 22: open items (2026-12-07)

**Status: agreed 2026-12-07. Step 1 built, not released or phone-checked.** One list of what is open, what was kept, and what is parked.

**To add something:** put a line under Inbox. It moves into a step or into Parked once it has been decided.
A step is done when its "done when" holds; strike it through and date it.

## Steps

| # | Step | Contents | Done when | Release |
|---|---|---|---|---|
| 0 | ~~Clear the queue~~ (2026-12-07) | #205 to #209 merged, #210 and #211 closed, three old branches deleted | No open PRs except #195 | none |
| 1 | Screen checks | Second-model warning; speed by app type; other screen sizes; pause during a screensaver (built 2026-12-07) | Unit tests pass and each is seen on a phone | app 3.6.2 |
| 2 | Report redo | The whole report page redone; the four states are part of it. Built 2026-12-07 on branch `report-redo`, waiting for the maintainer's look | Node tests for each state; screenshots of each case | server 2.6.0 (carries #205) |
| 3 | Replies to alerts (built 2026-12-07 on `report-redo`) | A partner answers an alert, a goal or the report: five fixed replies plus an optional note sealed in their browser with the report key (maintainer's pick: buttons + private note). The owner sees it in Partners → From your partners and as a notification | Two phones and a browser: reply sent, shown once | app 3.7.0, server |
| 4 | Toolchain (built 2026-12-07 on `toolchain`, PR #213; waits for the phone install) | Kotlin 2, Android build tools, server library, image runtime; Dependabot security updates on | Tests, emulator job and a phone install over the old build; model scores unchanged | its own release |

## Step notes

### Second-model warning
If the second model can't load, no picture alerts. Home's Screen checks row and "Is capture working?" say so, and a
change from working to unavailable is a partner alert (`integ capture_verifier`).

### Speed by app type
At most 5 seconds either way from today's 90 s average (`dns/CapturePolicy`, `dns/WatchScope.Group`):

| Group | Average gap |
|---|---|
| Browsers, video, photos, social and messaging | 85 s |
| Other apps | 90 s (unchanged) |
| Games | 95 s |

Hot mode and same-screen backoff stay as they are. No per-app history.

### Other screen sizes
Picture crops assume screenshot pixels equal screen coordinates (plan 15, A6). Scale the boxes when the two sizes
differ, and cover it with unit tests.

### Report redo
One headline (all clear, things to look at, protection off, silent, or gaps), a 7-day strip where a tap shows that day,
pictures, what happened (routine lines folded), what's missing, and app/site/blocked lists folded under More detail.
Rules in `static/report-model.js`, tested in node. Days before the first summary (a new phone or partner) show as no
data without counting as a gap. Release waits for the maintainer's look.

### Replies to alerts
Plan 12 §4. Open: fixed replies or free text. Free text would be sealed like the report, because alert text is
readable by the server. Goes by PR (server and protocol, D-043).

## Parked

| Item | What would reopen it |
|---|---|
| Tuning the quiet review rules | About 10 answered review cards |
| Phone checks for 3.3.0 onward, two-phone alert test, practice server restore | Before relying on a release for someone else |
| Faster alerts for partners (plan 12 §6) | Measured alert delay that matters |
| Removing someone from a group (plan 14) | A group that needs it |
| F-Droid (plan 11) | Wanting that audience |
| Window-only screenshots (#195, left open) | The maintainer asks |
| Company or fleet mode, SMS, outside API (plan 16), partner guide page, partner UI options | The maintainer asks |

## Inbox

(empty)
