# Handoff (2026-12-16): 4.7.0 released (server 2.10.0)

Replaces the previous handoff. Read after [`../STATE.md`](../STATE.md).

## Where it stands

| | |
|---|---|
| Live | app `v4.7.0-accountable` (code 82, `com.flyboybyte.focusfence`), `server-v2.10.0` (protocol 3; level 2 apps still served) |
| Unreleased | nothing |
| 4.7.0 | [notes](releases/4.7.0.md): pause blocking for 10 minutes (D-055), a new phone keeps partners and groups (D-054) |
| 4.6.0 | [notes](releases/4.6.0.md): Connections screen, network DNS first again after 10 minutes (D-053), swapped partner keys refused, [audit](audit.md) and [threat model](threat-model.md) pages, releases can be checked |
| 4.5.0 | [notes](releases/4.5.0.md): new partner screen, setup ends on "Protected", Check it works, core lists built in and list downloads off by default, one ad blocker (D-051), three themes removed (D-052) |
| 4.4.0 | [notes](releases/4.4.0.md): opt-in update checks, calmer first look, new site |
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
| Open PR | #195, screenshots of the watched window only (Android 14+). Not wanted for now: leave it |

**Public-repo rule:** code, docs, tests, commits and PRs describe what the app does, never what the owner viewed, said
about it, or prefers. No times, apps, page descriptions or alert counts from an export; test strings are made up.

## Next

In this order (maintainer, 2026-12-15). [Plan 29](plans/29-easier-everywhere.md) is done and released. [Plan 30](plans/30-pause-blocking.md) (pause blocking for
10 minutes) is scoped and comes after the new-phone move.

1. ~~Keep partners on a new phone~~ built 2026-12-15, unreleased: needs server 2.10.0 live before the app. Then the pause
   (plan 30), then **a longer wait** ([plan 28](plans/28-next-directions.md)): no lockdown; proposed 10 minutes, 30 minutes or 1 hour.
2. **F-Droid** ([playbook](fdroid.md); on hold). 4.6.0 cleared its first blocker; the age rule passes 2027-01-23.

Still open from before: a partner opening a report from a restored copy, and further audits.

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
