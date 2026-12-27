# Focus Fence

Accountability for porn on Android. It blocks adult sites, can check the screen for nudity, and tells the people you
trust when protection changes. It can block anything else you choose too.

[![release](https://img.shields.io/github/v/release/flyboy-byte/focusfence?label=release)](../../releases/latest)
[![downloads](https://img.shields.io/github/downloads/flyboy-byte/focusfence/total?label=downloads)](../../releases)
![license](https://img.shields.io/badge/license-AGPL--3.0-blue)
![android](https://img.shields.io/badge/Android-8.0%2B-3ddc84)
![root](https://img.shields.io/badge/root-not%20needed-lightgrey)

[Install](#install) · [What works](#what-works) · [Screen checks](#screen-checks) ·
[Partners](#partners-and-groups) · [How it works](#how-it-works) · [Privacy](#privacy) ·
[Limitations](#limitations) · [Your own server](https://flyboy-byte.github.io/focusfence/server.html) · [Building](#building)

---

| Layer | What you get | Needs |
|---|---|---|
| **Filter** | Adult sites and ways around a filter are blocked from the start | Nothing: no account, server or root |
| **Screen checks** | On-device AI looks for nudity and explicit words in apps you pick, or words only with no screenshots | Optional. Screenshots need Android 11+ |
| **Friction** | Strict mode makes you wait before loosening anything; uninstall protection | Optional |
| **Partners** | People you choose see an encrypted report, your goals' progress, and hear when protection changes | A server (yours, or someone's invite) |

## Install

Get it from [F-Droid](https://f-droid.org/packages/com.flyboybyte.focusfence/), or download the APK from
[Releases](../../releases/latest) and open it (allow installing unknown apps for your browser or file manager). Both are
signed with the same key, so either can update the other; F-Droid is usually a few days behind. The first run is five short steps, each skippable: what it's for, the filter, screen checks,
strict mode, and a partner.

> [!IMPORTANT]
> Turn off Private DNS (Settings → Network & internet → Private DNS). While it's on, Android sends DNS straight to
> that provider and the filter can't see it. The app warns you about this.

Every release is signed with the same key:

```
2ca769a523a0cf41bcba67abadc71c5abe5daddfeb130665f853c84476098671
```

[How to check a download](https://flyboy-byte.github.io/focusfence/verify.html) against it. Automatic update checks are off until you turn them on in Settings; then
a new release is offered on the home screen and installs when you tap.

---

## What works

What's been checked on a phone, versus what only passes tests.
✅ in daily use or checked in a real log · 🧪 built and tested, barely or never used on a phone · ❌ not built.

| | Feature | Notes |
|---|---|---|
| ✅ | **Block sites** always, on a schedule, or after a daily time limit | Limits are estimated from lookups while the screen is on |
| ✅ | **Allow part of a site** and block the rest | `facebook.com/marketplace` but not the feed (accessibility service) |
| ✅ | **Block lists and apps** | Adult and bypass lists always on; extra lists for ads, malware, scams, gambling, social, piracy |
| ✅ | **An on-phone record** of lookups, apps and protection changes | Exported only when you choose |
| ✅ | **Screenshot capture and on-device AI** | The rules that decide what alerts changed in 3.5 and are 🧪 |
| ✅ | **Updates itself** from GitHub releases | Automatic checks are off until you turn them on. Shows what's new, installs when you tap |
| 🧪 | **The filter restarts itself** if it stops | Never after you disconnect it, or over another VPN |
| 🧪 | **Doubtful findings stay quiet** | Review list and report, no alert. [How it decides](#screen-checks) |
| 🧪 | **Explicit words on screen** | Sees through `p0rn`, `p o r n` and fancy letters. Pages and AI chats about quitting or detection stay quiet. Password and code fields are never read |
| 🧪 | **Partners and groups** by code, QR code or email | Tried on two phones; the full flow is tested in code |
| 🧪 | **Alerts** when protection loosens or the phone goes silent | A retried upload isn't listed twice (server 2.5) |
| 🧪 | **Encrypted report** that says when it is incomplete | Missing summaries or a silent phone don't read as "all quiet" |
| 🧪 | **Strict mode** and **ask a partner** | A wait, your PIN or a partner's PIN; or one tap asks for an OK |
| 🧪 | **Pause blocking for 10 minutes** | One bar on Home. Everything opens, the filter keeps logging and screen checks keep running; partners hear only if a risky site opens. 2 at once per 24 hours, then strict mode's wait |
| 🧪 | **A new phone keeps your partners** | The old phone approves with a code, or a partner approves if it's gone. Groups come along; rules, lists, goals and logs don't |
| 🧪 | **Goals** in your own words, ticked each day | A daily goal left unmarked for two days turns red. Partners see each one's week and streak, hear about streaks (7 days, 4 weeks…) and can cheer; easing or removing one tells them |
| 🧪 | **Replies from partners** | A fixed reply ("Proud of you", "Let's talk tonight"…) plus a note only your phone can read |
| 🧪 | **Flagged screenshots to partners** | Shrunk to 48 px at most, after a 10-minute note window |
| 🧪 | **Another user or Guest** | Partners are told when the phone is switched to one, and the report says for how long. Tried on Android 10, 14 and 15 emulators |
| 🧪 | **Block notices, uninstall protection, apps that skip the filter, three DNS choices** | |
| ❌ | Hiding apps from reports; removing one person from a group | [`docs/parked.md`](docs/parked.md) |

---

## Screen checks

Optional, only in the apps you pick, and all on the phone. A clear screenshot never leaves it.

```
 screenshot ─► whole screen + up to 3 pictures ─► MobileNet: risky?
                                                        │ look closer
                                                        ▼
                               NudeNet: exposed body part? covered?
                                                        │ candidate
                                                        ▼
                               Marqo: second opinion on the same picture
                                       │                        │
                                 agrees, confident        anything doubtful
                                       ▼                        ▼
                                 partner alert            owner's review list
                                 + tiny picture           + a report line

 screen text ─► word index ─► explicit? ─► alert (app name only),
                                           look closer for 3 min
```

| Goes to partners | Stays quiet |
|---|---|
| A finding the body check and the second model both back | A weak match seen twice |
| Explicit words (app name only) | A picture with only the words around it as evidence |
| | The second model disagrees, or couldn't run |
| | The body check couldn't run |

- **A second look before weak flags:** a weak match is checked again 4 s later. If it's gone, it was probably a
  moving video frame.
- **Higher bars on moderated sites:** YouTube, Instagram, Facebook, TikTok and games need more than the open web.
- **One scene, one alert:** a picture that stays on screen isn't reported again and again.
- **Measured on public photos:** model and score changes run on a bench of about 22,000 simulated phone screens
  ([`tools/bench/`](tools/bench), results in [`docs/models.md`](docs/models.md)).

> [!WARNING]
> Accuracy on real explicit content is **not measured**. The bars are reasoned starting values, and how often the
> quiet rules hide something real is unknown.

---

## Partners and groups

| | How it starts | Who sees whom | Alerts reach them |
|---|---|---|---|
| **Partner** | Partners → Add a partner: an 8-character code, QR code or email invite | They see your report | In their Focus Fence app, or by email if they joined from the emailed link |
| **Group** | Partners → Start a group: one code for up to 6 people | Everyone sees everyone | Each member's app, "Important only" to start |

<details>
<summary><b>Keys, devices and limits</b></summary>

<br>

- Whoever uses an invite first becomes that partner: no approval step. You see every partner and each of their
  devices, and joining is never silent.
- A partner can read on several devices. Each makes its own key, and your phone seals the report key to it at its
  next check-in.
- Removing a partner, or someone leaving, starts a new report key, so they can't read on.
- **A new phone:** Partners → Move to a new phone keeps the same partners and groups. Without the old phone, one partner approves with a code from the new one; if the old phone was online in the last hour it gets an hour to stop it. Every partner is told.
- A phone that joins someone's report is on that server too, so it can be watched later without an enrollment code.
- Limits: 5 partners of your choosing, 4 groups, 20 people watching one phone, 4 devices per partner.

</details>

---

## How it works

```
       your phone
 ┌──────────────────────────────┐
 │ apps ─ web, video ───────────┼────────────► internet (untouched)
 │  └─ DNS ─► Focus Fence VPN   │
 │      block → 0.0.0.0, log    │
 │      allow → network's DNS   │
 │              (DoH backup)    │ sealed report ┌─────────────┐
 │ log → report → seal ─────────┼─────────────► │   server    │
 │ report key ─ sealed to each ─┼─────────────► │ ciphertext, │
 │   partner device's own key   │  alert lines  │ public keys │
 └──────────────────────────────┘               └──────┬──────┘
                                                       ▼
                                        partner's app or browser
```

The VPN routes only its own DNS address, so normal traffic never goes through it and battery cost is low. Blocking
part of a site, and blocking apps, uses an accessibility service, because DNS only sees the domain name. Depth:
[`docs/architecture.md`](docs/architecture.md) and [`CLAUDE.md`](CLAUDE.md).

---

## Privacy

With no partner server set up the app opens no connection of its own: the adult and bypass lists are built in, and
downloading the other lists (ads included) and update checks are each off until you turn them on.
[Every connection the app can make](docs/network.md) is in one table, and a test fails if the code gains one that isn't.

| | Where it goes |
|---|---|
| Blocklist, logs, captured text, screenshots | Stay on the phone unless you export them (Android backup is off) |
| Partner report | Encrypted on the phone; the server stores ciphertext it can't open |
| Report key | Sealed on your phone to each partner device's public key |
| Alerts ("filter turned off", "phone went silent") | Through the server, in plain text. Never a site name |
| Explicit words | In the encrypted report only; the alert names the app |
| Screenshots | Only flagged ones, or one you send; shrunk to 48 px, never the clear image |
| Password, PIN and code fields | Never read, even after "show password" |

The server does see who partners whom (names, groups, and email addresses for email invites), alert text, and when
your phone checks in. Someone who runs a server and changes its code could serve a page that steals a browser's key:
[who can read, change or fake what](docs/threat-model.md). Every permission and
promise, with the code and the test behind it: [`docs/audit.md`](docs/audit.md). Full
[privacy page](https://flyboy-byte.github.io/focusfence/privacy.html).

---

## Limitations

Getting around the app is answered by partners being told, not by locking the phone down: no device-owner mode, and
uninstall protection is a device admin with no policies.

- **DNS-level blocking.** Apps with their own encrypted DNS or hard-coded IPs can get around it.
- **One VPN at a time.** Don't turn on "Block connections without VPN": it cuts off everything that isn't DNS.
- **Screen checks are samples:** a screenshot about every 45 seconds by default (faster after anything risky), text
  every 30 s. Something seen for a few seconds can be missed.
- **Some screens can't be photographed:** private browser tabs and some banking apps block screenshots. Partners are
  told when a browser does; the word check still reads it.
- **Tor and similar apps get around the filter.** Nothing blocks them unless you add the app to Blocking; opening one
  of the well-known ones tells partners (needs the accessibility service).
- **Another user or Guest on the phone isn't covered.** Partners are told when you switch, not what happens there. Work
  profiles and private spaces aren't reported.
- **Screenshots cover the whole screen,** so in split screen they can include an app you didn't pick.
- **Word lists aren't understanding.** Disguises are caught; new slang isn't until it's added.
- **YouTube and Twitch ads** come from the same servers as the videos.
- **Apps that skip the filter** aren't filtered at all.
- **A pause is a gap in blocking, not in watching.** A risky site on no list is caught only by screen checks, and a page already loading can finish after the pause ends.
- **You can always turn it off.** If you have partners, they'll hear about it.

---

## Running your own server

Only partners need one, and there's no public one. It's a small Kotlin app that stores everything in files and sends
email through Resend or SMTP. Install the newest `server-v` release (Docker image, or a tarball with a systemd
installer). The operator gives the watched person an enrollment code; partners join with the invite instead.

App and server speak a numbered protocol (now 3; level 2 apps still work) and say which side needs updating. Update
the server before the app. Setup: `./ff setup` in `server/deploy` asks home or rented, starts the server and prints what to
type on your phone (details and the by-hand route: [`server/README.md`](server/README.md)).

## Feedback

In the app: Settings → Feedback & bug reports, or open an issue here. The repository is public, so don't paste logs
or screenshots: they show what you browse. Security problems go through private reporting
([`SECURITY.md`](SECURITY.md)).

## Building

JDK 17 or 21 and the Android SDK (platform 36).

```sh
./gradlew testDebugUnitTest assembleDebug lint   # app
./gradlew -p server test                         # server
tools/check.sh                                   # everything CI checks, bar the emulator
```

Debug builds use a debug key, so they won't install over a release.

| Path | What's there |
|---|---|
| `app/` | The Android app |
| `server/` | The partner server |
| `tools/` | Checks, changelog, log analyzer, model bench |
| [`STATE.md`](STATE.md) · [`CHANGELOG.md`](CHANGELOG.md) · [`docs/`](docs) | Where it stands, every change, the detail |
| [`CONTRIBUTING.md`](CONTRIBUTING.md) | How to help |

## Credits

Focus Fence started as a plain website blocker by [@sidewinderzz](https://github.com/sidewinderzz).
[@flyboy-byte](https://github.com/flyboy-byte) built the accountability side and maintains it now.
The screenshot models are [GantMan/nsfw_model](https://github.com/GantMan/nsfw_model) (MIT),
[NudeNet](https://github.com/notAI-tech/NudeNet) (AGPL-3.0) and
[Marqo nsfw-image-detection-384](https://huggingface.co/Marqo/nsfw-image-detection-384) (Apache-2.0).

Copyright (c) 2026 sidewinderzz and Focus Fence contributors. Licensed under the
[GNU Affero General Public License, version 3 only](LICENSE) (`AGPL-3.0-only`). Releases up to 2.21.0 were published under MIT and stay MIT.
