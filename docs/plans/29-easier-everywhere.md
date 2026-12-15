# Plan 29: easier to set up, use, trust and audit (A, B and C released in 4.5.0, 2026-12-15; D, E and F built, unreleased)

**Decided (maintainer, 2026-12-15):** items 1 to 5, including one ad blocker (HaGeZi stays, StevenBlack goes), and a
much better partner-only screen. Store screenshots and public detection evidence are out. **Proposed** marks a default the
maintainer hasn't chosen. Everything here works with server 2.9.0: no server or protocol change.

Already on `main`: built-in core lists, downloads off by default, [`network.md`](../network.md), an accurate
accessibility prompt, and setup and Blocking counting only what works.

## A. Partner-only screen (first): built 2026-12-15

Layout A, on `main`. Differences from the plan below: the goal card is in (the app opens the sealed report, only on a
person's own page, because the server counts it as a look); a reply asks before it sends; "what this can mean" is plain
lines, not collapsible; `silentAfterMs` isn't stored, since `online` already answers it.

What the code did before (`ui/PartnerHomeFragment`, `dns/PartnerView`):

| Gap | Why it matters |
|---|---|
| Green "No alerts this week" comes only from alerts this phone received | A silent phone, or a partner's phone that can't reach the server, can look fine. `/p/{token}/alerts` already returns `online`, `lastSeenMs` and `silentAfterMs`; the app ignores them |
| Every alert counts as "to look at" | "Website filter running again" or a new goal raises the count, though the report calls the same lines good news (`report-model.js` `kind`) |
| One line per person | No idea of which day, or whether things are better than last week, without opening the report |
| Nothing to do but open the report | Replies exist only on the web page |
| Joining opens the whole Partners screen behind a dialog | Server, invite and group cards a supporter doesn't need |
| Each tile says "Tap to open their report"; no screen-reader description | Repeated words; TalkBack reads four fragments |

**The look comes first** (maintainer, 2026-12-15: a better UI is the goal here). Three layouts were drawn: A, one big
status card for whoever needs a look, then everyone as short rows; B, a full card each; C, a feed of what happened.
**Decided (maintainer, 2026-12-15):** A, with headlines that state what happened, where, when and how often. With one person, the big card is about them and what happened sits under it.

- Joining is the + at the top; how often you're told, the full app and protecting this phone move behind the settings
  icon, so the screen is only people.
- Shape carries the state as well as colour (check, !, ×, dash), and every colour comes from the theme, fixed ones too.
- What happened and the day dots come from alerts the phone already stores. A goal card needs the app to open the sealed
  report itself (it has the key); without that, goals stay on the report page.
- The gallery screenshot test covers each state in every fixed theme.

Build:

1. **Honest states.** Store `online`, `lastSeenMs` and `silentAfterMs` in `SyncStore.Seen` at each read. New states:
   *Phone is silent since …* and *Couldn't check since …* (this phone's last good read is over an hour old). Green needs
   a recent read, a phone that is checking in, and nothing to look at. `PartnerView.person` stays pure and tested.
2. **Same meaning as the report.** Port `kind()` to `dns/AlertKind`, with one test that runs the same lines through both.
   Good news never counts as something to look at.
3. **A card per person:** name, one plain headline, "checked 5 min ago", and 7 day dots (all clear, look, off, no data)
   from the stored alerts. A day shows "no data" unless this phone has read past it; the dots never claim more than that.
4. **Answer from the card:** "Proud of you", "Let's talk tonight" and the other fixed replies (`dns/Replies`), sent to the
   existing `/p/{token}/replies`. A typed note stays on the report page, where it is encrypted.
5. **Its own join screen:** code or link, your name, Join. The server box only when a bare code needs it.
6. **What to do with this:** one collapsible line per state ("Their filter is off: ask them, it may be an update or a
   restart"). Plain, never a verdict on the person.
7. **Notifications test:** "Send me a test alert", shown on this phone only, so a partner knows they'd hear it.

## B. Set up: built 2026-12-15

1. The last setup screen says **Protected** once the filter is on. Extras are listed as optional in a neutral colour; no
   "3 of 7 on". "Block connections without VPN" shows only when it's a problem.
2. **Check it works:** one button, on that screen and on Home's status card, that looks up a harmless name the filter
   always blocks and says whether it was stopped, or which setting got in the way (Private DNS, another VPN).
3. Each sensitive permission has the same three lines before Android's prompt: what it's for, what is kept, how to turn it
   off. Accessibility has it; VPN, usage access, device admin and battery get it.

## C. Use: built 2026-12-15

1. **One ad blocker.** The Settings switch becomes the "Ads, trackers & malware" list. A phone with the old switch on moves
   to it with downloads on; `AdListStore` and its file go. `adlist` log fields stay (the log format is locked).
2. **Downloads in one place:** updates and lists in one group, each with its last-fetched time.
3. **One vocabulary:** Blocking (not Blocklist), block lists (not filter list), reports as daily or weekly to match what's
   sent (built as "a private report they can open any time": it isn't sent on a schedule). A pass over the Guide's text, which still names old screens.

Also built: a list that is on but not downloaded says "Not working yet: tap to download the list", and choosing one while
downloads are off asks for them.

## D. Trust: built 2026-12-15

1. **Connections screen** (Settings, and linked from Who sees what): each row of `network.md`, whether it is on, and when
   it last happened. Stored as a time per kind, never an address looked up.
2. The same rows drive the screen and the page's test, so they can't disagree.

Built as `dns/Connections` (the rows), `data/ConnectionLog` (one time per kind) and `ConnectionsActivity`. A test fails if
code opens a connection without recording it. Also: the report's web view no longer contacts Google (usage statistics and
Safe Browsing off in the manifest), and the first update download says it skips any store's checks.

Public DNS used to keep going first once it had answered first. It now holds that place for at most 10 minutes or until
the network changes (`Upstreams.preferredKey`, D-053).

## E. Audit: built 2026-12-15

1. **`docs/audit.md`:** every permission and promise → the file that does it → the test that proves it. Promises with no
   test are listed as such.
2. **`docs/threat-model.md`:** owner, partner, server operator, network and someone holding the phone; what each can
   read, change or fake. Builds on D-023 and the 2026-12-10 report page review.
3. A check that each manifest permission has a row.
4. Server pass against that model: input sizes, rate limits, token handling. Findings are fixed by PR.

What the pass found and fixed is listed in [`threat-model.md`](../threat-model.md). The server fixes are in
server 2.9.1; the key pin (`dns/SealPins`) ships with the app. They don't depend on each other.

## F. Verify (PR: build and release files): built 2026-12-15

`dependenciesInfo` off, a SHA-256 file with each release, `fdroid scanner` in the release check, how to verify on the site.

## Order and size

| Step | Size (Claude's time) | Lands |
|---|---|---|
| ~~A partner screen~~ | done 2026-12-15 | `main` |
| ~~B set up~~ | done 2026-12-15 | `main` |
| ~~C use~~ | done 2026-12-15 | `main` |
| ~~D connections~~ | done 2026-12-15 | `main` |
| ~~E audit pages and server pass~~ | done 2026-12-15 | PR |
| ~~F verify~~ | done 2026-12-15 | PR |

A to C went out in 4.5.0. **Next release:** D to F. After that: plan 28, then F-Droid (its age rule passes 2027-01-23).

## Not in this plan

Partners on a new phone and a longer wait (plan 28), F-Droid submission (on hold), translations, Play Store.
