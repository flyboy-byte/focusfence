# Next release (draft): plan 21, built 2026-12-02

Not released. Unit and server tests, plus an Android 15 emulator for the filter only: upgrade from 3.4.1 restarts it, a
closed tunnel is restarted (this found and fixed a timing bug), off and on, and a reboot. **Nothing was checked on a
phone, a partner's browser or the live server; screen checks, partners and the second model were not run.** Plan and reasons: [`plans/21-reliability.md`](../plans/21-reliability.md). **Deploy the server (2.4+) before
or with the app**: the app sends an alert backlog in several calls, which the old server's email limit partly drops.
No protocol level change: old apps and old servers keep working.

## Changed

| Before | After |
|---|---|
| Of more than 20 pending alert lines only the newest 20 were sent | All are, oldest first, repeats folded into "(×N)" |
| Two owner notices with the same time: one was lost | Both show |
| A tunnel reader that died left the filter "running" with no DNS | Recorded and restarted |
| A partner report that couldn't be reached still counted as a good sync | Partners and Home say which part failed |
| A refused or throttled partner email was dropped | Kept in an outbox, retried for 48 h; admin page shows the backlog (server) |
| SMTP-only servers said email wasn't set up on the admin page | They send (server) |
| Alerts were read by time, so some could be skipped | Read by number; a hole is said out loud |
| A screenshot resent after a lost reply showed twice | Once |
| Many screenshots pushed hours out of the report | Counted apart (server) |
| A review card said "goes to partners" for good | It says: note window, waiting, sending, on the report since |
| A partner app with notifications off still stopped the email | Email goes; both sides are told |
| Home mixed filter, checks and partner state | A row each, with its fix |
| Some automatic filter starts could take another VPN's place | All check for one first |
| Slow upstreams let old lookups queue up | The queue is bounded and ones waiting over 5 s are dropped, both counted |
| A picture that kept failing to send said "waiting" for ever | It says the last try failed; given up after 7 days, with a report line |
| A picture sent by hand didn't update its card | It does |
| A flag from words alone was labelled with the first model's "porn" | "explicit words on screen". With no body check: "not checked for nudity" and a report line |
| Email backup for a partner's app was always on | The partner can turn it off (server) |
| A restarted filter didn't say how long it was off | The report does (server) |
| No data check on the admin page | A "Data files" card (server) |
| The installer could skip rollback | A failed restart or health check rolls back (server) |
| NudeNet output counted every label on every box | The winning label per box, overlaps removed. **Changes what is detected**, slightly; its own commit if it should wait |
| Any first-model finding could alert | A second model checks each one; if it disagrees, quiet review. Words-only pictures and unchecked ones are quiet too; the words still alert on their own |
| A woman in the picture raised its score | No longer |
| The bar after explicit words used the screen's highest score | It uses the score of the picture the body finding came from |
| A box clipped at the picture's edge could be counted differently from NudeNet's own code | Matches it, tested against the reference |
| A card on the server didn't say when no partner could open it | It does |
| A weak match seen twice alerted with a picture | **A quiet report line and a review card.** Some real pictures that only score weakly are now quiet |
| One scene could alert again and again | Told once while it lasts (up to 30 minutes) |
| A review card showed raw scores | It says why in words; scores on request |
| Partner rows didn't say who sees whom | They do, with the last successful check |
| Repeated report lines and pictures were separate | Grouped (server) |
| No way to check a server backup | `focusfence-server admin verify-backup <folder>` (server) |
| Pictures were said to be "blurred" | Said to be shrunk to 48 px, which is what happens |

New in exports: `src_risk`, `src_body`; `ver`, `ver_ms` (debug builds with the second model, record only);
`relay_*`, `alert_*`, `vpn_reader_exit`, `src_box`, `ver_outside`, `body_unavailable`. `tools/analyze_logs.py --repeats` lists repeat flags.

## Check on a phone

Run "Before a release" in [`partner-phone-test.md`](../partner-phone-test.md), and:

| What | Expect |
|---|---|
| Server upgrade | `/healthz` ok; admin Overview has "Partner email"; a test alert email arrives |
| Debug build with the second model, a day of use | `ver_ms` p50/p95, `ver_cpu_us`, memory and battery: decide whether it ships |

## Not done

- The second model in release builds: waits for the phone cost. It holds nothing back until the gate in
  [`models.md`](../models.md).
