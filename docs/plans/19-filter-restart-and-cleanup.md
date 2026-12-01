# Plan 19: the filter restarts itself, simpler screens, better partner pages (2026-11-30)

**Status:** built 2026-11-30 (unit tests only, unreleased; items 6 and 7 on their own branches). **Target:** app 3.3.0 (code 63) and the next minor server release, tagged only when
the maintainer asks. Written to be built without further design decisions: where a choice was open, the default is
chosen below and listed in [Open decisions](#open-decisions).

## Rules for whoever builds it

Read [`AGENTS.md`](../../AGENTS.md) first. The ones this plan will test:

| Rule | Here that means |
|---|---|
| Verify, don't assert | Nothing in this plan has run on a phone. Say "unit tests and CI" unless a phone showed it |
| One change per commit, `tools/check.sh` before each push | Seven work items, at least seven commits |
| Server and updater changes land by pull request | Items 6 and 7. Everything else goes straight to `main` |
| The log format is add-only | New values and counters only; `docs/specs/event-log.md` in the same commit |
| Public repo | No real phone data, counts, apps or quotes anywhere. Test strings are made up |
| No release, no server deploy, no tag | Only when the maintainer asks |
| Titles are user-facing | They become the "What's new" lines |

Environment: `ANDROID_HOME=$HOME/Android/Sdk JAVA_HOME=/usr/lib/jvm/java-21-openjdk tools/check.sh`. There is no
emulator installed. Without those two variables the build fails with only a Java version number as the reason.
`tools/check.sh` can be killed for memory; run it again before concluding anything. The server compiles all of
`app/.../dns/`, so a change there (items 1, 4, 6) must also pass the server tests, which the script runs.

## Order

| # | Work | Lands | Size |
|---|---|---|---|
| 1 | The filter restarts itself, and partners hear it in plain words | `main` | largest app item |
| 2 | Warn when Data Saver restricts the app | `main` | small |
| 3 | Remove the classic layout | `main` | small |
| 4 | Three DNS choices | `main` | small |
| 5 | Rework "What it checks" | `main` | medium |
| 6 | Partner report page and server front page | **PR** | medium |
| 7 | The updater accepts a rotated signing key | **PR** | small |

Docs a change makes untrue are fixed in that item's commit.

The new screenshot log fields (commit `13fc430`) are already on `main` and ship with the release.

---

## 1. The filter restarts itself

### The bug (read from the code)

If Android kills the app's process, the process and the accessibility service can come back while `DnsVpnService` does
not. The filter is started only by onboarding, Home (`ui/HomeFragment.onResume` and the switch),
`vpn/AutoStartReceiver` (boot, app update) and `UiUtil.restartVpnIfRunning`. `Monitor.checkIntegrity` records
`vpn=stopped` but starts nothing. `onStartCommand` returns `START_STICKY` and Always-on VPN may be set; neither can
be relied on, and why they can fail is **unknown**. So the filter can stay off until a reboot, an update, or someone
opening the app.

Three things make it worse:

- Partners get one line, `vpn changed: running → stopped` (`Digest.alertText` has no words for the `vpn` key).
- `Digest` counts off time only from `svc vpn` stop records. A killed process writes none, so the report's
  "off for N minutes" misses it, and a later hourly slice never knows the filter was already off.
- The report page's headline looks only at check-ins, so it can say "Checking in normally" with the filter off (item 6).

### Design

**Pure rule, `dns/VpnRevive.kt`** (add it to the purity list in `CLAUDE.md`):

```kotlin
object VpnRevive {
    const val RETRY_MS = 5 * 60_000L
    const val TELL_AFTER_MS = 15 * 60_000L
    const val REPEAT_MS = 4 * 3_600_000L

    data class State(val offSince: Long = 0, val lastTry: Long = 0, val lastTold: Long = 0)
    data class Plan(val start: Boolean, val tell: Boolean, val state: State)

    fun plan(wanted: Boolean, running: Boolean, restarting: Boolean, blocked: Boolean, s: State, now: Long): Plan
}
```

| Input | Result |
|---|---|
| Not wanted, or running | Nothing; state reset to empty |
| Restarting (`RestartGrace`) | Nothing; state kept |
| Wanted and off | `offSince` set on first sight and kept |
| Off, not blocked | `start` when never tried or `RETRY_MS` ago |
| Off, blocked | Never `start` |
| Off for `TELL_AFTER_MS`, then every `REPEAT_MS` | `tell` |
| A stored time later than `now` (clock moved) | Treat as unset |

**Android side, `vpn/VpnKeeper.kt`**, called as the **last step of `Monitor.checkIntegrity`**, and only when the
process is past `STARTUP_GRACE_MS`. This order is the point: the integrity trail records "stopped" first, so a gap
that is repaired in seconds is still never silent.

- `wanted` = `VpnWanted.get`; `restarting` = `elapsedRealtime() < DnsVpnService.restartingUntil`.
- Compute `blocked` only when wanted and not running, **in this order**, stopping at the first true one:
  1. the revoked flag (below);
  2. another VPN is active (any network with `TRANSPORT_VPN` while ours isn't running);
  3. `VpnService.prepare(ctx) != null`.

  > **Order matters.** In Android's source, `VpnService.prepare()` is not a pure question: if this app was consented
  > before, it takes the VPN slot back from another app unless that one is always-on
  > (`connectivity/Vpn.prepare`, the `isVpnPreConsented` branch). Calling it first would disconnect someone's other VPN.
- On `start`: `startForegroundService(ACTION_START)` inside `try`; catch `IllegalStateException` (covers
  `ForegroundServiceStartNotAllowedException`) and `SecurityException`, log `err`, count `vpn_revive_fail`, post the
  owner notification. Android 12+ allows a background start when the app is exempt from battery optimisation
  (documented); otherwise expect the exception.
- On `tell`: write urgent `svc vpn still_off` with detail `min=N`, post the owner notification, `Sync.kick`.
- Persist `State` in `VpnWanted`'s prefs file (`focusfence_vpn_state`), not the `focusfence` file.
- Counters: `vpn_revive`, `vpn_revive_fail`, `vpn_still_off`.

**Make sure the check actually happens** (no new timers beyond one delayed check, AGENTS rule 6):

- `FocusFenceApp.onCreate` already calls `checkIntegrityAsync`; also post one more check at `STARTUP_GRACE_MS + 500`.
- `SyncWorker.doWork`, first thing (before the `hasWork` return): if wanted and not running, sleep until the process
  is past the grace period (at most 20 s; it's a worker thread), then run the integrity check.
- Battery broadcasts already run the check while the accessibility service or filter is attached.

**A deliberate disconnect stays disconnected.** Add a `revoked` boolean to `VpnWanted`: set in `onRevoke` **before**
`stopVpn()`, cleared when `startVpn` succeeds. Revoked means: no automatic start, but the `tell` reminders still go
out. Opening the app keeps its current behaviour.

**Alert wording** (`dns/Digest`), as constants so the server can match them:

| Record | Partner text |
|---|---|
| `integ vpn` → `stopped` | `Website filter stopped` |
| `integ vpn` → `running` | `Website filter running again` |
| `svc vpn still_off min=N` | `Website filter is still off after N h` (minutes under 60) |

**Report off time** (`dns/Digest`): new constructor argument `startsOff: Boolean = false` (sets `offSince = fromT`);
`add` also opens an off span on `integ vpn=stopped` and closes it on `integ vpn=running`, without double counting
when a `svc` stop already opened one. `SyncWorker.serverReport` passes `startsOff = state.offSince in 1..from`.

**Check while there:** `startVpn`'s `establish_failed` path calls `stopSelf()` before any `startForeground()`. A
service started with `startForegroundService` that stops without calling it crashes the process on Android 8+. Call
`startForeground` first on that path (confirm the claim against Android's docs before writing the commit message).

### Tests

- `VpnReviveTest`: every row of the table, including blocked + tell, retry spacing, repeat spacing, clock moved back.
- `DigestTest`: new wording; off minutes from an integ-only outage; a slice that starts off and ends off; a slice
  that starts off and recovers; stop record plus integ record counted once. `AlertPrefsTest`: `still_off` is important.

### Done when

CI green, and reading the diff shows no path that starts the filter when `wanted` is false, revoked is set, or
another VPN is active. Phone behaviour stays unverified until the checklist at the end is run.

---

## 2. Warn when Data Saver restricts the app

With Data Saver on and the app not marked "Unrestricted data", background data on mobile networks is limited, so
check-ins and alerts can wait. The app never looks at this today.

- `Monitor.integrityState`: key `data_saver` from `ConnectivityManager.restrictBackgroundStatus`:
  `off` (disabled), `allowed` (whitelisted), `restricted` (enabled).
- `Digest.alertText`: return null for `data_saver` (as for `vpn_metered`): it is a hint, not a protection change.
- Home → Needs attention (`HomeFragment.refreshAttention`, `fragment_home.xml`): a row when `restricted`:
  "Data Saver can delay partner alerts when you're off Wi-Fi." Button "Allow" →
  `Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS` with a `package:` URI, in `runCatching`.
- Export meta (`DiagnosticsActivity`, next to `dns_mode`): add `data_saver`.
- The app **cannot** read the switch while Data Saver is off. Don't claim it can.
- Test: `DigestTest` (no alert for `data_saver`).

## 3. Remove the classic layout

| File | Change |
|---|---|
| `data/UiPrefs.kt` | Delete |
| `res/menu/menu_bottom_nav.xml` | Delete. Point `activity_main.xml`'s `app:menu` at `menu_bottom_nav_tabs` |
| `MainActivity` | Drop `classic`, the `menu.clear()` / `inflateMenu` pair, the `nav_stats` branch and its import. Fix the "classic layout" comments here and in `StatsActivity`, `MonitoringActivity`, `AccountabilityActivity` |
| `ui/SettingsFragment`, `fragment_settings.xml` | Remove `labelAccountability`, `groupAccountability` (`rowPartners`, `rowChecks`, `rowSetup`), `rowCategories`, `rowClassic`, and `groupAccountability` from the tiling list; remove `rowCategories`' value binding |
| `ui/BlocklistFragment` | The Block lists section is always added |
| `strings.xml` | Remove `classic_layout*`, `nav_stats`, `settings_group_accountability`, and any string only the removed rows used (lint lists them) |

Keep `StatsActivity`/`StatsFragment`, `MonitoringActivity` and `AccountabilityActivity`: Home and notifications open
them. Confirm Setup is still reachable (Settings → Guide). Add `classic layout` to `tools/check_docs.py` `REMOVED`
(plan 19) and fix what it flags (`CLAUDE.md`, "UI (D-032)" paragraph).

## 4. Three DNS choices

| Choice shown | Stored as |
|---|---|
| Automatic (recommended) | `AUTO` |
| Block adult sites and malware (Cloudflare for Families) | `PRESET`, `cloudflare_family` |
| Block malware (Quad9) | `PRESET`, `quad9` |

- `dns/Upstreams`: remove `Mode.CUSTOM`, `custom`, `parseLine`, `parse`, `render`, the `cloudflare` and `google`
  presets and the `fallback` flag (fallback is always on). `Entry.Udp` stays: Automatic uses it for the network's own
  servers (check every caller before deleting a helper). `fromPrefs` turns `CUSTOM` or a removed preset into `AUTO`.
- `data/DnsUpstreamStore`: save mode, preset and the revision only; old keys are ignored.
- `vpn/DnsVpnService`: drop the `CUSTOM` branch.
- `SettingsFragment.chooseDnsServer`: a single-choice `MaterialAlertDialogBuilder` list with the intro text; delete
  `dialog_dns_server.xml` and the `dns_custom*`, `dns_fallback`, `dns_bad_lines`, `dns_need_entry` strings.
- Tests: rewrite `UpstreamsTest` for the three choices, preset-then-automatic order, and the old-prefs fallback.
- Docs: `STATE.md` DNS row, `README.md` DNS mention, `CLAUDE.md` DNS paragraph. `check_docs.py`: add a pattern for
  "your own DNS" / custom DNS server. The release note must say a custom server is replaced by Automatic.

## 5. "What it checks" (`activity_monitoring.xml`, `MonitoringFragment`)

Today: three switches with loose hints, a dropdown between them, two buttons. Target:

```
What it checks
  Screenshots                                   [switch]
    Now and then, in watched apps. Checked on this phone; never uploaded.
    How often                    Standard, about every 90 s  >
    Flag explicit pictures                      [switch]
      Each screenshot is checked on this phone. Off: nothing is flagged.
  ───────────
  On-screen text                                [switch]
    Words in watched apps, also where screenshots are blocked. Passwords are skipped.
  ───────────
  Watched apps                   All apps except Maps  >
```

- Reuse `row_pref` and `row_pref_switch` (check `ui/Tiles` for how Settings groups them); D-032, no nested cards.
- "How often" opens a single-choice dialog with the three `CapturePolicy.Level` labels; the dropdown goes.
- "How often" and "Flag explicit pictures" are indented under Screenshots and disabled (not hidden) when it's off.
- Watched apps summary: `WatchScope.describe(mode, labels, excludedLabels)` (the names version, as `Monitor` uses),
  first letter capitalised.
- "Logs" leaves the card; keep it as a text button below the privacy note.
- **Do not change guards:** turning any of the three off still goes through
  `UiUtil.guard(..., DISABLE_CAPTURE)`, and the switch shows the stored value while the guard is open.
- Android below 11: the screenshot rows stay disabled with `monitor_shots_unavailable`.
- Replace `monitor_ai_hint` (its 0.1 s figure no longer describes the checks).

## 6. Partner report page and server front page (pull request)

### Preview first

Make a throwaway harness in your scratch directory, **not in the repo**: take the CSS from `server/.../Web.kt`, the
markup `partnerPage` produces, and a copy of `static/report.js` with the final `load();` replaced by a call to
`render(digests, shots, alerts)` on made-up data. Screenshot at phone width, before and after:

```sh
google-chrome-stable --headless --screenshot=before.png --window-size=390,2200 file://…/preview.html
```

Look at both images before opening the PR, and attach nothing that came from a real phone.

### Report page

| # | Change | Where |
|---|---|---|
| 1 | Three headline states: **filter off** (red, "Website filter off since …"), silent (red, as now), checking in (green) | `Web.partnerPage` + `Main.kt` `/p/{token}` |
| 2 | In the app (`#app=1`): hide the page title and the "keep this link private" line (the app has its own title) | `report.js` adds `body.app`; CSS |
| 3 | **Keep app mode across form posts:** a redirect drops the `#…app=1` fragment. Remember it in `sessionStorage` | `report.js` |
| 4 | "How alerts reach you", "Your devices" and "Leave" go inside one closed `<details>` "Alert settings and devices", opened when the page has a notice about them | `Web.partnerPage` |
| 5 | Order: headline, unlock request, Needs attention, newest 3 flagged pictures with "See all", counts, range and tabs | `report.js` `render` |
| 6 | Four counts in 2×2 under 480 px; tab labels short enough for one row (Timeline, Pictures, Apps, Blocked) | CSS, `report.js` |
| 7 | Needs attention groups identical lines: "× 3, last 10:02" | `report.js` |
| 8 | "running again" counts as good news (`alarming()`) | `report.js` |

Filter-off state: a pure function in `dns/Digest.kt` (the server already compiles it),
`filterOffSince(alerts: List<Pair<Long, String>>): Long?`, walking oldest to newest. **Off:** starts with the new "stopped" or "still off" text, or the older lines
`vpn changed: running → stopped`, `Filter turned off`, `Filter VPN revoked`, `Filter failed to start`. **On:**
"running again" or `vpn changed: stopped → running`. Use only alerts since the partner joined, as `/alerts` does.
Old app with new server must work, so keep the old strings.

### Front page (`Web.homePage`)

| Add | Notes |
|---|---|
| "Reports in this browser" | `report.js` page `home`: keys of IndexedDB `ff_devices` store `d` are report tokens; link each to `/p/{token}`, with "Forget" (`devDel`). Save the owner's name into the record when a report opens, and say "A report" for old records. Hidden when empty or without JavaScript |
| "Invite or group code" | The same box already serves both (`/c/{code}`); say so |
| Footer | Server version, "Run your own server" (`server/README.md` on GitHub), "How your data is handled" (the repo's privacy page), "Get the app" |

- `Main.kt` security headers allow scripts only on `/p/`, `/j/`, `/c/`, `/admin`: add `path == "/"` (a prefix test
  on `/` would allow every page). `homePage` also needs the server version passed in.
- No admin link, no list of anything the server knows, no sign-in (plans 13 and 14).
- All text from storage goes through `textContent` (the file's rule).

Tests: `ServerTest` for each headline state, the closed settings block, the front page's headers and that it lists
nobody; a unit test for `filterOffSince` including old strings. `tools/check_protocol.py` should stay clean: no
request or response shape changes. If one does, that is a protocol level (D-041): stop and ask.

## 7. The updater accepts a rotated signing key (pull request)

Groundwork only: **no key changes in this plan.** Today `update/Installer.verify` requires the downloaded APK's
signer set to equal the installed one (`UpdateCheck.sameSigner`), so an APK signed with a new key plus a rotation
proof would be refused by the app even though Android would install it. This has to ship, signed with the **current**
key, before any switch.

- `dns/UpdateCheck`: `acceptsSigner(installed, downloaded, downloadedHistory)`: true when the sets match as now, or
  when there is exactly one installed signer, exactly one downloaded signer, and the installed one appears in the
  downloaded APK's certificate history. Anything else is false.
- `Installer`: on Android 9+, read `signingInfo.signingCertificateHistory` when `hasMultipleSigners()` is false.
  Android's installer still makes the final check.
- Tests: `UpdateCheckTest` rows for same key, rotated, unrelated key, history without the installed key, multiple
  signers, empty lists.
- Device test with **throwaway keys only** (never the real ones): two `keytool` keystores, `apksigner rotate`, sign
  a higher version with `--next-signer` and `--lineage`, `--rotation-min-sdk-version 28`, install over the first.
  Also check whether `getPackageArchiveInfo` fills the history for a file on disk: unknown. Without a phone, mark
  both unverified in the PR.

**Not in this plan** (decide later): creating the lineage, changing `release.yml`, where the new key lives. The
recommendation is to sign releases on the maintainer's computer rather than add that key to this public repository's
secrets. Whether Google's developer verification treats a rotated app as registered to the new key is **unknown** and
must be checked before switching. Never ask for a key or password in a chat.

---

## At release time (only when asked)

1. `main` green; both pull requests merged or explicitly left out.
2. Server first: tag the next minor `server-v`, update `server/README.md`, deploy (private runbook).
3. App: `versionCode` 63, `versionName` 3.3.0-accountable, changelog, `STATE.md`, `docs/HANDOFF.md`,
   `docs/releases/3.3.0.md`.
4. `docs/models.md` names the release the new log fields ship in: make it match.
5. Confirm the signer against `STATE.md`.

## Phone checklist (the maintainer's, after the release)

| What | How | Expect |
|---|---|---|
| Update retry | Start the update, dismiss the system prompt | It can be started again |
| Filter restart | With the filter on, from a computer: `adb shell am crash app.focusfence.accountable` | Filter back within a minute or at the next background check. Android may restart it by itself, so read the export for `still_off` / counters before crediting the new code |
| Another VPN | Connect a different VPN app | Ours does **not** take it back; notification now, partner reminder after 15 min |
| Force stop | Settings → Force stop | Nothing in the app can restart it (Android blocks stopped apps); the partner gets the silence warning |
| Data Saver | Turn it on, app not unrestricted | Home shows the row; "Allow" opens the right page |
| DNS, screen checks, layout | Open each screen | Choices persist; guards still ask |
| Report page | Open a partner report in the app, save alert settings | Still in app styling afterwards |
| Screen checks from 3.2.1 | Normal use | Export shows `why=recheck` then `repeat` or nothing; `body_square_runs` |

## Open decisions

Defaults are chosen so the build doesn't stop; the maintainer can change any of them.

| Decision | Default |
|---|---|
| DNS choices | Automatic, Cloudflare for Families, Quad9 |
| Reminder timing | First after 15 min off, then every 4 h |
| Disconnected on purpose (revoked) | Stays off; partner is reminded |
| Reports listed on the front page of a browser that joined them | Yes, with "Forget" (anyone using that browser could already open the saved link) |
| Signing key switch | Item 7 only |
