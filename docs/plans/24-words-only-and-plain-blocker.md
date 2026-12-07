# Plan 24: words-only checks, and the plain blocker still works (2026-12-07)

**Status: built 2026-12-07, in 3.7.0.** The maintainer asked whether the app still works as a plain blocker without
accountability, and for a way to have accountability without screenshots (screenshots stay the flagship).

## Words only (built)

- First run, "Check the screen": **Screenshots and words (recommended)**, **Words only, no screenshots**, or skip.
  Words only turns on screen-text checks (explicit-word alerts, app name only) and takes no screenshots.
- The sealed report carries `checks` ("filter,shots,words"); the report's week card says "Words on screen are
  checked. No screenshots: they chose words only." Apps before 3.7 send nothing and the page says nothing.
- Turning screenshots off later is still a loosening change partners hear about (`integ capture_screenshots`).
- Not a separate mode in code: the same settings, offered as a choice. PROPOSED (Claude), not built: a Settings entry
  that names the three choices again.

## Plain blocker, no accountability (checked by reading the code, not on a phone)

| Where | Without a server, partners or screen checks |
|---|---|
| Home | Filter, lists, strict mode, goals work; Partners and Screen checks rows say Off; the layer count reads "2 of 7", a mild nudge |
| Sync | `Sync.kick` does nothing without a server: no network, no errors |
| Blocking | Own rules, schedules, limits and sections work as before |
| Block lists | Adult and bypass lists can't be Off (Report or Block). Deliberate: accountability is the point |
| Goals | Work alone; nothing is sent |

Not done: a walk-through on a phone with every accountability step skipped.
