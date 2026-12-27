# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

> **Start with [`STATE.md`](STATE.md)** (where things stand) and [`AGENTS.md`](AGENTS.md) (how to
> work here — rules for any AI agent). This file is the architecture reference.
>
> It describes the codebase as it exists (architecture, invariants, commands) and deliberately holds
> no plans or opinions about direction. Those live in [`docs/`](docs/) and `DECISIONS.md`.

## Project

Focus Fence — an Android app (Kotlin, views + ViewBinding, no DI/Compose) that blocks distracting
websites via a DNS-only `VpnService` and keeps a local activity/diagnostics log. The filter works alone:
no account, no server. Allowed DNS is relayed to the network's own resolver (DoH to public resolvers as
fallback). Optional accountability layers sync to a self-hostable Kotlin/Ktor server in `server/`, which
stores partner reports sealed on the phone (D-023); logs otherwise leave the phone only via user-initiated
export. `applicationId com.flyboybyte.focusfence` (D-048; 3.8.0 and earlier were `app.focusfence.accountable`), namespace still `app.focusfence`. `minSdk 26`, `compileSdk 36`, `targetSdk 35`, JDK 17.

## Commands

```sh
./gradlew assembleDebug                 # APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest             # all JVM unit tests
./gradlew testDebugUnitTest --tests 'app.focusfence.dns.BlocklistTest'          # one class
./gradlew testDebugUnitTest --tests 'app.focusfence.dns.BlocklistTest.matches*' # one method
./gradlew lint                          # Android lint
tools/check.sh                          # docs check, app tests/build/lint, server tests: before pushing to main
```

CI (`.github/workflows/android.yml`) runs `testDebugUnitTest` then `assembleDebug` on pushes to `main` and on pull requests,
and uploads the APK as artifact `focus-fence-debug-apk`. `.github/workflows/release.yml` builds a
signed release APK on any `v*` tag and publishes a GitHub Release (see `AGENTS.md` → Releases). Instrumented tests (`app/src/androidTest/`: filter restart and
stop, share states) run in CI's `android-integration` emulator job; everything else is the JVM suite in `app/src/test/`.

## Architecture

Three enforcement layers, each covering what the others cannot:

1. **DNS filter** (`vpn/DnsVpnService.kt`) — the main path. The tunnel advertises virtual DNS
   servers (`10.111.222.3`, `fd66:f0cf:0:1::53`) and routes *only those two addresses*, so normal
   traffic never enters the app. That is the entire reason battery/throughput cost is negligible;
   any change that widens the routes breaks the core premise. Blocked queries get a locally
   synthesized cacheable `0.0.0.0`/`::` (NODATA for other types; `Dns.buildBlockedResponse`,
   TTL 1h for guards, 60s for rules and block lists); everything else is relayed upstream (`forward`) in the order `Upstreams.order` gives for the
   owner's choice (Settings → DNS server, `DnsUpstreamStore`; Automatic by default, or Cloudflare for Families / Quad9
   with Automatic behind it): in Automatic, first the
   real network's own DNS servers over UDP on a socket bound to that network (`udpQuery`,
   `refreshUnderlying`), then DoH (RFC 8484, `dohQuery`) to `https://1.1.1.1` / `https://8.8.8.8` via
   `Network.openConnection`, tracking a `preferredUpstream`. Public resolvers alone failed on the
   user's network (~75% plain-UDP failures, then a DoH-only relay with no working DNS). Never
   `disconnect()` a DoH connection — on Android that kills keep-alive. Android's "Block connections
   without VPN" (lockdown) is incompatible with DNS-only routes (it drops all non-tunnel traffic);
   `VpnHealth` flags it as `lockdown`.
   A filter the owner left on that isn't running is started again by `vpn/VpnKeeper` (rules in `dns/VpnRevive`),
   the last step of `Monitor`'s integrity check; never one disconnected on purpose (`VpnWanted.revoked`) or while
   another VPN is up. Partners hear "stopped" first and, after 15 min and every 4 h, "still off".
