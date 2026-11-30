# Handoff (2026-11-30): 3.2.0 and server 2.2.0 released

Replaces the previous handoff. Read with `STATE.md` (status block) and
[`releases/3.2.0.md`](releases/3.2.0.md) (what changed, why, how to check it, what's open).

## Where it stands

- **Live:** app `v3.2.0-accountable` (code 61) and `server-v2.2.0`.
- **3.2.0:** #179 to #186. Partner apps no longer skip alerts; the report's flagged count; update retry; review cards;
  covered parts alone no longer flag (D-044); Screen checks without the old key and the Advanced fold; runs of alerts buzz
  once an hour; server front page; front-screen state in the log.
- **Public server:** warns of silence after 4 hours (`FF_STALE_MINUTES=240` in `/etc/ffbackend/env`; set 60 to undo,
  then restart `ffbackend`). Turning off uninstall protection still alerts at once when the phone is online.
- **Not checked on a phone:** anything in 3.2.0. Don't stack another release on it before it has run.
- PR #178 (a review of screen checks and partner delivery) was closed unmerged; its findings are fixed or listed as
  open in the release note.

**Public-repo rule:** code, docs, tests, commits and PRs describe what the app does, never what the owner viewed, said
about it, or prefers. No times, apps, page descriptions or alert counts from an export; test strings are made up.

## How changes land (D-043)

Ordinary changes go straight to `main` after `tools/check.sh`; PRs for server, protocol, encryption, updater, signing,
workflows and big changes. Table and release steps: `AGENTS.md`.

## Next, in order

0. **First: walk back D-044.** Covered parts alone no longer reaching partners at all was judged too far
   (2026-11-30). Proposed fix, to confirm before building: a covered-part match with a first-model score at the old bar
   goes to partners as a blurred picture **without a sound**, labelled "suggestive, no other signs"; with explicit words
   just before, it buzzes as now. Update D-044, `FlagPolicy.decide`, `AlertGroup`/`Digest` wording, README and the
   release note's "Changed" table in the same change. Ship in the next release with whatever the 3.2.0 test turns up.
1. Install 3.2.0 on both phones (ask once): Screen checks shows frequency and logs in the main card, Review screenshots
   marks each card, apps that skip the filter stay ticked.
2. Real use, then an export. `tools/analyze_logs.py export.zip --shots risky` for what wrong flags have in common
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
