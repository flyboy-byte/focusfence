# Plan 23: goals, then ready for wider use (2026-12-07)

**Status: agreed 2026-12-07, building.** Follows plan 22 (whose step 2, the report redo, this builds on). Nothing here is
released until the maintainer has seen it.

## Decisions (the maintainer's, 2026-12-07; do not re-ask)

| Question | Answer |
|---|---|
| What goals are | The owner's own goals, written by them. Not generated from app data |
| Who sets them | The owner sets and changes them; partners see progress. Partners are told when one is removed or made easier |
| F-Droid | Prepare everything; the maintainer opens the MR |
| App ID | A new ID for every build (plan 11, D1 = b): F-Droid would read `app.focusfence.accountable` as a domain nobody here owns |
| Polish | Claude's pick: first-run setup, adding a partner, updates |

PROPOSED (Claude): the new ID is `com.flyboybyte.focusfence`, from the maintainer's own domain. The code namespace stays
`app.focusfence`.

## Steps

| # | Step | Done when |
|---|---|---|
| 1 | Goals in the app (built 2026-12-07) | Add, tick, edit and remove goals; unit tests for the rules |
| 2 | Goals in the report (built 2026-12-07) | Partners see each goal's week and streak; node tests; screenshots |
| 3 | F-Droid build (built 2026-12-07; screenshots and the MR are the maintainer's) | `fdroid` flavour with no updater code, store text, recipe draft, `docs/fdroid.md` |
| 4 | New app ID (bridge built 2026-12-07; the GitHub flip waits for the bridge release, `docs/fdroid.md`) | Both flavours build under the new ID; the old app tells its owner to install the new one |
| 5 | Polish (built 2026-12-07: setup checks Private DNS and background running; server help link; the move between IDs) | Setup, adding a partner and updates walked through and the roughest spots fixed |

## Goals

- A goal is a line of the owner's own text and how often: every day, or N days a week.
- The owner ticks it done for today or yesterday (a missed evening can be caught up the next morning, no further back).
- Progress: this week's days, whether the week's target is met, and the streak (days in a row for a daily goal,
  weeks in a row for an N-a-week goal).
- The goal's text is the owner's: it travels only inside the sealed report (`goals` field of each summary), never in an
  alert, because alert text is server-readable. Removing a goal or lowering how often is an alert without the text
  ("A goal was removed", "A goal was made easier"); adding one and ticks are report-only.
- Rules: `dns/Goals` (pure, tested). Store: `data/GoalStore`. UI: a Goals card on Home and `GoalsActivity`.

## Polish (step 5, Claude's pick)

| Where | Found | Done |
|---|---|---|
| First run, "Turn on protection" | Never checked Private DNS (set to a provider, the filter sees nothing) or asked to run in the background | Both checked after the filter is on, with a button each |
| First run, screen checks | "48-pixel copy (48 pixels across)" said twice | Reworded |
| Partners, no server yet | Nothing said where a server comes from | "No server? How to get one" opens the README section |
| Updates | The new app ID would have failed as "invalid" | The bridge (`docs/fdroid.md`) |

Not done: phone screenshots for the store (needs a phone), a settings export/import for the move.