2. **Accessibility service** (`accessibility/UrlFilterService.kt`) — enforces per-path "section"
   rules (allow `facebook.com/marketplace`, block the rest) by reading browser address bars and
   pressing Back, and bounces blocked apps to the home screen. DNS sees hostnames only and TLS
   hides paths, so section rules *must* leave the domain resolvable — hence
   `ruleBlocks()` returns false for `hasPathExceptions` rules.
3. **DoH guards** (`Blocklist.DOH_BYPASS_GUARDS`) — blocks browser DoH bootstrap hosts and
   answers the `use-application-dns.net` canary so browsers can't bypass the filter.

### Purity boundary

Everything in `dns/` is deliberately free of Android types (`Blocklist`/`BlockRule`, `Dns`,
`Packets`, `UrlFilter`, `UsageTracker`, `StrictLock`, `StatsCodec`, `HostsParser`, `ShotContext`, and the
logging core `LogJson`, `LogEvents`, `Battery`, `AppTimeline`, `LogSummary`, and `Categories`, `Pin`, `Ecies`, `CapturePolicy`, `Classification`, `GuardPolicy`, `VpnHealth`, `BlockTriage`, `UpdateCheck`, `AppTime`, `AlertKind`,
`CaptureStatus`, `BlankShot`, `BypassApps`, `BlockHistory`, `InviteLink`, `AutoShare`, `GapAccount`, `BodyCheck`, `RiskTerms`, `ImageRegions`, `SecretFields`, `Faults`, `RestartGrace`, `VpnRevive`, `FeedCursor`, `AlertGroup`, `SiteTier`, `AlertBatch`, `Goals`, `ReaderExit`, `SyncSteps`, `ShareSeal`, `ShareState`, `RelayAge`, `VerifierInput`, `HomeStatus`, `Incident`, `RelayPool`, `Replies`, `Connections`, `SealPins`, `PhoneMove`, `UserSwitch`, `A11yGrace`) so it can be
unit-tested on the JVM. Keep new decision logic there and let the service/UI supply clocks,
timestamps and context. `data/` holds the Android-side SharedPreferences wrappers.

### Rules and persistence

A `BlockRule` is exactly one of four modes, serialized to a single prefs string via
`encode()`/`decode()`: always-block (`domain`), daily window (`domain|start|end`, may wrap
midnight), daily budget (`domain|b|minutes`), section allowlist (`domain|p|/a,/b`). Rules live in
a `StringSet` under `focusfence`/`block_rules`. Both the VPN service and the accessibility service
hold `@Volatile` snapshots refreshed by a `SharedPreferences.OnSharedPreferenceChangeListener` —
**that listener is the only propagation mechanism**, so any new store key the runtime depends on
must be written to the `focusfence` prefs file and handled in those listeners (`CategoryStore`
deliberately writes `KEY_VERSION` last as its reload signal). Stats live in a separate
`focusfence_stats` file so their high write volume doesn't churn the rules listeners.

### Time budgets

`UsageTracker` infers usage from DNS activity: consecutive lookups within
`DEFAULT_SESSION_GAP_MILLIS` (3 min) count the gap as usage. Two guards matter and both have
tests — accrual only happens while `PowerManager.isInteractive` (screen on), and only for
"front door" hostnames (`Blocklist.isFrontDoor`: bare, `www.`, `m.`, …), so SDK subdomains like
`graph.facebook.com` from unrelated apps neither drain the budget nor break when it runs out.
Usage is written through to `UsageStore` throttled (15s), and saving a budget rule resets the
day's count.

### Strict mode

