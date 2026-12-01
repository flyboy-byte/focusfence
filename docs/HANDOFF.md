# Handoff (2026-11-30): 3.2.1 and server 2.2.0 released

Replaces the previous handoff. Read with `STATE.md` (status block), [`releases/3.2.1.md`](releases/3.2.1.md),
[`releases/3.2.0.md`](releases/3.2.0.md) and [`models.md`](models.md) (which models ship and why, D-045).

## Where it stands

- **Live:** app `v3.2.1-accountable` (code 62) and `server-v2.2.0`. 3.2.1 is screen checks only ([`releases/3.2.1.md`](releases/3.2.1.md)).
- **3.2.0:** #179 to #186. Partner apps no longer skip alerts; the report's flagged count; update retry; review cards;
  covered parts alone no longer flag (D-044); Screen checks without the old key and the Advanced fold; runs of alerts buzz
  once an hour; server front page; front-screen state in the log.
- **Public server:** warns of silence after 4 hours (`FF_STALE_MINUTES=240` in `/etc/ffbackend/env`; set 60 to undo,
  then restart `ffbackend`). Turning off uninstall protection still alerts at once when the phone is online.
- **Not checked on a phone:** anything in 3.2.0 or 3.2.1 (3.2.1 was cut on the maintainer's request before 3.2.0 ran).
  Don't stack another release before they have.
- **On `main`, unreleased:** `13fc430`, shot records gain `cap_t`, `held`, `parts_screen`, `parts_pics`, `parts_sq`
  (exact join with review answers, second-look outcomes, body parts per input). Ships in the next release, when asked.
- **Bench data** is kept outside git in the maintainer's `.bench/` (`MANIFEST.md` there; `tools/bench/README.md`, "Saved
  data"). The maintainer chose to keep the uncompressed copies for now: don't delete them.
- PR #178 (a review of screen checks and partner delivery) was closed unmerged; its findings are fixed or listed as
  open in the release note.

**Public-repo rule:** code, docs, tests, commits and PRs describe what the app does, never what the owner viewed, said
about it, or prefers. No times, apps, page descriptions or alert counts from an export; test strings are made up.

## How changes land (D-043)

Ordinary changes go straight to `main` after `tools/check.sh`; PRs for server, protocol, encryption, updater, signing,
workflows and big changes. Table and release steps: `AGENTS.md`.

## Next, in order

**[`plans/19-filter-restart-and-cleanup.md`](plans/19-filter-restart-and-cleanup.md) is built (2026-11-30), unreleased,
nothing tried on a phone.** Items 1 to 5 are commits on `main` (filter restart, Data Saver warning, no classic layout,
three DNS choices, "What it checks"). Item 6 is on branch `plan19-pages` and item 7 on `plan19-key-rotation`, each to
land by pull request. Check `git status` for what is still only local. Next: merge, release when asked (server first),
then the plan's phone checklist. Release only when asked.

**3.2.1 released 2026-11-30** ([`releases/3.2.1.md`](releases/3.2.1.md)): the audited screen-check changes, same two
models (D-045, [`models.md`](models.md)). Next model work: a record-only Marqo, timed on a phone first.

0. ~~Walk back D-044, second look, squares, model decision~~: released in 3.2.1 (2026-11-30). The bench and the
   audit are in [`models.md`](models.md) and [`research/2026-11-30-detection-audit.md`](research/2026-11-30-detection-audit.md).
   Not adopted: A+B rules, any second model (each veto lost known catches). Next model work, after real use: a
   record-only Marqo, timed on a phone first (D-045).
1. Install 3.2.1 on both phones (ask once): Screen checks shows frequency and logs in the main card, Review screenshots
   marks each card, apps that skip the filter stay ticked.
2. Real use, then an export. Mark review cards right or wrong: they decide D-045's next step.
   `tools/analyze_logs.py export.zip --shots risky` (second-look counts at the top) for what wrong flags have in common
   (screen name, calls, address, lookups); the header's `block_lists` (every list that is on should have entries); the
   "app & connection problems" section; `flag_context`, `flag_body`, `feed_grouped`, `body_runs`, `text_alerts`,
   battery. From a phone that misses check-ins, its own export.
3. The two-phone alert test: [`partner-phone-test.md`](partner-phone-test.md).
4. Then decide: should a weak body match with no other sign alert quietly? (Offered, not approved.) Lookups and
   addresses may raise confidence; their absence must not clear a flag.
5. Undecided: deleting the old encrypted copies from the app; keeping body box positions; every screen on a Pixel
   (bars, keyboard).
6. Audit items still open (plan 15): A3 pin `docker/login-action`, A4 Dependabot security updates (owner's call), A5
   toolchain, A6 crop coordinates on scaled displays.
7. Then F-Droid (plan 11), partner polish, push: ask which first, after more real testing.

Two branches from closed PRs remain on GitHub (`chore/release-3.1.2`, #131; `journey-3`, #95), each with commits not on
`main`. Delete only if the owner says.

## Parked (don't build unless asked)

Replies to alerts, a partner guide page (closed PR #108), push (notes in plan 12), the partner UI options (plan 12),
F-Droid (plan 11), SMS (Twilio scope). Removing someone from a group (plan 14: not in v1). An outside API (plan 16, scoped
only). Emulator test in CI (plan 15 item 4, with its trigger).
