# Plan 30: pause blocking for 10 minutes

**Status:** built 2026-12-15, released in 4.7.0. Built 2026-12-21 (unreleased): the notification countdown with End now, and Block history's "opened during a pause" mark. The tunnel reset clears a blocked answer on an API 34 emulator (CI, PR #222, 2026-12-21); not tried on a phone. Decided: 10 minutes, then it closes by itself; a full-width bar on Home; the filter
keeps running and watching; partners hear nothing when nothing is flagged. Everything marked *pick* is proposed (Claude).

**Why:** a legitimate link or app sometimes needs something the filter blocks. Today the quick way is turning the VPN off,
which stops all watching and alerts partners. A pause opens everything and still sees what is opened.

## What a person sees

| Moment | Home's bar, under the status card | Also |
|---|---|---|
| Ready | "Pause blocking for 10 minutes" | |
| Waiting (strict mode, after the free ones) | "You can pause in 7 min" | the usual unlock notification |
| Paused | "Blocking paused · 9:12 left" and **End now** | status card and widget say "Blocking paused", not "Protected"; the filter's own notification counts down, with End now |
| After | "Blocking is back on. Nothing flagged", or what was | one notification with the same words |

No extending. A link under the bar, "Still won't open?", goes to Apps that skip the filter: an app that refuses any VPN
isn't helped by a pause, because the VPN stays on.

## What opens, and who hears

Every lookup is still judged as usual. The answer is written to the log as it happens, then let through.

| What | Opens | Partners |
|---|---|---|
| Ads, trackers, link redirects | yes | nothing |
| The owner's own rules: sites, time limits, sections, blocked apps | yes (*pick*) | nothing; Block history marks it "opened during a pause" |
| Adult, gambling and scam sites | yes | alert at once, by category: "Opened an adult site while blocking was paused" |
| The ways-around list (proxies, tunnels) | yes (*pick*): it also covers tunnel addresses real tools use | a line in the report, no alert |
| The browser guards (secure DNS) | no: without them the browser's lookups vanish from the log | as today |
| Anything screen checks find | | as today |

- **What counts as opened:** the address bar shows the site, as block notices already require, because browsers look names
  up while you type. Without the accessibility service there is no such check: then the lookup itself alerts, worded
  "looked up" (*pick*).
- **One visit is enough.** The blocked-tries alert needs three; here the site really opened.
- Screen checks run as often as VPN protect does with the filter off (15-20 s) while paused (*pick*).

## How often

*Pick:* 2 pauses in any 24 hours start at once; after that strict mode's wait applies (a new `GuardPolicy` action). Any 24
hours, not a calendar day, or four could run around midnight. With strict mode off there is no limit.

*Pick:* a clean pause is one quiet line in the report ("Paused blocking once, nothing flagged"), never an alert, and the day
stays clear. `AGENTS.md`: a protection gap must never be silent.

## How it works

1. **`dns/Pause`** (pure): free, waiting, running or over; time left; pauses used; what a decision becomes while paused.
   Time is measured from boot, so changing the clock doesn't stretch it, and a restarted phone ends it.
2. **`DnsVpnService.handlePacket`**: one branch after `decide`. The log format is locked, so the record gains a field
   (`paused`), and nothing existing changes meaning.
3. **`UrlFilterService`**: section rules and app blocks skip while paused; a high-risk address is confirmed here.
4. **Start and end reset the tunnel.** Android and browsers remember a blocked answer for up to 60 seconds, and allowed ones
   for longer. Setting the tunnel up again should clear Android's memory. **Not proven:** test it first, in CI's emulator job.
5. **`dns/Digest`, `AlertKind`, `report-model.js`**: the alert and the quiet line. The report page is the server's, so the
   server goes out first.

## What it can't do

- A page or video already open when the pause ends can keep loading from connections it already has. The filter only
  answers lookups. Screen checks still see it.
- A bad site on no list is caught only by screen checks.
- It doesn't help an app that refuses VPNs.

## Build order

1. The tunnel reset test. If it doesn't clear the old answers, the bar says "give it a minute".
2. Rules, filter and accessibility, with tests.
3. Alert, quiet report line and server part.
4. Home bar, notification, widget, Block history mark, pictures for the gallery test.
5. `DECISIONS.md`, `docs/audit.md`, `docs/threat-model.md`, `docs/specs/event-log.md`.