`StrictLock` is a pure state machine (Off / Locked / Pending / Unlocked): loosening anything
requires requesting an unlock, waiting 10, 15 or 20 min (the owner's choice, `dns/StrictWait`: longer applies now, shorter only after the current wait and partners are told), then acting within a 15 min window (notification when it opens). Adding blocks is
always allowed. Enforcement is spread across call sites — `DnsVpnService.onStartCommand` refuses
`ACTION_STOP` while locked (a restart, which applies new app exclusions, is allowed), and UI paths check `StrictStore.isLocked` and route through
`UiUtil.showStrictLockedDialog`. New destructive UI actions must add their own check.
Loosening actions go through `UiUtil.guard(context, GuardPolicy.Action.X)`,
which applies the per-action friction level (None / Delay / Own PIN / Partner PIN,
`docs/specs/friction-tiers.md`) on top of the strict lock.

### Logging (activity + diag)

`data/EventLog` is a process singleton writing JSON lines to `files/logs/` in two channels:
**activity** (detection record + integrity trail: `dns`, `url`, `app`, `screen`, `enforce`,
`svc`, `integ`) and **diag** (`bat`, `perf`, `thr`, `net`, `err`, `crash`, `exit`). The schema lives only in `dns/LogEvents`,
documented in `docs/specs/event-log.md`; change both together. Rules that matter:

- The format is **locked**: add records, fields and counters, never rename or remove them (`LogSchemaTest`, rules in
  the spec). Crashes are written by `monitor/ProcessFaults` as the process dies, and Android's reason for earlier
  stops is read at the next start; `Monitor` logs network switches. `dns/Faults` keeps messages, paths and keys out.
- Never write to disk from the DNS reader thread: `EventLog` buffers and flushes on its own
  thread. Lifecycle/integrity records pass `urgent = true` so they hit disk immediately.
- A protection gap must never be silent: a new protection component needs a key in
  `Monitor.integrityState` and its own `svc` lifecycle records.
- `monitor/Monitor` samples battery only from system broadcasts (battery changed, screen
  on/off), never a timer, and closes a `PerfWindow` on each sample. Services count into
  `Monitor.perf`; a new sensor should add counters for its volume and miss rate.
- Recording settings (`LogSettings`) live in the `focusfence` prefs file and are handled in the
  services' prefs listeners, like rules. Turning recording off is a loosening
  action and checks strict mode. Clearing logs doesn't wait (2026-12-13): `SyncWorker.sendBeforeClear` sends partners
  the alerts and summary so far and closes that summary, then the clear is an alert at once.
- `UsageCollector` *pulls* UsageStats (no wakeups) and turns it into a fg/bg timeline via the
  pure `AppTimeline`.

### Network contacts

With no partner server and every switch left alone the app opens no connection of its own: the adult and bypass lists are
built in (`assets/lists/`, `dns/ListSource`), and list downloads (`data/ListDownloads`; ads are one of those lists, D-051) and update checks are
off until the owner turns them on. `docs/network.md` names every host the code can contact and `NetworkContactsTest` fails
if the code gains one it doesn't. A new connection needs a row there, a `dns/Connections.Kind` (Settings → Connections draws them), a `data/ConnectionLog.mark`
where it opens (tested) and an off-by-default switch. The report's WebView has Safe Browsing and usage statistics off.

### Audit pages

`docs/audit.md` maps every permission and promise to its code and test; `docs/threat-model.md` says who can read, change or
fake what. A new permission, exported component or VPN route fails `AuditPageTest`/`PermissionsPageTest` until it's there.

### Battery-sensitive code

Several non-obvious details exist purely for battery/CPU and should not be "cleaned up" without
understanding them: `setBlocking(true)` on the tunnel builder (a non-blocking fd turns the reader
into a busy spin); the accessibility service narrowing `serviceInfo.packageNames`/`eventTypes` to
only the packages it acts on, requesting the high-volume content-changed events only while
section rules exist (URL recording, text capture and screenshots run on a foreground tick
instead — content events cost ~75% of screen-on CPU in the 2026-11-19 export); batched stats flushes; and split block TTLs (guards cached 1h, rules and lists 60s).

### Block notices and triage (D-024)

`dns/BlockTriage` decides who hears about a block. Ads, trackers, guards and deeper hosts stay silent. A user rule, or the
front door of an adult/gambling/scam list site, is a notification or nothing (`BlockScreen.Style` NOTIFY/OFF; the
full-screen page is gone, D-034), after the accessibility service confirms the browser's address bar shows that site. Three confirmed
high-risk notices in one category within 10 minutes write an urgent `svc block repeated` record, which partners get by
category, never by site name. Without the accessibility service partners are never told (prefetch would cause false
alerts). `dns/BlockHistory` builds the owner's Block history page (sites vs trackers) from the activity log.

### Partners and groups (D-042, plans 13 and 14)

One kind of partner: a person with devices (their app, or a browser), each with its own P-256 key. Every phone on a
server is enrolled (`sync/Accountability.ensureEnrolled`, a `DeviceKey`) with the server's enrollment code, a partner
token (`X-FF-Partner`: a phone that joined a report) or a group code (`X-FF-Group`). Invites are an 8-character code,
its QR code (`/c/CODE`) or an emailed link (`/j/SECRET`); whoever uses one first joins (`/v1/join`, unsigned). The
owner's phone hears of new partner devices in the heartbeat's `seal` list and seals its report key to each one
(`dns/Ecies`, `INFO_KEY`; `SyncWorker.sealKeys` → `/v1/seal`), so the server relays only ciphertext. On the partner's
side `sync/PartnerKey` (software key wrapped by a keystore AES key) opens it, `SyncStore.Seen` holds each report, and
`PartnerReportActivity` opens the server's report page in a WebView with the key in the fragment. Groups (`GroupActivity`,
`GroupUi`; server `Groups.kt`) are partner pairs made both ways, marked with the group (`Partner.groupIds`); the
heartbeat's `groupPairs` tells a member which reports to send a device key for (`/v1/groups/key`). Removing or leaving
makes the owner's phone start a new report key (`rotateKey`). `dns/SealPins` remembers each partner device's key and refuses a
different one for a known id. A phone the operator deletes ends its group pairs in `Store.dropOrphanPairs` (also at start). `dns/InviteLink` parses codes, links and the admin
page's Server message.

