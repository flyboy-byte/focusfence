# Security pass before 3.7.0 / server 2.6.0 (2026-12-07)

Scope: what PR #212 adds (replies, cheers, streak alerts, goals in the report, the "words only" choice, page error
reports) and the app's data leaving the phone. Code reading plus the tests named; no outside tester.

| # | Finding | Severity | Status |
|---|---|---|---|
| 1 | `android:allowBackup="true"` with no rules: Android's cloud backup and device transfer could copy `files/logs/` (lookups, i.e. browsing history), goals, reply notes and the report key off the phone, against the privacy page | High (pre-existing) | **Fixed**: backup and transfer off (`allowBackup="false"`, `data_extraction_rules.xml` excludes everything). Cost: a new phone starts with fresh settings |
| 2 | `POST /p/{token}/replies`: needs a ready partner's token; kind from a fixed list, `about` and the sealed note checked by `Replies.aboutOk`/`sealedOk` before storing; 30 a partner a day; JSON body, so a cross-site form can't send it | — | OK (ServerTest `aPartnerReplies…`) |
| 3 | The reply note is sealed in the browser with the report key under its own label (`ff-reply|<deviceId>`), so a note can't be passed off as a report slice or the other way round | — | OK (RepliesTest; a browser-sealed note opened by an independent AES-GCM decrypt) |
| 4 | The server learns which fixed reply a partner picked and what it answers (an alert time or a goal's random id) | Accepted | D-047; privacy page says so |
| 5 | Report page: every new piece (reply panel, cheers, checks line) writes with `textContent`; CSP unchanged (`script-src 'self'; connect-src 'self'`) | — | OK |
| 6 | `POST /p/{token}/oops` (page script errors): kind and place only, control characters stripped, 160/60 characters, 60 an hour across the server, journal only, same answer for unknown links | Low | OK (ServerTest `pageErrors…`) |
| 7 | A malformed reply could have failed every later check-in (the notice cursor wouldn't move) | Medium | **Fixed**: each reply is handled on its own and a failure is a diag `err reply receive` |
| 8 | Server owner notices keep 100: a reply flood (30 per partner a day) could push a "partner left" notice out before the phone fetches it; phones fetch about every 15 min | Low | Open, noted |
| 9 | Request bodies are read before size checks in the app server; the shipped nginx example caps bodies at 16k (replies fit: a sealed note is under 3k) | Low (pre-existing) | Open: servers without the nginx front aren't capped |
| 10 | Goal streak alerts carry a number and day/week only, never the goal's words | — | OK (GoalsTest) |

## Missed by this audit (found 2026-12-07, fixed in server 2.7.0)

Server 2.6.0 did not serve `/static/report-model.js`, so the redone report page drew nothing. The node tests and the
screenshots read the script files directly, never through the server. Now a server test fetches every script the pages
ask for, and a release is checked by opening a report in a browser against the packaged server.
