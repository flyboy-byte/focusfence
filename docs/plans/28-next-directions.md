# Plan 28: after 4.3 (scoped 2026-12-14, not built)

Order (2026-12-15): after [plan 29](29-easier-everywhere.md) D to F, partners on a new phone, then the longer wait, then
F-Droid ([plan 11](11-fdroid.md)). **Decided** marks the
maintainer's picks. **Proposed** marks a default the maintainer hasn't chosen.

## 1. F-Droid

See plan 11's 2026-12-14 section.

## 2. Keep partners on a new phone (about 2–3 days, server release, a PR)

**Decided:** with the old phone lost, a partner can approve the move by entering a code shown on the new phone.
Groups move automatically.

A new install is a new device: `DeviceKey` can't leave the keystore, and partners, invites and groups hang off the old
device id on the server.

### What a move changes on the server

| Record | Change |
|---|---|
| Old `Device`: `partners`, `invites`, `ownerName`, partner choices | copied to the new device; `rotateKey` set, so the new phone seals a fresh report key (existing path) |
| Other devices' `Partner.memberDeviceId` and `enrolledDeviceId` naming the old id (group pairs, a partner's own phone) | repointed to the new id |
| `Group.members` | old id replaced |
| Old `Device` | marked moved: no "phone went silent", no uploads accepted |
| Alert cursor and hash chain | the new device starts its own |

Partners get one notice ("moved to a new phone") in place of "went silent" and "joined". Reports the old phone sealed
stay readable to whoever could already read them.

### Proof

- **Old phone works:** it signs the move with its `DeviceKey`, naming the new phone's public key (code shown on the new
  phone). Moves who watches this phone and the reports it follows.
- **Old phone gone:** the new phone shows a code; one partner types it and approves, from their app or report page.
  - **Proposed:** the approval is signed with that partner's registered device key, not just the report link, which
    anyone with the email could open.
  - **Proposed:** refused while the old phone has checked in within the last hour.
  - **Proposed:** every other partner is told who approved it.
  - **Proposed:** moves only who watches this phone. Reports it followed are joined again, so one approval never hands
    out other people's reports.

What a wrong approval costs: another phone takes the owner's place (partners believe they still follow the owner) and
the real phone drops off. It does not open earlier reports, whose key stays on the old phone.

### The new phone's own reading

`sync/PartnerKey` is wrapped by a keystore key and is lost too. A move by the old phone adds the new phone's partner
key to each followed pair and returns the report tokens; those owners' phones seal to it at their next sync.

### Files, tests

Server `Store.kt`, `Main.kt`, `Groups.kt`, `Alerts.kt`; app `sync/Api.kt`, `SyncWorker.kt`, `SyncStore.kt`,
`Accountability.kt`, a "Moving to a new phone" entry on Partners, the report page's approval. Raise the protocol level
and keep older apps served. Tests in the style of `PartnerFlowTest`: both proofs, a wrong code, a used code, an old
phone still checking in, a group member, an older app. A `DECISIONS.md` entry comes before the code.

## 3. A longer wait (about half a day)

**Decided:** no lockdown.

**Proposed:** the strict-mode wait is the owner's choice of 10 minutes (default), 30 minutes or 1 hour; nothing longer.
The 15-minute window stays.

- `dns/StrictLock.state` and the request take the wait as a value; `data/StrictStore` keeps it.
- A longer wait applies at once. A shorter one waits out the current wait, and partners are told.
- A request already running keeps the wait it started with.
- A partner can still skip the wait; uninstall stays possible (D-012).
- Text that says "10 minutes": `UnlockAsk`'s message, `strict_mode_timer`, `setup_row_strict`, `onb_strict_body`, the
  help pages. Check `UnlockReadyReceiver` after a reboot.
- Unit tests for each length. A new decision extends D-012.

## Later: settings export (about half a day)

Not decided. What would go in a file: block rules and blocked apps, allow list, block-list choices, apps that skip the
filter, block notices, DNS server, screen-check settings and watched apps, logging choices, strict mode and guard
levels, theme, goals. Never PINs, keys, partners or logs.

It saves less setup than it sounds: Android's own permissions (VPN, accessibility, usage access, screenshots, device
admin, battery) have to be granted again whatever the file holds. **Proposed:** after the partner move, separate from
it, and import only on a fresh install, so a looser file can't get round strict mode.
