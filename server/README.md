# Focus Fence accountability server (prototype)

**Status: small-group server, built and tested by CI** (`./gradlew -p server test` from the repo root).
Running for a small group since 2026-11-23, after an independent security audit; not load-tested. Flat-file storage:
fine for a person or a few, not for many.

It compiles the phone's pure `app/src/main/java/app/focusfence/dns/` code too, so the server
alerts on exactly what the phone's `Digest.alertText` alerts on, and the partner web page shows
the same `Digest` the partner app does. One rule set for both ends.

## One kind of partner (plan 13; protocol 3 since 2.5.0)

Every phone being watched is enrolled with a hardware-backed P-256 key. The phone **never uploads its activity log**
(D-023): it builds the partner report on the phone, seals it with a report key only it and its partners' devices hold,
and uploads the ciphertext, plus signed alert lines and heartbeats.

**Getting a phone on.** The admin page's *People* tab makes an enrollment code and a message to send; the person pastes
it into *Partners → Join with a code* (or types the server and code under *Server*). Partners need no code.

**Adding a partner.** The owner's phone makes an invite (24 h, single use, max 5 live): an 8-character code, the same
code as a QR code of its link (`/c/CODE`), and optionally an email to the partner with a link of its own (`/j/SECRET`).
Whoever uses it first joins: in the Focus Fence app (by code, or "Open in the app" on the invite page) or in a browser.
The front page (`/`) takes a typed invite or group code, explains the two, shows the server version and protocol, and
says how partners are added; it has no sign-in and the server lists nobody. A browser that has joined reports lists them from its own storage, with a way to forget each.
- **The key never travels in a link.** The joining device makes its own P-256 key pair and sends only the public half.
  The owner's phone sees it in its next heartbeat (`seal`), seals the report key to it (ECIES, `dns/Ecies`), and posts
  the ciphertext (`/v1/seal`). While an invite is open the phone checks in every minute, so it takes about one.
- **More devices** (a laptop browser later): opening the report link on a new browser offers "Add this browser". The
  owner's phone says "Sam added a device", and Sam is emailed if they joined by email.
- **Alerts** go to the partner's app while it reads the feed (`/p/{token}/alerts`), otherwise by email when they joined
  through the emailed link (which proves the address). A browser joined by code gets the report, not alerts.
- **Removing** a partner, or a partner leaving or dropping a device, makes the phone start a new report key.

Apps at protocol level 1 (pairing mailboxes, keyed `/i/` links, email double opt-in, SMS, groups) get HTTP 426 and an <!-- docs: past -->
"update the app" message. Their partner data was deleted, not converted (`Store.migrateToV2`, at every start).

**Admin page** (`FF_ADMIN_EMAILS`): sign in with an emailed code, or with an authenticator code once one is set up.
Tabs: Overview, People (add a person: code + message), Devices (who watches whom), Activity (admin log, sessions,
your sign-in). On the box, `focusfence-server admin login-link <email>` prints a one-time sign-in link.

## Quick start: `./ff` (Docker, about 15 minutes)

`server/deploy/ff` (inside the release tarball too) sets up and looks after a Docker Compose server. It asks where the server lives, starts it, makes your first enrollment code and prints what to type on your phone. Needs Docker and `curl`; on Debian, Ubuntu and Raspberry Pi OS it offers to install Docker for you.

```sh
tar xzf focusfence-server-<version>.tar.gz && cd focusfence-server-<version>   # or: cd server/deploy in a checkout
./ff setup       # asks: a computer at home, or a rented server
./ff doctor      # any time: checks the address, certificate, clock, disk, backups and updates, in plain words
./ff backup run  # also: backup verify | backup auto on (nightly, 14 kept)
./ff update      # also: update check | update auto on (weekly; backs up first, goes back if the new one fails)
./ff admin codes add alex --uses 1    # any admin command
```