### Alert delivery and the report page (3.6.0)

`SyncWorker.serverAlerts` stores each `AlertBatch` before sending it to `/v1/alert-batches`, signed with its log
cursor; the server (`Alerts.receiveBatch`) records feed lines, cursor and staged mail in one device write, so a retry
adds nothing. The cursor must only rise: `EventLog.init` takes the larger of the saved counter and the log's last
line. A 404 from a level 2 server falls back to `/v1/alerts`. Queued mail is rechecked at send time (recipient,
level, quiet hours). `static/report-coverage.js` decides what the report may claim ("silent", "incomplete");
`static/report-reader.js` tries every key the browser holds. Since plan 22 the page is one headline, a 7-day
strip (each day all clear, needs a look, protection off or no data) and what happened; `static/report-model.js` holds
those rules (node tests in `server/src/test/js/`) and `report.js` draws them.

### Screenshot flagging (D-025, D-037, D-038)

`monitor/ScreenCapture` scores each capture with the GantMan MobileNet (`TfliteClassifier`). A risky one (the first
model's bar, or at least `BodyCheck.CHECK_FROM`, 0.30) gets a second look from NudeNet's body-part detector
(`monitor/NudeDetector`, `assets/classifier/nudenet_320n_f16.tflite`): a partner flag needs an exposed body part
(`dns/BodyCheck.confirm`), because the first model calls faces and skin "porn". Covered intimate parts (lingerie,
swimwear) make it "suggestive" instead (a `svc monitor suggestive` report line). Nudity at `FlagPolicy.SURE` (0.60) flags
at once; weaker nudity, and suggestive on a picture judged ≥ `SUGGESTIVE_FLAG` (0.50), are held (`RECHECK`) and the app is
captured again after `RECHECK_MS` (4 s, models always run): a finding there too is a flag (`repeat`). Explicit words just
before flag at once (D-044 as amended). `FlagPolicy.decide` is the whole rule, and `partnerLabel` names the flag by what the body
check found. If NudeNet can't run, the older `dns/FlagPolicy` rules decide. A flag queues the 48 px thumbnail (unblurred since plan 20) for partners after a 10 min note window
(`ShareQueue.enqueue(auto = true)`, `monitor/AutoShareNotice`). Which models ship and how candidates are judged: `docs/models.md` (D-045). NudeNet is AGPL-3.0, which is why the project is
AGPL-3.0 (D-038); `tools/convert_nudenet_model.py` rebuilds the model.

Each picture on screen is also checked on its own (plan 17): `ScreenCapture.pictureBoxes` reads image and video views'
bounds from the accessibility tree just before the shot, `dns/ImageRegions.pick` keeps up to 3 (or 3 squares when there
are none and the whole screen scored ≥ 0.10), and the best crop result counts, because a small picture shrunk with the
whole screen to 224/320 px is invisible to both models. For the same reason a risky screen whose whole-screen body check
found no nudity is body-checked again as three squares (`ImageRegions.bodySquares`): a photo filling the screen is never a
region, and at whole-screen scale its body parts are a few pixels. For 3 minutes after alert-level words in an app (`FlagPolicy.inContext`), its
pictures face lower bars: body check from 0.25, a flag at 0.35 or when suggestive.
Weak findings need more where nudity is moderated (plan 20, `dns/SiteTier`): the YouTube app and youtube.com (bar 0.50), Instagram, Facebook and TikTok (0.40), and games (only `SURE`); a browser is judged by the site in its address bar, read at most 3 minutes before the shot and since it came to the front, else today's rules. Below the bar a finding is neither held nor repeated, and suggestive doesn't flag there; words in context still lower the bar. Elsewhere nudity (`BodyCheck.CONFIRM` 0.30) is a flag. There is no sensitivity setting any more (D-044); `dns/Sensitivity`
stays for older apps' records. The owner's review list (`dns/ReviewPolicy`) holds flags and body-check matches, and says
which were queued for partners; a card that didn't flag has no label and says so, a flag is titled with what partners were told.

Frequency levels (`CapturePolicy.Level`, owner's ranges 2026-12-13): Low 2-6 min, Standard 45-50 s, High 30-35 s, VPN
protect 30-35 s and 15-20 s while the website filter is off (`ScreenCapture.schedule` re-checks every 10 s, so it applies
at once). Floor 5 s. The timed gap is 5 s shorter in browsers, video, photo and social apps and 5 s longer in games (`CapturePolicy.groupOffsetMs`); timed
checks pause while a screensaver shows (`Monitor.dreaming`), and picture boxes are scaled when the screenshot's size differs from the screen's.

Since plan 21 (`dns/Incident.level`) these go to quiet review (a report line and a review card, no alert or picture): a
`repeat` (weak, seen twice), a words-only picture with no body finding (the words alerted already), the first model's
own rules when NudeNet can't run, and any finding the second model (`monitor/Verifier`, Marqo, run on candidates only)
scores under `Incident.VERIFY` (0.80). A flag on the same scene already told (close picture, within 10 min, at most
30 min) sends nothing new. The face boost is off (`FEMALE_BOOST` 0).

A picture that is one flat colour where the screen reader sees words (`dns/BlankShot`: the app blocks screenshots, as
private browser tabs do) is not scored or counted; the second in a row is a sentence on Checks and, in a browser, a
partner alert (`svc monitor blind_browser`; elsewhere a `blind` report line). Words are then read every few seconds.
Opening an app that gets around the DNS filter (`dns/BypassApps`: Tor, Orbot and the like) is a partner alert; nothing
is blocked (the maintainer's choice, 2026-12-07).

### Screen text (plan 17)

`monitor/TextCapture` reads watched apps' text and content descriptions every 30 s from the foreground tick. `dns/RiskTerms`
is a word index: words are normalized (NFKC, accents, invisible characters), disguises undone per word (look-alike
digits, `*` for a vowel, plurals, spaced letters) and every 1-3 word run is one hash lookup, so lists can grow cheaply.
A strong hit (`RiskTerms.alertable`: a strong word or two weak ones, and not a page about quitting, `aboutQuitting`; in AI chat apps, `RiskTerms.AI_CHAT_APPS`, one such word anywhere on screen is enough)
writes an urgent `svc monitor text` record whose detail is **the app only**: alert text is server-readable, so the words
stay in the sealed report. Adult words or a risky screenshot make the app *hot* (`TextCapture.markHot`, 2 min): text
every 5 s and deeper, screenshots every 10 s (`ScreenCapture.hotCap`). Tuned on a real export replayed locally; never
commit export content. `UrlFilterService.watchingAnything` re-checks the front app every 15 s while it's one we don't
read, because Android doesn't always send a window event when the app underneath comes back.

On the partner's phone, important alerts about one person share a notification and the kinds that come in runs buzz at
most once an hour (`dns/AlertGroup`, `Digest.arrivesInRuns`, plan 12 §8). The server's front page (`Web.homePage`; it also lists, from the browser's own storage, the reports that browser joined) only
takes an invite code and explains; it has no sign-in.

### Goals (plan 23)

The owner's own goals: their text and how many days a week, marked by hand green, red or blank for today and the 6 days before (plan 25; a daily goal's day left unmarked for more than two days counts as red, `Goals.mark`, and can still be turned green; a blank day neither counts nor breaks a streak; `dns/Goals`, pure;
`data/GoalStore`, its own prefs file; `GoalsActivity`, and a card on Home). The text leaves the phone only in the sealed
report's `goals` field (`SyncWorker.serverReport`); `svc goal` records carry no text, and removing, easing or rewording
a goal is an immediate partner alert with no wait (2026-12-13; `EASE_GOAL` stays only so older asks still read). The report page draws them (`report-model.js` `goals`).
A streak milestone (`Goals.milestone`, once per run via `Goals.runStart`) is a partner alert without the text.

### Looks, setup, Blocking tab, names (plan 25)

`ui/AppTheme` + `ThemeStore` choose wallpaper colours or a fixed theme (Nord, AMOLED, Paper; palettes in `colors_fixed.xml`, contrast tested;
applied in `FocusFenceApp.onActivityPreCreated`). `dns/SetupStatus` + `ui/SetupRows` are the one list first run ends
with and the Guide shows: "Protected" once the filter works, what needs fixing, then optional extras in a neutral colour.
"Check it works" (`dns/FilterCheck`, `ui/FilterCheckUi`; also on Home) looks up a random name under `filter-check.invalid`,
which only the filter answers. Every permission prompt says what it's for, what's kept and how to turn it off (`UiUtil.explain`). `dns/BlockingSummary` feeds the Blocking tab's first screen. Uninstall protection is turned off in
Android's settings, never in the app. `/v1/name` and `/v1/groups/rename` (server 2.8.0) rename a phone's owner and a group.

### Health, themes, widget, gallery (2026-12-10)

`dns/HomeStatus.overall` is the one answer to "is everything working" (`ui/Health` reads the live state): Home's big
card and the widget (`ui/StatusWidget`, status and a goal count only) both use it, so broken screen checks are never
shown as protected. Themes may change corner and gap tokens (`ffTileOuter/Inner/Gap`, `ffHeroCorner`; every theme sets
all four). Debug builds have a component gallery (`app/src/debug/.../gallery`); `GalleryScreenshotTest` compares it per
fixed theme (`./gradlew testDebugUnitTest -Proborazzi.record` after an intended change, then look at the pictures).

### Partner screen, app week (2026-12-13)

A phone that only follows others' reports (`dns/PartnerView.show`: no device of its own, filter off, not "full app") opens
on `ui/PartnerHomeFragment` instead of the tabs (redrawn 2026-12-15, plan 29 A): one big card for whoever comes first
(`PartnerView.sorted`), then a row each with 7 day marks; with one person, or from a row (`PartnerPersonActivity`), that
person's page: what happened, goals, fixed replies. `ui/PartnerBoard` draws it from plain data (the gallery test shows every
state), `ui/PartnerWords` words it: always what, where, when and how often. `dns/PartnerView.person` never calls someone
fine on old news: that needs a read within the hour and their phone checking in (`online`/`lastSeenMs` in `SyncStore.Seen`),
and a day this phone can't know is blank. `dns/AlertKind` reads an alert line as the report page does
(`alert-kinds.json` runs through both: change them together). Goals come from `sync/PartnerReads`, which opens the sealed
report; the server counts that as a look, so it runs only on a person's own page. + is `PartnerJoinActivity` (`ui/JoinForm`,
also for invite links on a phone that isn't protected); the settings icon holds how often you're told, a test alert and
"Protect this phone too" (`MainActivity.KEY_FULL_APP`, then first run).
First run's "I'm here to support someone" sets `KEY_SUPPORT_ONLY`. Anyone protecting their own phone sees it only by
turning it on (Settings → Simple partner screen, `KEY_PARTNER_SCREEN`); its filter and checks keep running and a "This
phone" tile shows their state.
New one-to-one partners start on `daily` (server `/v1/join`). The sealed report carries `new_apps` and `app_names`
(`dns/AppWeek`, `monitor/AppInstalls`: launchable, non-system apps first installed in 7 days); the report page's Apps
card and the Blocking tab show today against the usual day and installs this week.

