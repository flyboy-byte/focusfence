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
