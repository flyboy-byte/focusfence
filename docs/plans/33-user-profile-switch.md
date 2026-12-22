# Plan 33: someone switches to another Android user or profile to get around the filter

Status (2026-12-22): idea only, on branch `app-next`. Nothing here is tested on a phone; every API below is **to verify** before it is built.

## The gap

The VPN, the accessibility service and the app's data belong to one Android user. A second user, the Guest, a work
profile or a private space is a separate world: our filter doesn't cover its traffic, and its screen is invisible to the
screen checks. Switching to one is a way round everything.

## What can be told from the owner's own user

| Signal | Reliable? | Notes |
|---|---|---|
| The foreground tick runs, the screen is on, and no window event or watched-app sighting arrives for several minutes | Good, no new permission | Screen on and nothing seen means someone else is using the phone. Needs a quiet period long enough that reading a video isn't a false alarm. |
| User-switch broadcasts (`ACTION_USER_BACKGROUND` / `ACTION_USER_FOREGROUND`) | To verify | May not be delivered to ordinary apps. |
| `UserManager` calls (is this user in the foreground, how many users exist) | To verify, API level matters | Some are hidden or need extra permission. |
| The DNS filter's own counters | Weak | Traffic from other users never reaches our tunnel, so silence looks like normal idle. |

## What cannot be done

Blocking user switching, adding users or guests needs a device owner (`DISALLOW_USER_SWITCH`, `DISALLOW_ADD_USER`), which
is set up from a computer and is not available to an ordinary installed app. A plain device admin can't. So this is
**detect and tell partners**, like the other gaps, never block.

## Proposal

1. Research note first: which of the signals above exist on Android 8 to 16, tried on the maintainer's phone, written here.
2. A pure rule in `dns/` (screen on, nothing seen for N minutes, protection otherwise healthy) with tests, and a `svc`
   record the report page words as "phone in use outside Focus Fence".
3. Settings wording says what it does and what it can't (it does not see what happens in the other user).

Open question for the maintainer: how many quiet minutes before partners hear? (Default suggestion: 10, alert once per
episode.)
