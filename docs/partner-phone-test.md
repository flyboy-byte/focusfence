# Partner phone test

Two phones on the same server and the same release: **A** is watched, **B** is its partner with notifications on and the
app opened once. About 20 minutes, plus one night. Nothing here needs an explicit page. Write down what B showed and when.

| # | On A | B should show |
|---|---|---|
| 1 | In strict mode, try to turn the filter off and tap **Ask a partner** | A request that buzzes. Approve it |
| 2 | With strict mode unlocked: turn the filter off, set a block list to Report, then turn the filter on, all within a minute | **Every** change, not only the first, each time with sound |
| 3 | With a gambling or scam list on Block and the accessibility service on, open one of its sites 3 times within 10 minutes. Then the same for a second such list within the hour | One buzz for the first. The second joins the same notification quietly, with a count of 2 |
| 4 | Screen checks → Review screenshots → **Send blurred to partners** on a card marked *Only on this phone* (skip if there are none: only flags and body-check matches are listed) | A buzz, and the picture in the report |
| 5 | Leave A in airplane mode overnight (longer than the server's silence limit), then reconnect | One silence warning after the limit, then "checking in again" |

If something is missing or late, export the logs from **both** phones the same day: the sender's show what it sent, the
partner's show what it read (`feed_*` counters).

Needs 3.2.0 or later. The update button's
"Try again" can only be tried when a release newer than the installed one exists: start the update, leave Android's
confirmation, return to Home.

## Before a release

About 15 minutes with the owner's phone and a partner's. Record in the release notes which were done.

| Do | Expect |
|---|---|
| Turn the filter off and on in the app | `svc vpn stop` / `start`; the partner hears "Filter turned off" |
| Reboot with the filter on | The filter is back; `svc vpn autostart` |
| Install the new build over the old one | The filter is back; settings and partners kept |
| Turn on another VPN app, then open Focus Fence | The other VPN stays; Home says "Another VPN is on" |
| Debug build: Diagnostics → Close the tunnel (test) | `svc vpn reader_exit`, then `revive`; filtering within a few seconds |
| Deny notifications on the partner phone, then allow them | Both phones say alerts can't show; email takes over while denied |
| Cause 25 alerts in a row (toggle a watched setting) | All arrive, some as "(×N)" |
| Flag or share a screenshot; watch its review card | Note window, then "On your partners' report since …"; one picture on the report |
| Airplane mode on the owner's phone for 20 minutes, then off | Waiting alerts and pictures arrive once |
| Turn off the network on the partner's phone | Partners shows "Can't reach … since …" there |

### Screen checks and picture delivery

- In chosen-app mode, leave a watched app during a recheck, switch windows while a capture is pending, and turn
  capture off while another recheck is pending. Check that the discarded frames create neither review cards nor
  partner shares. Verify that normal and recheck captures still work while the same watched window stays active.
- Check a manual share and an automatic share on two devices. The partner sees the alert after the server has
  accepted the picture. A picture appears in the browser report even when there is no activity summary.
- Check a repeated scene. The report counts one flagged incident. The review cards for later captures show the
  original share’s delivery state, and the diagnostics still count each capture.


### Window capture isolation

On Android 14 or newer, put a watched app beside an unwatched app with a visible synthetic marker in split screen.
Keep the watched app active. Check that a saved review image contains only the watched window. Repeat with
picture-in-picture and a visible notification. Verify ordinary picture-region checks still work in the watched
window. On Android 11 through 13, confirm that screenshot capture is unavailable and text checks still run.
