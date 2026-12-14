# Handoff (2026-12-13): 4.3.2 released (server 2.9.0)

Replaces the previous handoff. Read after [`../STATE.md`](../STATE.md).

## Where it stands

| | |
|---|---|
| Live | app `v4.3.2-accountable` (code 78, `com.flyboybyte.focusfence`), `server-v2.9.0` (protocol 3; level 2 apps still served) |
| 4.3.2 | [notes](releases/4.3.2.md): partner screen fix, Settings switch for it |
| 4.3.1 | [notes](releases/4.3.1.md): owner's screenshot ranges and VPN protect, no wait to clear logs or ease a goal |
| 4.3.0 | [notes](releases/4.3.0.md): partner screen, daily default for new partners, app time vs usual and installs, faster screen checks |
| 4.2.0 | [notes](releases/4.2.0.md): health on Home, three themes, widget, who-sees-what page, screenshot tests, [report-page security review](reviews/2026-12-10-report-page-security.md) |
| 4.1.1 | [notes](releases/4.1.1.md): goals removable at once and fillable for earlier days, phone-time graph on the report |
| 4.1.0 | [notes](releases/4.1.0.md): green/red/blank goal days with week arrows, first-run and Guide on/off list, themes, fuller Blocking tab, renaming (server 2.8.0), uninstall-protection row, admin-crash fix, [Samsung audit](audits/2026-12-09-samsung.md) |
| 4.0.0 | [notes](releases/4.0.0.md): new app ID and name (a new install, fresh start), private-tab alerts in Vanadium |
| 3.8.0 | [notes](releases/3.8.0.md): report page fix, private tabs and filter-dodging apps alert partners, newer build tools and runtime |
| 3.7.0 | [notes](releases/3.7.0.md): goals, partner replies and cheers, report redo, words-only checks, backup off ([audit](audits/2026-12-07-pre-release-3.7.md)) |
| 3.6.1 | [notes](releases/3.6.1.md): AI-chat word alerts (D-046), screenshot retry every 15 s instead of every second |
| 3.6.0 | [notes](releases/3.6.0.md): alert receipts, report coverage, mixed-key history, restore check, detection fixtures and scorecard |
| 3.5.x | [3.5.0](releases/3.5.0.md) reliability and quiet review; [3.5.1](releases/3.5.1.md) second-model and capture fixes |
| Phone checks | Mostly none yet for 3.3.0 through 3.8.0; 3.2.x only in part |
| Open PR | #195, screenshots of the watched window only (Android 14+). Not wanted for now: leave it |

**Public-repo rule:** code, docs, tests, commits and PRs describe what the app does, never what the owner viewed, said
about it, or prefers. No times, apps, page descriptions or alert counts from an export; test strings are made up.

## Next, in order

1. The phone checks in [4.3.2's notes](releases/4.3.2.md), [4.3.1's](releases/4.3.1.md), [4.3.0's](releases/4.3.0.md) and [4.2.0's](releases/4.2.0.md), then use it and take an export.
   `tools/analyze_logs.py export.zip --detection-scorecard`, `--tiers`, and the "app & connection problems" section.
2. Two phones and a browser: [`partner-phone-test.md`](partner-phone-test.md) and the phone checks in the 3.6.0 and
   3.5.0 notes. Include a lost-connection retry, a report key change and a silent phone.
3. Restore drill: done 2026-12-10 on a copy of the live data (checks passed). Still to try: a partner opening a report
   from a restored copy.
4. Further audits, then work from their findings.

## Known gaps

- Reinstalling means adding every partner again: partner links are tied to a key that can't leave the phone. Worth
  scoping before the next change that forces a reinstall.
- No large-font or screen-reader pass has been done on the screens.
- Detection misses are unmeasured: [`plans/27-detection-validation.md`](plans/27-detection-validation.md).
- If the second model can't load, no picture alerts; only a report line says so.
- What the quiet rules miss is not measured yet: wait for about 10 answered review cards before changing a bar. The 0.80 bar was chosen with a simpler resize than the app uses.
- The log-counter recovery at start (`data/EventLog.init`) has no test of its own.
- Plan 21's accepted deviations: [`plans/21-reliability.md`](plans/21-reliability.md).
- Plan 15 audit items A3 (pin `docker/login-action`) and A6 (crop coordinates on scaled displays); AGP 9.
- Words-only checks can't tell that a browser tab is private (that takes a screenshot).

## Standing facts

- **How changes land (D-043):** ordinary changes to `main` after `tools/check.sh`; PRs for server, protocol,
  encryption, updater, signing, workflows and big changes. Squash merges only. Release steps: `AGENTS.md`.
- **Deploy the server before releasing the app** when both change.
- **Public server:** warns of silence after 4 hours (`FF_STALE_MINUTES=240` in `/etc/ffbackend/env`).
- **Not released:** plan 19 item 7 (the updater accepting a changed signing key). On hold; releases use the same key.
- **Unchanged on purpose:** a reboot or app update still starts the filter after a deliberate disconnect.
- **Bench data** is outside git in the maintainer's `.bench/`: don't delete it.
- Remote branches from closed PRs (`chore/release-3.1.2`, `journey-3`, `codex/feedback-assessment-20261129`): delete
  only if the maintainer says.
- Reviews: [`reviews/2026-12-02/`](reviews/2026-12-02/) (reliability and detection proposal) and the
  [competitor parity review](reviews/2026-12-04-competitor-parity.md).

## Parked (don't build unless asked)

Replies to alerts, a partner guide page (closed PR #108), push (plan 12), partner UI options (plan 12), F-Droid
(plan 11), SMS, removing someone from a group (plan 14), an outside API (plan 16).
