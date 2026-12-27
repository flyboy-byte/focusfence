# Plan 33: switching to another Android user to get around the filter

Status (2026-12-22): built on `app-next`, unreleased; it waits there until F-Droid merges. Tested on the JVM (rule, wording,
receiver), not run on a phone.
Replaces the first draft, which guessed a switch from a quiet screen. That would raise false alarms, and Android reports
the switch itself.

## The gap

A second user or Guest has its own apps and its own VPN. Our filter in the owner's user doesn't cover it.

## Detection: Android tells us

| Source | Since | What it gives |
|---|---|---|
| `Intent.ACTION_USER_BACKGROUND` | API 17 | Sent to our user when a switch puts it in the background |
| `Intent.ACTION_USER_FOREGROUND` | API 17 | Sent to our user when it comes back |
| `UserManager.isUserForeground()` | API 31 | The current answer, for a restart that missed a broadcast |

The broadcasts are public, their documentation names no permission, and they reach only receivers registered in code.
(Checked in the SDK's API list and the Android source;
not run on a phone.) `ACTION_USER_SWITCHED`, which names the other user, is a system API: we learn that a switch
happened, not who to.

## What was built

1. `monitor/UserSwitchWatch` listens for both broadcasts, for as long as the process lives, and writes urgent `svc` records: switched away, and back with the duration.
2. Partners get one alert per switch away, at once, and the return with its length as a report line. No quiet-minutes setting.
3. A pure rule in `dns/` pairs the two, survives a restart, and has tests. The alert wording goes in `AlertKind` and the
   report page together.
4. The wording claims only what is known: "Switched to another user on this phone, which Focus Fence doesn't cover"

Hardened 2026-12-27: the alert is pushed from the receiver rather than waiting for a sync job; the accessibility service
Android unbinds during the switch raises no second alert; a "checking in again" message says the phone was on another user;
the Who sees what page tells the owner partners hear of switches.

## Limits

- Every switch alerts, including a family member using their own user on a shared phone. There is no setting for it.
- Before Android 12 a return missed while the app wasn't running is noticed when the app is next opened.
- It can't block a switch: that needs a device owner.
- If Android stops our process or the network drops in the background, the alert goes out later. The record must hit disk first.
- Work profiles and private spaces run beside the owner's user, so there is no switch to report. They need their own
  look: `ACTION_MANAGED_PROFILE_ADDED` (API 21) and `ACTION_PROFILE_ADDED` (API 34) are candidates.