### Words only (plan 24)

First run offers screenshots and words, words only, or neither; the sealed report's `checks` field ("filter,shots,words")
lets the report say which (`report-model.js` `checks`). Android backup and device transfer are off
(`data_extraction_rules.xml`): logs, goals, reply notes and the report key stay on the phone. Script errors on the
report page go to `POST /p/{token}/oops` (kind and place only, journal only).

### Replies (plan 22 step 3)

A partner answers from the report page (an alert line, a goal's Cheer, or "Say something"): one of `dns/Replies.Kind` plus
an optional note, sealed in their browser with the report key and the `ff-reply|<deviceId>` label
(`ReportSeal.sealReply`), so the server words the owner's notice ("Sam: Proud of you") but can't read the note. The
server keeps it as an owner notice of kind `reply` (`POST /p/{token}/replies`, 30 a day per partner) and sends it only to
apps whose heartbeat says `replies`; `SyncWorker.partnerReply` opens the note with the current or previous report key,
stores it in `data/ReplyStore` (never the log) and notifies. Partners → From your partners lists them; a goal's card
shows its latest cheer.

### Pause blocking (plan 30, D-055)

`dns/Pause` (pure) and `data/PauseStore` (state in the `focusfence` prefs, `KEY_REV` last as the filter's reload signal; the end is on the boot clock). `DnsVpnService.handlePacket` lets a blocked lookup through while paused (`Pause.opens`: not the DoH guards) and logs it `paused: true`; `UrlFilterService` skips section and app rules; a risky front door goes to `BlockedNotice.onPausedOpen` for address-bar confirmation. Start and end restart the tunnel. Home's `pauseButton` ticks with the page, which also ends a pause that ran out; the filter's notification counts down with End now (`ACTION_END_PAUSE`) and Block history marks sites opened during a pause (`BlockHistory.entries(includePaused)`). Rule and app unblock removals are report lines (`svc block rule_removed`, D-057).

### Another Android user (plan 33)

The filter and screen checks don't cover a second user or Guest. `monitor/UserSwitchWatch` (registered per process, not with
`Monitor`'s receiver) hears Android's `ACTION_USER_BACKGROUND`/`FOREGROUND`, and at process start asks `isUserForeground`
(Android 12+) in case it missed one; before that, one of our screens showing means "back". `dns/UserSwitch` turns it into
`svc user switched_away` (a partner alert at once) and `switched_back` (a report line with the minutes). It can't block a
switch or say who took over; work profiles and private spaces aren't switches and aren't reported. The receiver holds the
process (`goAsync`) and pushes the alert itself (`SyncWorker.pushAlertsNow`), and `a11y_bound` is not reported while away.

Android unbinds the accessibility service whenever the screen goes off (seen on Android 17), so `dns/A11yGrace` reports
`a11y_bound` false only after 60 s unbound with the screen on.

### A new phone (plan 28, D-054)

The server keeps the phone's id and changes its public key (`Store.replaceKey`, one write), so partners, groups and reports
stay; `Moves.kt` holds the short-lived move in `moves.json`. Proof is the old phone's signature, or a number sealed to a
partner device that already had the report key (`dns/PhoneMove`, shared: what is signed, the 4 digits, partner wording).
`sync/PhoneMover` is the phone's side for the old phone, the new one and an approving partner; `PhoneMoveActivity` its
screens. `SyncWorker` finishes a move whose screen was closed (`poll`) and adds this phone to the reports the old one followed
(`follow`, kept until each succeeds). Moving away is behind `LEAVE_SERVER`. Rules, lists, goals and logs don't move.

### Protocol versions (D-041)

`dns/Protocol` (compiled by app and server) holds `LEVEL` (3) and `WINDOW` (2). The app sends `X-FF-Protocol` on every
request (`sync/Api`) and records its own server's `X-FF-Server-Protocol`/`X-FF-Server-Oldest`
(`SyncStore.protocolStatus`); Partners says which side to update when out of range. Server compat suites live in
`server/src/test/.../compat/`; see AGENTS.md → Releases.

### Self-update (D-029, D-031)

Automatic checks are off until turned on (`Updates.isEnabled`; installs that used to check are asked once, `update/UpdateAsk`; the banner's Ignore slows checks after 3 versions and turns them off at the 4th, `UpdateCheck.slowed`/`turnsOff`). When on, `update/Updates` checks `releases/latest` every time the app comes to the foreground (`FocusFenceApp` counts started activities; the VPN keeps the process alive, so neither process start nor `MainActivity.onCreate` means "opened") and otherwise at most every 20 minutes (Home, screen on, WorkManager backstop), remembers a newer offer for Home's banner and posts
one notification per version. Since 2.24 the update happens in Home's banner (size, progress, errors, retry); the
notification and Settings → Check now open Home. `update/Installer` (shared with the fallback `update/UpdateActivity`)
downloads only on tap, checks source URL, package, version code and signing certificate, then hands the APK to
`PackageInstaller`. Release notes come from the release body's
`## What's new` section (written by `release.yml`), cleaned by `UpdateCheck.userNotes`. The repo slug is
`UpdateCheck.REPO`: a fork that publishes its own releases changes that one line.

### UI (D-032)

`MainActivity` is a bottom-nav host with five labelled tabs. It swaps `ui/HomeFragment`,
`BlocklistFragment` (Blocking, with a Categories card), `AccountabilityFragment` (Partners), `MonitoringFragment` (shown
as "Screen checks" / tab "Checks") and `SettingsFragment`. `AccountabilityActivity`/`MonitoringActivity` are thin hosts for their fragments so
notifications and links still open them alone. `UninstallProtectionActivity` turns device admin on and off,
`CategoriesActivity` is "Block lists": the core lists (`Bundle.core`: adult and bypass, Report or Block only, never Off)
under "Accountability · always on", then "Extra blocking" (Off/Report/Block, the base list's strength row), Always
allow; `data/ListRefresh` refreshes lists weekly on Wi-Fi), `StatsActivity` is "This week", `DomainDetailActivity` the per-domain rule editor, `DiagnosticsActivity` the logs,
`SetupActivity` the one Guide (`HelpActivity` forwards to it), `update/WhatsNewActivity` the release notes. Shared
dialogs, permission prompts and app pickers live in `UiUtil`. The VPN service signals the UI with the
`ACTION_STATE_CHANGED` package-scoped broadcast plus a 1s ticker for counters/countdowns.

Visual rules: colour only for state, taken from the theme through `ui/StatusColors` (primary, tertiary, error; never fixed colours);
plain lists with dividers rather than nested cards; each screen ordered by rank (D-032).

## Conventions

- User input is normalized through `Blocklist.normalize` (domains) and `Blocklist.normalizePath`
  (paths) — never trust raw input at a store or matcher boundary.
- All user-visible strings go in `res/values/strings.xml`; Material 3 theming with dynamic color.
- Comments in this codebase explain *why* a non-obvious constraint exists (battery, Android API
  quirks, bypass vectors). Match that when touching those areas.
- The README's "Limitations" section documents deliberate non-goals (no TCP DNS relay, DNS-level
  blocking only, budgets are estimates) — check it before "fixing" one.
