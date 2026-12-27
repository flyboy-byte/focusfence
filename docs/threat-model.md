# Who could read, change or fake what

**Last checked 2026-12-15 against the code of 4.6.0 and the server.** Read from the code, not a
penetration test. Focus Fence is a tool someone puts on their own phone with people they chose. It makes getting around
it visible. It doesn't make it impossible, and it doesn't defend against a determined expert holding the phone.

Background: D-023 and D-042 in [`../DECISIONS.md`](../DECISIONS.md), and the
[report page review](reviews/2026-12-10-report-page-security.md). The proof behind each promise: [`audit.md`](audit.md).

| Who | Can read | Can't read |
|---|---|---|
| **The owner** (their own phone) | Everything on it | A partner's own phone or other reports |
| **A partner** | The report: blocks, app time, sites, goals, flagged thumbnails, up to 7 days back, **including days before they joined** | The log, clear screenshots, screen text |
| **The server's operator** | Names, groups, partners' email addresses, alert lines, fixed replies, check-in times, upload sizes | Reports, thumbnails, goals, reply notes (but see below) |
| **The network** (Wi-Fi, provider) | Plain DNS lookups to the network's own server, as without the app; that the phone talks to the server | Anything sent to a server (HTTPS) |
| **Someone holding the unlocked phone** | What the owner can: logs, goals, reports they follow. The app has no lock of its own | Signing keys, which Android's keystore holds |

## The owner

- **Can turn anything off.** Partners hear about the filter, screen checks, accessibility, uninstall protection and cleared
  logs. Removing one of their own block rules is not told. Uninstalling or force-stopping shows as silence: partners hear after 60 minutes.
- **Can change their own app.** It's open source, and nothing proves to the server that a phone runs an unmodified copy.
  A modified app could report that all is well.
- **Can be their own partner** by using their own invite. Other partners are told that someone joined.
- **Can switch to another Android user or Guest**, which the app doesn't cover. Partners are told at once, and the report says for
  how long. An app in a work profile or private space isn't reported.
- **Can use another device.** Nothing here sees it.
- **Can pause blocking** (10 minutes, 2 at once per 24 hours, then the strict-mode wait). The filter keeps logging and screen checks run; partners are told only if a listed risky site opens. A site on no list is caught by screen checks alone.

## A partner

- **Their link is a password** for the encrypted report. Alone it opens nothing: each device needs the key sealed to it.
  But whoever has the link can add a device, and the owner's phone then gives it the key. The owner is notified, and the
  partner too if they use email.
- **Can keep what they saw.** After they leave or are removed the server refuses their link and the phone starts a new key.
- **Can answer an "ask a partner" request.** One yes is enough. They can't change any other setting.
- **Can approve a new phone for you** (plan 28). One partner is enough, from a device your old phone gave the report key to; the
  link alone can't. If the old phone checked in within the hour it gets an hour to stop it. Every partner is told who
  approved it. A wrong approval puts another phone in your place; it opens no earlier report, and nothing undoes it but
  inviting your partners again.

## The server's operator

Reports are safe from an operator who looks at the stored files. They are **not** safe from one who attacks their users:

- **Can serve a changed report page** that takes the key from a browser. The app shows the same page. Nothing on the phone
  can detect this.
- **Can add a partner or a device of their own**, because they hold the links and invites. The owner's phone notifies. In
  a group it only records it and tells the other partners, because the group already announced the person.
- **Can't swap a key quietly.** The phone remembers each device's key and refuses a different one (since 2026-12-15).
- **Can put another phone in your place.** Who your phone is, is the server's word. A partner sees a move only because the
  server says so.
- **Can hide, delay or invent alerts.** Alert lines aren't encrypted. The report can be withheld but not forged.
- **Can delete a phone.** It stops reading its groups, and the others are told (since 2026-12-15).

If that matters, run the server yourself: [`../server/README.md`](../server/README.md).

## The network and strangers

- Everything goes over HTTPS. What a phone says about itself is also signed, and refused after 10 minutes.
- A partner's side uses the link's secret instead of a signature.
- **Invite and group codes** are 8 characters (40 bits), last 24 hours and are rate-limited. Links are 192 bits.
- Whoever uses an invite first joins, with no approval step. The owner is told.
- **A server without an enrollment code is open**: anyone can enroll a phone until it is full. The admin page says so.
- A block-list download can only add or remove blocks. Updates must have the same signer as the installed app.

## Server limits (pass of 2026-12-15)

| What | Limit |
|---|---|
| Request body | 128 KB; 1 MB for the old batch upload. Refused before it is read |
| Report slice | 64 KB, about 340 per phone, 9 days |
| Joining and code lookups | 10 an hour per address; opening code pages 60 |
| Moving to a new phone | 10 starts an hour per address; 10 typed codes an hour per partner and per address; codes last 30 minutes |
| Enrolling | 5 an hour per address, 30 with a partner or group credential; 100 phones in all |
| Invites | 10 an hour per phone; 30 invite emails a day for the server |
| Admin sign-in | 10 tries an hour per address; 5 guesses per emailed code; 60 authenticator tries an hour per admin |
| Data folder | 2 GB, then the server refuses uploads and still serves reports |

"Per address" means a whole /64 for IPv6. Limits are in memory and start over when the server restarts.

**Fixed in this pass:** a deleted phone kept reading its group; a partner device's key could be swapped without notice; no
body limit without a proxy; code pages had no limit; emailed admin codes could be guessed without ever being sent;
authenticator tries had no overall limit; the example nginx file refused reports over 16 KB.

## Known gaps

- Removing a block rule tells no one, unless the owner set strict mode to ask a partner first.
- A new partner can open reports from up to 7 days before they joined.
- The report key is kept in the app's private storage, not in the keystore. Reading it takes a rooted phone.
- Names aren't covered by the request signature, only by HTTPS.
