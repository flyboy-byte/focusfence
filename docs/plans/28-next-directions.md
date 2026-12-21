# Plan 28: after 4.6 (scoped 2026-12-14; section 2 built and released in 4.7.0; section 3 not built)

Order (2026-12-15): partners on a new phone, then the longer wait, then F-Droid ([plan 11](11-fdroid.md)).
**Decided** marks the maintainer's picks. **Proposed** marks a default the maintainer hasn't chosen.

## 1. F-Droid

See plan 11's 2026-12-14 section.

## 2. Keep partners on a new phone (two PRs, server release first)

**Decided** (maintainer): with the old phone lost, a partner can
approve the move by entering a code shown on the new phone, and groups move. The rest
was proposed by Claude and accepted as suggested (2026-12-15, D-054). **Built 2026-12-15 (server #219, app #220); released in app 4.7.0 and server 2.10.0.**

### The idea: keep the id, change the key

The server knows a phone by an id and a public key. The private key can't leave the old phone, but the id can stay: a
move puts the new phone's public key on the existing record. The first draft copied everything to a new id instead.

| | Same id, new key | New id (first draft) |
|---|---|---|
| Partners, groups, report links, who a partner's own phone is | nothing changes | rewritten on every device and group that names the old id |
| Earlier reports | still open for whoever holds their key: each is sealed to the id (`ReportSeal.aad`) | can't be attached to the new id |
| Report key | the new phone makes one; the next check-in's `keyId` differs, so the server asks for it to be sealed to everyone (today's path) | same |

What the server resets on that record: `alertCursor`, `alertFingerprint`, `expectedNextSeq`, `lastHash`,
`unlockRequest`, open invites, `staleAlerted`. The cursor matters most: it only rises, and the new phone's log starts
near zero, so without the reset its alerts would be accepted and dropped in silence.

### What people see

**Old phone works**
1. Old phone: Partners → Moving to a new phone. It shows a QR code and an 8-character code, good for 30 minutes.
2. New phone: "I'm moving from another phone" at first run or on Partners. Scan it.
3. Both show the same 4 digits. The old phone asks "Move to Pixel 9?". Tap Move.
4. Partners get one line: "Alex moved to a new phone (Pixel 9)", then what is on and off there.

**Old phone lost**
1. New phone: "My old phone is gone". It needs the server's address, which is in any partner's report link. It shows a code.
2. The person gives the code to one partner, by voice or in person.
3. That partner opens the report, "Approve a new phone", types the code, and sees the new phone's model and **when the old
   phone last checked in** before tapping Approve.
4. Every partner is told who approved it.

### Proof

- **Old phone works:** it signs the move with its `DeviceKey`, naming the new public key. Behind the same strict-mode
  wait as leaving the server: otherwise moving partners to a spare phone would be a way round the wait.
- **Old phone lost:** the report link alone is not enough, since anyone with the alert email has it. The first draft had
  the partner's device sign. **It can't:** browsers hold a key that only decrypts (`report.js`, ECDH, `deriveBits`), and
  can't be given a signing key after the fact. Instead the server encrypts a random number to that device's key
  (`Ecies`, with its own label) and the device sends it back. This works with every partner device that exists today.
  - The device must already hold the report key (`sealed`). A device added after the old phone is gone never gets
    one, so a stolen link can't be turned into an approval.
  - Any partner who can read the report may approve, group members included. One is enough.
  - **If the old phone checked in within the last hour,** the move waits an hour and the old phone gets a notice with
    **Stop this**. It isn't refused, because a phone with a broken screen keeps checking in. Otherwise it's immediate.
  - Codes are stored hashed, work once, last 30 minutes, and wrong tries are limited per partner and per address.

What a wrong approval costs: another phone takes the owner's place and the real one drops off, with every partner told who
approved. It opens no earlier report. There is no undo: the owner removes the partners and invites them again.

### Reports this phone follows

The server can't list them: it links a phone to the report it enrolled with and to its groups, not to others it joined
later, and some may be on other servers.

- **Old phone works:** it seals its own list (server, link, name) and its `SealPins` to a key the new phone made for
  this move. The server relays the ciphertext once and deletes it. The new phone adds itself to each report with the existing
  `/p/{token}/devices`, then removes the old phone. Each owner is told, as today. With 4 devices already, the old one goes first.
- **Old phone lost:** group members' reports come along, because groups move: each of those pairs gets a new link and no
  device, which makes the server ask the new phone for a key (`Groups.pending`), and those members' phones start a new
  report key. So the new phone reads only what comes after, and the lost one reads nothing more. Reports followed by invite
  are joined again. The new phone has no pins, so it trusts the partner keys the server lists, as a new install does.

### The old phone afterwards

The server keeps the replaced public key only to recognise it. A request signed with it gets today's "unknown device"
answer plus `moved`. Apps up to 4.6.0 then drop their enrollment as they already do; newer ones say "Your partners moved to
another phone" and who approved it. Its filter keeps running.

### Edges

- The new phone already has partners or a group of its own: refused, with the reason. An enrollment nobody follows is replaced.
- Only new endpoints, so the protocol level stays 3 (as in D-049), not raised as the first draft said. With an older server the
  app says the server needs updating.
- The new phone sets its notice counter to the server's, or it would show every old notice again.
- Restoring a server backup from before a move brings the old key back, and the new phone is refused: move again.
  `RestoreAccessCheck` and the restore notes say so.
- The server allows 10 joins an hour from one address, so a phone that follows more than 10 reports finishes at a later sync.
- A move to a different server isn't covered.
- Settings, goals, block rules and logs don't move.

### Build order

| Step | What | Lands |
|---|---|---|
| 1 | `DECISIONS.md` D-054; pure `dns/PhoneMove` (codes, the 4 digits, states, wording, messages to sign) with tests | PR 1 |
| 2 | Server `Moves.kt`: start, look up, approve, stop, status, the sealed list; key swap and resets in `Store` in one device write; report page approval; `docs/threat-model.md`, `docs/audit.md` | PR 1 |
| 3 | Server 2.10.0 released and deployed | on the maintainer's word |
| 4 | App: `sync/PhoneMove`, both screens, approval on a partner's phone, the "moved" message, first-run entry, gallery pictures | PR 2 |

**Server tests** (style of `PartnerFlowTest`): both proofs; wrong, used and expired code; link without the device's
key; a device that never got the report key; the hour's wait and Stop; a group member approving; group pairs re-keyed; the first
alert after a move arriving although its cursor is lower; old reports still served; the old key refused; a 4.6.0 app's
requests unchanged.

Time: about an hour and a half of Claude's, with CI and the server image build.

## 3. A longer wait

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
