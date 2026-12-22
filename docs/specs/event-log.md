# Event log specification (schema v1)

**Status: implemented, format locked since 2026-11-27** (see [Locked format](#locked-format)). Code: `dns/LogEvents.kt` (schema), `dns/LogJson.kt`
(codec), `data/EventLog.kt` (storage), `monitor/Monitor.kt` (battery, perf, integrity),
`monitor/UsageCollector.kt` (app timeline). Off-device reader: `tools/analyze_logs.py`.

## Locked format

Exports from different app versions are read by the same tools, so the format only grows:

1. Never rename, remove or change the meaning of a record type, field, `svc` state, `integ` key or `perf` counter.
   `LogSchemaTest` fails if a record's fields change.
2. A new feature adds to it: a counter for its volume and its misses, an `err` for each way it can fail, an `svc` or
   `integ` record if it protects something. Add them here in the same PR.
3. Nothing secret or on-screen goes into diag: no exception messages from crashes, no addresses of server requests,
   no tokens (`Faults.scrub` cleans every `err` detail).
4. A change that breaks rule 1 needs a reason written here and a `SCHEMA_VERSION` bump.

## Reading an export for a bug

`python3 -I tools/analyze_logs.py <export.zip>`. The header is the phone's state at export time; **app & connection
problems** comes next, on the phone's own summary too.

| Symptom | Look at |
|---|---|
| App closed, filter stopped by itself | `crash`, `exit` (`reason`), `svc app process_start`, `integ vpn` |
| Sites don't load or load slowly | `svc vpn health`, `net` with `ev`, `fwd_err_*`, `fwd_fail`, latency `p95` |
| Partner got nothing, or reports are old | `sync_last_ok` / `sync_last_error` in the header, `err sync`, `http_fail_*`, `svc notify channels`, `feed_*` |
| Update didn't arrive or install | `err update`, `svc update failed` |
| Partner's report page is blank | `err report` |
| A screen check missed or didn't run | `integ capture_*`, `a11y_bound`, `shot_fail_c*`, `clf_load_fail`, `text_*` counters |
| Battery | `bat`, `thr`, `*_cpu_us` |

## Purpose and channels

There are two logs, because they answer different questions for different readers:

| Channel | Question | Reader | File |
|---|---|---|---|
| **activity** | What happened on this phone, and was protection on? | The owner now; an accountability partner later (via sync). | `files/logs/activity.jsonl` |
| **diag** | How well is the app itself working, and what does it cost? | Whoever is building/tuning it. Never needed by a partner. | `files/logs/diag.jsonl` |

Everything is app-private storage. Nothing leaves the phone except through a user-initiated
export.

## Format

- JSON Lines: one flat JSON object per line (no nesting), UTF-8, `\n` terminated.
- Every line has `seq` (per-channel, strictly increasing, survives restarts and clears), `t`
  (epoch ms, wall clock) and `type`.
- Lines are in **write order**. `t` order is not guaranteed: UsageStats events are pulled after
  the fact and carry their own earlier timestamps. Sort by `t` for timelines, and use `seq` for
  completeness checks.
- Integers are JSON integers. Readers must ignore unknown fields and skip unparseable lines (a
  kill mid-write can tear the last line).

## Record types

### Activity channel

| `type` | Fields | Written when |
|---|---|---|
| `dns` | `host`, `qtype` (`A`, `AAAA`, `HTTPS`, … or number), `decision` (`allowed`/`blocked`), `reason` (`rule`/`ads`/`guard`, absent if nothing matched), `rule` + `mode` (`always`/`window`/`budget`/`section`) when a user rule covers the host **even if it didn't block** | Every blocked query; every allowed query while *Record allowed lookups* is on (default on) |
| `url` | `pkg` (browser), `host`, `path` (no query, no fragment), `cat`? (bundle categories the host matches) | A browser's address bar shows a different page, while *Record browser addresses* is on (default off) |
| `app` | `pkg`, `state` (`fg`/`bg`) | The foreground package changes (UsageStats; needs Usage access) |
| `screen` | `state` (`on`/`off`) | Screen interactivity changes (UsageStats) |
| `enforce` | `action` (`app_home`, `section_back`, `block_screen`, `block_notify`), `pkg`, `host`?, `path`? | The accessibility service enforced a rule (`block_screen` / `block_notify`: the browser in front showed a DNS-blocked site, so the full blocked screen opened or the notification was posted, per Settings → Filtering) |
| `text` | `pkg`, `text` (visible on-screen text, length-capped, passwords skipped), `hits`? (`host:cat,cat;…` — sites named on screen that match a bundle), `terms`? (`cat:word,word;…` — risky words, `RiskTerms`), `cat`? | Experimental text capture, watched apps only, while the capture indicator shows |
| `rev` | `shot_t`, `pkg`, `label`, `pct`, `verdict` (`ok` real hit / `wrong` not a problem) | The owner's answer on a review screenshot (Monitoring → Review); feeds threshold tuning, never changes partner reports |
| `shot` | `pkg`, `score`?, `label`?, `kept` (bool), `id`? (both described encrypted copies saved up to 3.1.8; since then `kept` is false and `id` absent), `model`?, `scores`? (every label, `label=0.000,…`), `flagged`?, `ms`? (inference), `trigger`? (`timer`/`event`/`text`: adult words were just read on that screen, plan 17; `recheck`: the second look at a held finding), `same`? (screen unchanged since the last scored capture; AI skipped, previous verdict reused), `regions`? (plan 17: pictures checked on their own, `n=2,src=pictures|tiles,best=porn:0.812@0,body=1`), `win`? (the front screen's class name, from the app's code), `audio`? (`call`/`media`), `why`? (the flag's route: `body`, `context`, `repeat` (found again on the second look), …; `recheck` means held for a second look, not flagged), `context`? (explicit words had just been read in the app), `parts`? (every body part scored ≥ 0.10), `found_in`? (`screen`/`part`: which input the body finding came from), `cap_t`? (3.3.0: the capture's own time, which a `rev` record's `shot_t` and a queued send carry; `t` is when the record was written), `held`? (a weak finding in this app was waiting for its second look; `why` then says whether this capture confirmed it), `parts_screen`? / `parts_pics`? / `parts_sq`? (each input's own body parts ≥ 0.10: the whole screen, the pictures checked on their own, the three screen squares; `parts` is their combination). Plan 20 (3.4.0): `site`? (the browser's address host the shot was judged by; only when browser addresses are recorded), `tier`? (`youtube`/`medium`/`standard`/`games`, `dns/SiteTier`), `tier_drop`? (true: the tier stopped a weak body finding from counting), `same_frame`? (on a capture while a finding was held: whether it showed the same picture as the held one), `src_risk`? / `src_body`? (plan 21: which input gave the headline risk score and the deciding body part: `whole`, `r0`-`r2` pictures, `s0`-`s2` screen squares), `ver`? / `ver_ms`? (plan 21: the second model's NSFW score on a candidate, the deciding input’s normalized NSFW probability and elapsed inference time; older builds record a raw score), `src_box`? (the part of the frame `src_body` looked at, `l,t,w,h/WxH`), `ver_outside`? (true: `ver` was taken on a screen that wasn't a candidate, a 2% sample, debug builds), `same_scene`? (a flag from a scene whose picture was already queued), `ver_whole`? (whole-screen probability for a crop finding), `ver_unavailable`? (a body finding could not be verified and went to quiet review). The fields from `win` on are only for working out what wrong flags have in common (`analyze_logs.py --shots`) | Experimental screenshot capture: one classified screenshot |
| `svc` | `comp`, `state`, `detail`? | Component lifecycle (table below) |
| `integ` | `key`, `value`, `was` (null = first observation) | An observed protection state changed (table below). Always flushed immediately. |

`svc` lifecycle states:

| `comp` | `state` values |
|---|---|
| `pause` | Plan 30: `started` (detail `min=10`), `ended` (detail `min=,flagged=,early=`, and `unconfirmed=` since 2026-12-21: risky front doors looked up that the address bar never showed), `opened` / `looked_up` (detail `cat=`; partner alerts, category only). DNS records let through during a pause carry `paused: true` with the reason that would have blocked them |
| `partner` | Owner side: `server_enrolled`, `invite_created` (detail: `code`/`email`), `partner_joined` (detail: name; their first device got the key), `device_added` (detail: `name: device`), `key_refused` (detail: name; the server offered another key for a device already known, so nothing was sealed), `partner_removed` (detail: name), `partner_left` / `device_removed` (detail: the server's plain-words notice), `key_rotated` (a new report key after someone left), `server_left`, `reply` (a partner's reply arrived; no detail: the line and the opened note are kept only in `ReplyStore`, never in the log), `moved_out` / `move_stopped` (detail: the new phone's model) and `move_approved` (detail: the server's notice) on the old phone and `moved_in` (detail: `filter=on|off,checks=on|off`; a partner alert) on the new one (plan 28), `server_forgot` (the server answered "unknown device"; the enrollment is dropped so the phone can reconnect). Partner side: `joined` / `left` (detail: owner's name), `report_ready` (this phone got the key). Once: `partners_reset` (plan 13 deleted the old partner data). Groups (plan 14): `group_created` / `group_joined` / `group_left` (detail: group name), `group_alerts` (detail: `group: level`), `group_pair` (detail: `name (group)`; this phone sent its key for a member's report), `group_member_joined` / `group_member_left` (detail: the server's notice); diag `group_pair_gone` when a member's report link is gone because someone left. `partner_joined` and `device_added` are partner alerts (housekeeping). `shot_manual_sent` and `shot_auto_sent` mean the server accepted the picture. Historical `shot_shared` records mean it was queued |
| `vpn` | `start` (detail: rule count, exclusions, ad list, always-on), `stop` (`user` or `restart`), `stop_refused` (strict), `revoked`, `destroyed`, `establish_failed`, `reader_exit` (the tunnel stopped being read on its own; detail `eof` or the exception; the filter is then restarted), `revive` (starting a filter that was left on and isn't running), `still_off` (detail `min=N`: wanted but off for 15 min, then every 4 h), `health` (detail: `ok`/`offline`/`degraded`/`upstream_down`/`silent`/`bypassed`/`lockdown`, `fail_pct`, `was`) |
| `a11y` | `connected` (detail: scope), `destroyed` |
| `app` | `process_start` (detail: boot count, version), `updated` (from/to) |
| `device` | `rebooted` |
| `user` | Plan 33: `switched_away` (Android put this user in the background for another user or Guest; no detail, Android doesn't say who; urgent partner alert), `switched_back` (detail: `min=N` away; report line only) |
| `log` | `setting` (a recording switch changed), `exported`, `cleared` |
| `strict` | `enabled`, `disabled`, `unlock_requested` (detail: wait minutes), `unlock_open` (the wait ended), `unlocked` (detail: `own_pin`/`partner_code`), `partner_override` / `own_pin_override` (detail: the guarded action), `relocked` (owner cancelled), plan 12 asks: `partner_asked` (detail: the action), `partner_approved` / `partner_denied` (detail: `action by=name`), `partner_approval_used` (detail: the action), and since 2026-12-21 `wait_longer` (detail `min=`; the owner chose a longer strict wait, 10, 15 or 20; report-only) and `wait_shorter` (detail `from=,to=`; a shorter wait starts after the current one; urgent). The server tells partners about asks and answers itself, so of those only `partner_approval_used` is a partner alert; of the rest, all but `relocked` are |
| `block` | `repeated` (detail: `cat=adult\|gambling\|scam,n=`): the address bar confirmed that many high-risk sites in 10 minutes (D-024 Partner tier). A partner alert, by category, never a site name. `partner_alerts_off` / `partner_alerts_on`: the owner switched that alert (Settings); also a partner alert. Since 2026-12-21 (D-057): `rule_removed` and `app_unblocked` (no detail, never a site or app name), report line only |
| `goal` | `added`, `raised` (report only); `removed`, `eased`, `reworded`, `streak` (partner alerts; `streak` detail `n=N,unit=day|week`, a milestone reached, once per run). Detail for `eased`/`raised`: `from=N,to=N` days a week. Never the goal's text: that travels only in the sealed report's `goals` field (plan 23) |
| `monitor` | `bypass_app` (detail: app label; an app that gets around the DNS filter, `dns/BypassApps`, was opened; at most hourly per app; urgent), `blind_browser` (detail: app label; as `blind`, in a browser; urgent), `blind` (detail: app label; two pictures in a row were blank where the screen reader saw words, because the app blocks screenshots; at most hourly per app, report-only; perf counter `shot_blank`), `verifier_unavailable` (detail: app label; a finding the second model couldn't score went to quiet review, at most hourly, report-only), `body_unavailable` (detail: app label; the body check couldn't run on a risky screen, at most hourly, report-only), `uncertain` (detail: app label; a weak match seen twice, report-only), `suggestive` (detail: app label; the body check matched covered parts, report-only), `text` (plan 17, detail: the app label, never the words, since alert text is readable by the server; clearly explicit words on screen, at most one per app per 10 min), `sensitivity` (detail `to=<level>,from=<level>`; flag sensitivity changed, urgent only when less strict; written by 3.1.6 to 3.1.8 only). `text` is an urgent partner alert |
| `update` | `available` (detail: version; once per version), `install_started` (owner tapped Download and install), `failed` (detail: reason). Never partner alerts; a finished update shows as `app updated` |

`integ` keys:

| key | values | Notes |
|---|---|---|
| `vpn` | `running`/`stopped` | Skipped during the first 20 s after a process start (services re-binding) |
| `vpn_always_on` | `on`/`lockdown`/`off`/`unknown` | Only while the VPN runs. `unknown` before Android 10 |
| `a11y_enabled` | `true`/`false` | The system setting |
| `a11y_bound` | `true`/`false` | Whether the service is actually connected. Enabled-but-unbound means the OEM killed it. Startup grace as for `vpn` |
| `usage_access` | `true`/`false` | |
| `data_saver` | `off`/`allowed`/`restricted`/`unknown` | Data Saver as it applies to the app. `restricted`: background mobile data is held back, so alerts can wait. Not a partner alert |
| `private_dns` | `off`/`opportunistic`/`hostname`/`default`/`unknown` | Private DNS routes lookups around the filter |
| `capture_screenshots`, `capture_text` | `true`/`false` | Experimental capture turned on/off (an accountability event) |
| `capture_verifier` | `ok`/`unavailable` | Whether the second model loads. Unavailable means no picture alerts. Written once it has been tried; a change is a partner alert |

`perf` counters added after 3.6.1: `dream_start` (a screensaver started; timed screen checks pause until it stops) and
`region_scaled` (the screenshot's size differed from the screen's, so picture boxes were scaled to it).

Integrity is checked when the app process starts (and again once it has settled), before each background sync when the filter is missing, when either service attaches or detaches, on
every battery sample, and when the diagnostics screen opens or an export runs.

### Diag channel

| `type` | Fields | Written when |
|---|---|---|
| `bat` | `level` (%), `plugged`, `screen`, `cpu` (this process's CPU ms), `up` (elapsedRealtime ms), `pid`, `uah`? (charge counter µAh), `ua`? (current µA, OEM sign convention), `temp`? (0.1 °C), `power_save`? (Android Battery Saver state when sampled) | Battery level/plug change, screen on/off, Battery Saver change, or 15 min since the last sample. Only from system broadcasts, never a timer |
| `perf` | `win` (window ms) + counters below + `p50`/`p95`/`p99`/`max` resolver latency ms | Right after each `bat` sample, closing the window since the previous one |
| `err` | `comp`, `what`, `detail`? (≤300 chars) | Non-fatal failures: `ipv6_rejected`, `tun_read`, `interrupt`, monitor exceptions |
| `svc` | `comp=adlist`, `state=loaded`, `detail` (`n=…,ms=…`) | Versions up to 4.4.0 only: the old ad list loaded after VPN start. Since then ads are the `security` block list; `adlist` in `vpn start` and in the export header says whether that list is on Block and downloaded. `state=moved` is the one-time move from the old switch |
| `crash` | `thread`, `ex` (exception classes, outermost first), `at` (frames per exception: `Class.method:line`, never messages) | The app crashed; written by the dying process |
| `exit` | `reason` (`anr`, `crash`, `crash_native`, `low_memory`, `user_requested`, `signaled`, `excessive_resource`, …), `status`, `importance` (Android's process importance), `rss_kb`, `note`? (Android's description, absent for crashes) | Android's record of why an earlier process ended, read at the next start (Android 11+). `t` is when it ended |
| `net` | as under [`net`](#net-diag-added-after-290), plus `ev` = `up` / `change` / `lost` | Android reports a network appearing, changing kind or internet validation, or going away (while a service runs) |
| `err` | `comp=update`, `what` = `check` / `download` | An update check or download failed |
| `err` | `comp=report`, `what` = `load` (`code=` / `http=`) or `renderer_gone` | A partner's report page didn't load |
| `err` | `comp=monitor`, `what` = `net_callback` / `exit_reasons` | Network watching or the exit history couldn't be read |
| `err` | `comp=sync`, `what` = the step (`heartbeat`, `shares`, `alerts`, `report`, `seen`, `enroll`), `detail` = exception and message | A sync step failed. Once per step until the message changes or 6 h pass |
| `err` | `comp=ask`, `what` = `network` or `http_<code>`, `detail` | "Ask a partner" couldn't be sent (409 no partner, 404 server too old) |
| `svc` | `comp=notify`, `state=channels`, `detail` (`enabled=…,partner_alerts=<importance>,…`) | Whether partner notifications can show, per category; written when it changes (0 = switched off in Android) |
| `svc` | `comp=partner`, `state=feed_prefs`, `detail` (`Name: level=…,quiet=22-7`) | A partner's own alert choices as their server reports them; written when they change |
| `svc` | `comp=partner`, `state=link_gone`, `detail` (name) | A report this phone sees no longer exists on its server (404): its owner removed this partner, or the server was reset. Counter `feed_gone` |
| `svc` | `comp=partner`, `state=feed_gap`, `detail` (name) | The server had dropped alerts this phone never read |
| `err` | `comp=seal`, `what` = `bad_key` or `http_<code>`, `detail` (device id prefix) | The owner's phone couldn't seal the report key to a partner device |
| `err` | `comp=seen`, `what=open_key`, `detail` (exception) | This phone couldn't open the report key sealed to it |
| `svc` | `comp=link`, `state=invite_opened` / `not_invite` | The app was opened from an invite page's "Open in the app" button. The link itself is never logged |

`perf` counters (absent = 0):

| Counter | Meaning |
|---|---|
| `q` | DNS queries received on the tunnel |
| `q_unparsed` | Queries that couldn't be parsed (forwarded unfiltered) |
| `pkt_unparsed`, `pkt_not_dns` | Non-UDP/fragmented packets; UDP not to port 53 |
| `blk_rule`, `blk_ads`, `blk_guard` | Blocks by layer |
| `fwd` | Forwarded queries answered (latency recorded) |
| `fwd_attempt_fail` | Individual upstream attempts that timed out or errored |
| `fwd_failover` | Answered, but not by the preferred upstream |
| `fwd_fail` | No upstream answered; the client got nothing |
| `fwd_err_<udp\|doh>_<dns\|timeout\|connect\|tls\|io\|bad\|other>` | Why each failed upstream attempt failed, by resolver kind (`bad`: unusable answer or no address) |
| `net_change` | Network changes written (the `net` records with `ev`) |
| `fwd_unprotected` | `protect()` failed |
| `tun_write_fail` | Reply couldn't be written to the tunnel |
| `a11y_ev` | Accessibility events delivered (the battery-relevant number) |
| `shot_text` | Screenshot checks started by adult words on screen (plan 17) |
| `body_square_runs` | Body checks on the three screen squares, after a risky screen's whole-screen body check found no nudity |
| `alert_batches`, `alert_lines`, `alert_collapsed` | Calls to `/v1/alerts` the server accepted, the lines in them (a backlog goes in several calls of at most 20), and repeats folded into one "(×N)" line |
| `relay_queue_max`, `relay_wait_ms_max`, `relay_stale` | The longest the relay queue got and the longest a lookup waited in it (per window), and lookups dropped for having waited over 5 s |
| `ver_runs`, `ver_cpu_us`, `ver_fail`, `ver_load_fail` | Verifier inferences, CPU time, inference failures and model load failures |
| `flag_verifier_unavailable` | Candidate sent to quiet review because the verifier could not score its input |
| `flag_incident` | New candidate eligible for an automatic share after verification and scene deduplication |
| `shot_scope_skipped`, `shot_scope_discarded` | Screenshots refused before requesting an image or discarded after the capture scope changed |
| `vpn_reader_exit` | The tunnel reader ended on its own |
| `vpn_revive`, `vpn_revive_fail`, `vpn_still_off` | Starts of a missing filter attempted and refused by Android, and still-off reminders |
| `shot_recheck`, `shot_recheck_gone` | Second looks at a held finding taken, and skipped because the app had left the front |
| `shot`, `shot_flagged`, `shot_fail`, `shot_decode_fail`, `shot_save_fail`, `shot_no_partner_key` | Screenshots captured / flagged / failures at each stage (`shot_save_fail` and `shot_no_partner_key` counted the encrypted copies removed after 3.1.8: no longer written, names stay reserved) |
| `shot_req`, `shot_timer`, `shot_busy`, `shot_timer_left_app`, `shot_fail_c<code>` | Capture requests (and how many came from the timer), skipped while one was in flight, timer stopped because another app was in front, failures by Android error code (2 no permission, 6 app blocks screenshots) |
| `clf`, `clf_ms`, `clf_cpu_us`, `clf_load_ms`, `clf_load_fail`, `clf_top_<label>`, `clf_risk_b<0-9>` | AI: inferences, wall and CPU time, model load, winning label counts, risk-score deciles (threshold tuning) |
| `shot_same` | Captures where the screen hadn't changed (dHash within 5 bits, same app, ≤10 min) so the AI was skipped |
| `text_captured`, `text_empty`, `text_nodes`, `text_truncated`, `text_secret_skipped`, `text_cat_hits`, `text_cat_<cat>`, `text_term_hits`, `text_term_<cat>`, `url_cat_hits`, `fg_tick` | On-screen text and address-bar detection: captures, nodes walked, bundle-site hits |
| `thr` record (diag): `top` (`name=ms;…;other=ms`), `total`, `screen` | Whole-process CPU by thread since the previous battery sample, from /proc — catches UI, GC, AI runtime threads |
| `dns_cpu_us`, `fwd_cpu_us`, `a11y_cpu_us`, `text_cpu_us`, `shot_cpu_us`, `sync_cpu_us`, `sync`, `sync_fail` | Thread-CPU attribution per component (µs), so battery cost can be traced to a part of the app |
| `text_captured`, `text_empty` | Text captures written / screens with no text |
| `url_read`, `url_miss`, `url_hidden`, `url_editing` | Browser address bar read / not found / its known bar not on screen (a video, the toolbar scrolled away; the poll slows to 15 s after 3) / skipped because the user was typing in it |
| `http_req`, `http_ms`, `http_4xx`, `http_5xx`, `http_fail_dns` / `_timeout` / `_connect` / `_tls` / `_io` | Every request the app makes to a server (`sync/Api`): count, total time of the answered ones, error answers, and failures by kind. No address or content |
| `sync_cpu_heartbeat_us`, `sync_cpu_shares_us`, `sync_cpu_alerts_us`, `sync_cpu_report_us`, `sync_cpu_partners_us` | `sync_cpu_us` split by step (2026-12-21), to find which part of a sync costs the CPU |
| `sync_ms` | Wall time of each sync pass (with `sync_cpu_us`, the battery and network cost of a pass) |
| `ask_poll` | Extra once-a-minute syncs while an "ask a partner" request waits (plan 12) |
| `invite_poll`, `key_poll`, `sealed` | Plan 13: extra once-a-minute syncs while an invite is open (owner) or the key hasn't arrived (partner), at most 30 minutes; report keys sealed to partner devices |
| `feed_read`, `feed_fail`, `feed_new`, `feed_now`, `feed_other`, `feed_held`, `feed_skip`, `feed_flush`, `feed_grouped` | A partner's phone reading the server's alert feed: reads, failed reads, new alerts, and what happened to each (shown as important, shown as other, held for quiet hours or the daily message, not shown by their choice), held batches sent (plan 12), and important alerts added to a notification without a sound (`feed_grouped`, `dns/AlertGroup`) |
| `lat_n` | Latencies recorded (percentiles use at most 4096 per window) |
| `log_dropped` | Log lines that failed to write |

## Storage guarantees

- Writes are buffered and flushed on a dedicated thread after 200 lines or 30 s (checked on
  the next append). The DNS reader thread never touches the disk.
- `svc` and `integ` records are **urgent**: flushed immediately, so a protection gap is on disk
  before anything can kill the process.
- Up to 30 s of other records can be lost if the process is killed. Process starts are logged,
  and `seq` gaps expose the loss.
- Rotation: activity at 8 MB × 4 files (~32 MB), diag at 4 MB × 3 files. The oldest file is
  dropped.
- Clearing deletes the files, keeps `seq` counting, and writes `svc log cleared` as the first new
  line. Clearing and turning a recording switch off both respect strict mode.

## Export

Logs & diagnostics → Export produces `focusfence-logs-<yyyyMMdd-HHmm>.zip`, shared through the
system share sheet (FileProvider, `cache/export/` only). It contains:

- `meta.json`: schema version, app version, manufacturer/model/SDK, configuration (rule count,
  ad list, recording switches, Usage access, accessibility, battery-optimization exemption), the connection
  (`vpn_running`, `vpn_health`, `vpn_always_on`, `dns_mode`, `data_saver`, `server_set`, `server_enrolled`, `server_protocol`,
  `reports_seen`, `sync_last_ok`, `sync_last_heartbeat`, `sync_last_error`, `notifications`) and screen checks
  (`screenshots`, `screen_text`, `ai`, `sensitivity`, `watch_mode`), and `block_lists` (`id:entries;…` for every list that is on; 0 means it never downloaded). No addresses, names or keys.
- `summary.txt`: the same report the diagnostics screen shows.
- `activity*.jsonl`, `diag*.jsonl`: the raw logs.

## Privacy notes

- DNS hostnames are logged for lookups from every app that goes through the tunnel. Apps in
  VPN exclusions bypass it and produce no records, so an exclusion is a detection blind spot.
  The count is in each `svc vpn start` record, and reports should surface it.
- URLs are host + path only. Query strings carry search terms and tokens and are dropped at
  capture time, so they never reach the log.
- Nothing is transmitted. Sync, when it exists, will need its own spec covering what leaves the
  phone (see `accountability-architecture.md`).

## Known gaps

- When neither service runs and the app isn't opened, nothing observes changes. The next check
  reports them at detection time. Only a server-side heartbeat closes this.
- DNS cannot attribute a lookup to an app. Pairing `dns` with `app` foreground records by time
  is a heuristic. Device Owner network logging (`DnsEvent` has a package name) is the real fix.
- Allowed-lookup volume is high (one line per query, including repeats). That's deliberate for
  measurement. Aggregation belongs in reports, not capture.

## Versioning

`LogEvents.SCHEMA_VERSION` is written into `meta.json`. Adding fields or record types doesn't
bump it, since readers ignore unknown fields. Renaming or changing the meaning of a field does.

## `net` (diag, added after 2.9.2)
One record at each battery sample: `tr` (cell / wifi / other / none), `val` (Android's validated flag), `roam`, `metered`, `down` / `up`
(the modem's own bandwidth estimate in kbps, not a measured speed), `sig` (dBm when Android reports it). No traffic, no permission.
Lines up with the `perf` latency windows to tell "slow lookups on a weak cell link" from "slow lookups on good signal".
`perf` also gained `block_screen` and `block_notify` (a confirmed block was announced by full screen or notification; see `dns/BlockScreen`).
`perf` also gained `fwd_hedged` (a second resolver was started beside a slow one; Automatic DNS only, see `dns/Hedged`).