| You pick | You get | Needs |
|---|---|---|
| **A computer at home** (an old PC, a Raspberry Pi) | An address like `https://box.tailnet-name.ts.net` through Tailscale Funnel: no domain, no router settings, no open ports | A free [Tailscale](https://tailscale.com) account. Funnel is Tailscale's beta feature with a bandwidth limit they don't publish; our traffic is a few kilobytes at a time. A third party carries the connection (reports stay end-to-end encrypted). |
| **A rented server**, your domain | `https://your.domain`, certificate from Caddy | A domain and one A record. A small server costs about $5 a month from hosts such as Hetzner or DigitalOcean (prices move; check) |
| **A rented server**, free name | `https://yourname.duckdns.org` | A free [DuckDNS](https://www.duckdns.org) account and its token (used once, not saved). DuckDNS is on the Public Suffix List, so its names get their own certificate limits |
| **A rented server**, just trying | `https://1-2-3-4.sslip.io` | Nothing. Everyone using sslip.io shares one certificate allowance, so it can stop working; use it to try, not to keep |

Outside addresses the helper opens, only when you pick them: `get.docker.com` (install Docker, asked first), `tailscale.com`
(install Tailscale, asked first), `www.duckdns.org` (name update), `api.ipify.org` or `icanhazip.com` (this server's public
IP), `api.github.com` (newest server version, for `doctor` and `update`). It sends nothing about you or your partners to any of them.

The clock matters: phones sign each request and the server refuses one more than 10 minutes off, so a wrong clock looks
like "enrollment fails". `./ff doctor` checks it. Tested: the helper's whole setup, backup and verify ran against the real
image, with a stand-in for Tailscale; the update rollback, the rented-server choices and `doctor`'s failure cases run in
`test_ff.sh`. Not tested: a real Tailscale Funnel, a real DuckDNS name or a public certificate (they need accounts and a
public address).

## Start to finish (by hand)

What you need: a Linux server you can reach from the internet, a domain name pointing at it, and for email partners
either a [Resend](https://resend.com) account with that domain verified (easiest) or any SMTP account. App partners
work without email.

1. **Install** with Docker Compose or the systemd tarball (below). Set `FF_PUBLIC_URL` to your `https://` address.
2. **HTTPS:** the `https` compose profile (Caddy) or `nginx.conf.example`. The app only talks to `https://`.
3. **Check it:** `https://your.domain/healthz` answers `ok`.
4. **Connect your own phone:** create an enrollment code and paste what it prints into the app (Partners → *Join with a
   code*). systemd: `sudo ./ff-admin.sh admin codes add me --uses 1`. Docker:
   `docker compose exec server /opt/focusfence-server/bin/focusfence-server admin codes add me --uses 1`.
   Or turn on the admin page (`FF_ADMIN_EMAILS`) and use its People tab.
5. **Add a partner** from the app (Partners → *Add a partner*): they type the code or scan its QR code in their Focus
   Fence app, or open it in a browser; or you enter their email and the server sends an invite.

## Run with Docker Compose (recommended)

```sh
cd server/deploy
cp .env.example .env          # set FF_PUBLIC_URL, RESEND_API_KEY, FF_MAIL_FROM (and FF_DOMAIN for HTTPS)
docker compose up -d                    # server on 127.0.0.1:8080 only: put your own TLS proxy in front
docker compose --profile https up -d    # or let Caddy fetch a certificate for FF_DOMAIN on ports 80/443
docker compose up -d --build            # build from this checkout instead of pulling the published image
```

The image is `ghcr.io/<owner>/focusfence-server` (linux/amd64 and arm64), published with each `server-vX.Y.Z` tag
together with a tarball that includes this compose file. The container runs as a non-root user on a read-only
filesystem with all capabilities dropped; data lives in the `ff-data` volume. `GET /healthz` answers `ok` for
health checks. The Android app only talks to `https://` servers, so a real deployment needs the `https` profile
or your own TLS proxy. Whatever sits in front must send `X-Forwarded-For`, and its address must be inside
`FF_TRUSTED_PROXIES` (default: loopback, plus the private ranges in the compose file), or every client shares one
rate-limit bucket.

Back up the data volume (it holds every partner's report token and the sealed reports): `./ff backup run`, or

```sh
docker run --rm -v focusfence_ff-data:/data -v "$PWD":/backup alpine tar czf /backup/ff-data-$(date +%F).tgz -C /data .
```

Tested: the image builds, passes its health check, runs read-only as non-root, and buckets rate limits by real
client address behind a proxy on the Docker bridge. The compose file was brought up end to end from source, with
and without the `https` profile: Caddy serves HTTPS with the security headers, plain HTTP redirects, and the data
volume survives a restart. Caddy getting a real public certificate wasn't tested (it needs a public domain).

## Run with systemd (no Docker)

Each `server-vX.Y.Z` release also has a tarball with an installer. It needs a JRE 17 or newer on the host.

```sh
v=2.11.0   # the newest server-v* release: https://github.com/flyboy-byte/focusfence/releases
f=focusfence-server-$v.tar.gz
base=https://github.com/flyboy-byte/focusfence/releases/download/server-v$v
curl -fLO $base/$f && curl -fLO $base/$f.sha256
sha256sum -c $f.sha256 && tar xzf $f && cd focusfence-server-$v
sudo ./install.sh        # first run: creates the user, unit and /etc/focusfence-server/env
sudo nano /etc/focusfence-server/env
sudo systemctl start focusfence-server
```

For a later version, unpack it and run `sudo ./install.sh` again. It keeps the old copy, restarts, checks
`/healthz`, and puts the old copy back by itself if the new one doesn't come up. `sudo ./install.sh --rollback`
goes back by hand. The server listens on `127.0.0.1:8080`; `nginx.conf.example` in the tarball is a working
front end (TLS, rate limits, no access log). Admin commands: `sudo ./ff-admin.sh admin codes list`.

Tested in a Debian 12 container: first install, upgrade, a broken upgrade rolled back automatically, and a manual
rollback.

## Run from source

```sh
# from the repo root
FF_PUBLIC_URL=https://ff.example.com RESEND_API_KEY=... FF_MAIL_FROM=reports@example.com \
  ./gradlew -p server run
# no RESEND_API_KEY → emails print to stdout
```

| Env | Default | |
|---|---|---|
| `FF_PUBLIC_URL` | `http://localhost:8080` | Base for links in emails and invites |
| `FF_HOST` | `0.0.0.0` | Address to bind. Use `127.0.0.1` behind a proxy on the same host |
| `FF_PORT` | `8080` | |
| `FF_TRUSTED_PROXIES` | loopback | Comma list of IPs / IPv4 CIDRs allowed to set `X-Forwarded-For` |
| `FF_MAX_DEVICES`, `FF_MAX_DATA_MB` | `100`, `2048` | Hard bounds on enrolled phones and data |
| `FF_DATA_DIR` | `./data` | Flat-file store |
| `FF_STALE_MINUTES` | `60` | Silence before "phone went silent" (phones check in about every 15 min). Partners get it by app or email, and a "checking in again" message when the phone is back. |
| `FF_ANDROID_PACKAGE` | `com.flyboybyte.focusfence` (before server 2.7.2: `app.focusfence.accountable`) | The app the invite page's "Open in the app" button opens; only a fork with its own app id changes it |
| `FF_ENROLL_TOKEN` | — | Optional bootstrap enroll code; more codes come from `admin codes` |
| `FF_ADMIN_EMAILS` | — | Comma list. Turns on the admin page for these addresses; off when empty. Sign in with an emailed code, or with an authenticator code once one is set up (Activity tab): either one, not both |
| `RESEND_API_KEY`, `FF_MAIL_FROM` | — | Email via Resend (preferred) |
| `FF_SMTP_HOST`, `FF_SMTP_PORT`, `FF_SMTP_USER`, `FF_SMTP_PASSWORD`, `FF_SMTP_TLS` | —, `587`, —, —, `starttls` | Email over plain SMTP instead (Gmail app password, Fastmail, your own server), used only when no Resend key is set. `FF_SMTP_TLS`: `starttls`, `ssl` (port 465) or `none` (a local relay only) |

Put it behind HTTPS (Caddy or nginx). Android blocks plain-HTTP connections from the app by
default, so the phone can only talk to an `https://` server.

Existing enrollment-code storage must be readable. If it is damaged or inaccessible, the server returns
HTTP 503 for enrollment that depends on it, and code-management writes preserve the damaged file.
Restore a known-good copy before issuing or redeeming codes.

## Endpoints

Device requests are signed (`action|deviceId|t|extra`, ECDSA P-256) and must be within 10 minutes
of server time.

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/version` | Protocol level, oldest app level served, server version (no auth) |
| POST | `/v1/enroll` | Register a device key → `deviceId`. Needs `X-FF-Enroll` when codes are on |
| POST | `/v1/invites` | Signed (extra: the email, or empty). New invite → code, QR link; with `email`, the address is emailed a link |
| POST | `/v1/invites/cancel` | Signed. Cancel an open invite |
| POST | `/v1/groups/create`, `/code`, `/join`, `/leave`, `/list`, `/level`, `/key`, `/rename` | Signed. Plan 14 groups: up to 6 phones that all see each other, made as partner pairs both ways. `/key` sends a member's device key for one pair |
| POST | `/v1/name` | Signed. Sets the phone's own name (40 characters); partner entries and group lists that are this phone follow. 10 renames a day with `/v1/groups/rename`. Names are readable on the server like the others |
| POST | `/v1/move/offer`, `/status`, `/confirm`, `/stop` | Signed by the phone being replaced: a 30-minute code, what claimed it, the change itself, and stopping one a partner approved. |
| POST | `/v1/move/start`, `/v1/move/result` | The new phone: claims a code or gets one, then asks how it went (signed by its key). |
| POST | `/p/{token}/move/check`, `/approve` | A partner's device approves a new phone by opening a number sealed to its key. |
| POST | `/v1/codes/lookup` | Unsigned, rate-limited. Says whether a code is a group's (name, members) or a partner invite |
| POST | `/v1/partners/list` | Signed. Partners with their devices (and whether each has the current key), open invites |
| POST | `/v1/partners/unlink` | Signed. Remove a partner — **they are emailed** if they have email; their app finds the link gone |
| POST | `/v1/seal` | Signed. The report key sealed to one partner device (ciphertext only) |
| POST | `/v1/heartbeat` | Signed liveness; sends the report key's id, gets owner notices, devices to seal, open invites, ask answers |
| POST | `/v1/alerts`, `/v1/reports`, `/v1/unlock/ask` | Signed alert lines, sealed report slices, ask a partner |
| POST | `/v1/batches` | Signed batch from older apps: checked for alerts in memory, never stored |
| POST | `/v1/join` | A partner's device uses an invite (`code` or `link`) with its public key → its report link |
| GET | `/c/{code}`, `/j/{secret}` | The invite pages (QR link, emailed link): join in this browser, or open the app |
| GET | `/p/{token}` | Partner's private report page |
| GET | `/p/{token}/data` | The sealed report slices (ciphertext) the page opens |
| GET | `/p/{token}/key?d=ID` | That device's sealed copy of the report key, once the owner's phone has sent it |
| GET | `/p/{token}/alerts?after=T&d=ID` | What partners have been told, plus `online` and this partner's alert choices; partners' apps poll it |
| POST | `/p/{token}/replies` | A partner's reply: a fixed kind, what it answers, and a note sealed in their browser (D-047); 30 a day |
| POST | `/p/{token}/oops` | A script error on the report page: kind and place only, written to the partner journal |
| POST | `/p/{token}/devices`, `/devices/{id}/remove`, `/prefs`, `/unlock/{id}`, `/leave` | Add or remove a device, alert choices, answer an ask, leave |

## Not done

- Flat files; backups are yours (copy the data directory or volume).
- Join rate-limiting is per client IP, in memory; behind a reverse proxy it needs the real IP.
- Report tokens are kept in the clear (so alert emails can link to the report).

## Queued email

Pending partner emails recheck the recipient and current email-backup settings before sending. If quiet hours
started while a message was waiting, the outbox holds it until those hours end or the message expires.
Important only suppresses housekeeping still waiting in the outbox. Older entries without saved priority
keep their original delivery behavior. After a switch to Daily, waiting
housekeeping moves to the daily message. Account notices, such as the notice of a partner removal, follow their own delivery rules.

### Alert receipts

Protocol 3 phones save one pending batch locally before sending it. The server records the phone's
ordered cursor with the numbered partner-feed entries, held lines, and pending mail. Retrying a batch
after a lost response resumes pending delivery without adding another feed event. Distinct cursors
can carry the same text. Mail still uses the provider's at-least-once delivery semantics.

Deploy the server before the Android update to enable durable receipts. Protocol 2 clients and servers
can still exchange alerts on the existing path, where a lost response can produce a duplicate.

## Backups

Everything is in the data folder (`FF_DATA_DIR`); copy it whole. With the Docker helper, `./ff backup run` does it, `./ff backup auto on` does it nightly and keeps 14, and `./ff backup verify` runs the check below on the newest. Check a copy before relying on it:
`focusfence-server admin verify-backup /path/to/copy`. The structural check exits with `0` on success,
`1` for a missing, empty or unreadable backup, and `2` for incorrect arguments. It reads the copy without changing it.

Restore the copy to an isolated server first and verify that a test partner can open an encrypted report.
Before serving traffic from an older copy, reconcile partner and device removals and enrollment-code revocations
made after the backup. The copy contains the access records from its snapshot. For a production restore, stop the
service, place the reconciled copy at `FF_DATA_DIR` with service-user ownership, and start the service.


On a server with the restore access preflight, run
`focusfence-server admin verify-restore-access <staged-restore> <current-authority>` before enabling traffic.
Supply independent copies of the staged restore and the latest authoritative data directory from the same
deployment. Stop writes while taking the authoritative copy. The command reads both directories, prints
only categories and counts, and exits with `1` for unreadable data or access that could be restored.
Exit `0` means the staged grants are within the supplied copy. Freshness and provenance of the copy
remain the operator's responsibility. With no trustworthy post-backup authority, keep the restored
instance isolated.

Keep mail disabled while inspecting restored outbox jobs and held notifications. Review the service's
deployment configuration separately, including bootstrap enrollment and administrator allowlists.
