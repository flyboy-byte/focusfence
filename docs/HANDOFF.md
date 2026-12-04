# Handoff (2026-12-04): 3.6.0 released (server 2.5.0)

Replaces the previous handoff. Read with `STATE.md` (status block), [`releases/3.3.0.md`](releases/3.3.0.md) (what
changed and the phone checks) and [`models.md`](models.md) (which models ship and why, D-045).

## Plan 21: released as 3.5.0 with server 2.4.0 (2026-12-03)

Merged to main (PR #189). **Read [`plans/21-reliability.md`](plans/21-reliability.md) first**: status of every item
in the 2026-12-02 proposal, where the branch deviates from it, and what remains. Notes:
[`releases/3.5.0.md`](releases/3.5.0.md). Server deploys before or with the app. The second model ships in `assets/classifier/`.
Latest additions (bounded relay queue, share failed/expired states,
honest labels, `tools/bench/compare.py`, partner email-backup choice) were never run on a device or in a browser.

## Where it stands

- **Live:** app `v3.6.0-accountable` (code 68) and `server-v2.5.0` (protocol 3): [`releases/3.6.0.md`](releases/3.6.0.md), not checked on a phone. PR #195 (window-only screenshots, Android 14+) is not merged. Before that 3.5.1: Codex's audit fixes (#190-#194) on 3.5.0 ([`releases/3.5.1.md`](releases/3.5.1.md)). 3.5.0 was plan 21. Before that 3.4.1: Screen checks as in 3.2.1 plus plan 20's site tiers
  ([`releases/3.4.0.md`](releases/3.4.0.md), fixes in [`releases/3.4.1.md`](releases/3.4.1.md)); bars are starting values in `dns/SiteTier`, judged with `analyze_logs.py --tiers`.
- **Public server:** warns of silence after 4 hours (`FF_STALE_MINUTES=240` in `/etc/ffbackend/env`; set 60 to undo,
  then restart `ffbackend`). Turning off uninstall protection still alerts at once when the phone is online.
- **Not checked on a phone:** 3.4.1, 3.4.0, 3.3.0, and most of 3.2.0 and 3.2.1. Don't stack another release before they have.
- **Not released:** plan 19 item 7 (the updater accepting a changed signing key). The key change is on hold; the
  maintainer decides when. Releases use the same key as before.
- **Unchanged on purpose:** a reboot or app update still starts the filter after a deliberate disconnect.
- **Bench data** is kept outside git in the maintainer's `.bench/` (`MANIFEST.md` there; `tools/bench/README.md`, "Saved
  data"). The maintainer chose to keep the uncompressed copies for now: don't delete them.
- PR #178 (a review of screen checks and partner delivery) was closed unmerged; its findings are fixed or listed as
  open in the 3.2.0 release note.

**Public-repo rule:** code, docs, tests, commits and PRs describe what the app does, never what the owner viewed, said
about it, or prefers. No times, apps, page descriptions or alert counts from an export; test strings are made up.

## How changes land (D-043)

Ordinary changes go straight to `main` after `tools/check.sh`; PRs for server, protocol, encryption, updater, signing,
workflows and big changes. Table and release steps: `AGENTS.md`.

## Reliability reassessment (2026-12-02)

[`reviews/2026-12-02/`](reviews/2026-12-02/) is a source-pinned implementation briefing with 17 findings and eight
opt-in baseline probes. It adds no runtime fixes and does not replace the phone checks below. Start with email
acknowledgement, owner-notice and outgoing-alert completeness, and consistent recovery; the briefing distinguishes
confirmed behavior from device/load-test risks and product proposals. Historical probes intentionally describe the
baseline's defects; normal CI excludes them. Validation and fix acceptance criteria are in the packet.
The [detection investigation](reviews/2026-12-02/DETECTION.md) adds measured ablations and a proposed record-only
content verifier. Explicit-content recall remains unknown; no model or partner-alert policy was changed.

## Next, in order

**3.4.1 released 2026-12-02** (coverage and battery fixes). **3.4.0 released 2026-12-01** (plan 20). First: the checks in [`releases/3.4.1.md`](releases/3.4.1.md), [`releases/3.4.0.md`](releases/3.4.0.md) and
[`releases/3.3.0.md`](releases/3.3.0.md) (ask once). Then exports through `analyze_logs.py --tiers`: a dropped flag
answered "real" lowers a bar. Plan 20 part 5 (male chest) only if the bench and exports call for it. Then the list below.

**3.2.1 released 2026-11-30** ([`releases/3.2.1.md`](releases/3.2.1.md)): the audited screen-check changes, same two
models (D-045, [`models.md`](models.md)). Next model work: a record-only Marqo, timed on a phone first.

0. ~~Walk back D-044, second look, squares, model decision~~: released in 3.2.1 (2026-11-30). The bench and the
   audit are in [`models.md`](models.md) and [`research/2026-11-30-detection-audit.md`](research/2026-11-30-detection-audit.md).
   Not adopted: A+B rules, any second model (each veto lost known catches). Next model work, after real use: a
   record-only Marqo, timed on a phone first (D-045).
1. Still unchecked from 3.2.x: Review screenshots marks each card, apps that skip the filter stay ticked.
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
