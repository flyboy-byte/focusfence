# Plan 32: running a server should take minutes, not an evening

**2026-12-27:** steps 1 to 5 are released (server 2.11.0); step 6 is the only part open.

**Status:** steps 1 to 4 built 2026-12-21 on branch `ff-installer` (PR; not yet in a server release): `server/deploy/ff` (`setup`, `doctor`, `backup`, `update`, `admin`), `test_ff.sh`, the guide in `server/README.md` and the site. Step 5's matrix and step 6 are not done. Scoped the same day. The maintainer chose the direction (D-059); items marked *pick* are
proposed (Claude) and can change.

**Why:** partners need a Focus Fence server and there is no default one (by design). Today that means a rented Linux
machine, a domain you buy, HTTPS wired by hand, and an env file. That is the real wall between the app and the people
it is for. The aim: someone who has never run a server can have one working, and their phone connected, in about 15
minutes, on a machine at home or a rented one, with no domain to buy.

**Decided (D-059, the maintainer, 2026-12-21):** one installer for both a home computer and a rented server; the project
never hosts a server for people; the guide may name a few outside services with the reason. **No app changes while the F-Droid
review is open (2026-12-21):** steps 1 to 5 touch only `server/`, installer scripts and docs. App work (step 6, scan-to-connect
and an in-app guide) is wanted, but waits and goes on its own branch, never on `main`, until the listing is merged.

## What a person sees, end to end

1. Opens "Run a server" on the project's website and picks: **a computer at home** (an old PC or a Raspberry Pi), **a
   rented server**, or **a friend already runs one** (then step 2 is skipped; they ask for a code).
2. Runs one command. It asks at most three things and checks each answer before moving on.
3. Gets a screen of plain words: "Your server is running at https://… . Scan this code with Focus Fence (Partners →
   I have a server), or type these two lines." Then, "To add a partner, open the app and tap Add a partner."
4. Later, one command tells them whether everything is still healthy, and they never have to remember to back up or
   update.

## The pieces

| # | Piece | What it does | Size (Claude, hands-on) |
|---|---|---|---|
| ~~1~~ | **`ff setup`, built** (was `ff-setup`) (one script, checked download like `install.sh`) | Finds Docker (or offers to install it), asks "home or rented?", picks the web address path below, writes `.env`, starts the compose stack, waits for `/healthz`, prints the connect text and a QR code. Runs again safely. | about 1 day |
| ~~2~~ | **`ff doctor`, built** | Plain-language checks, each with the fix: address resolves to this machine, HTTPS certificate valid and its days left, the port is reachable, **clock correct** (phones sign requests within 10 minutes of server time, so a wrong clock looks like "enrollment fails"), disk space, last backup age, newer server version, a test email. | half a day |
| ~~3~~ | **Upkeep that happens by itself, built** (cron lines; nightly backup kept 14 days, weekly update) | Daily backup with retention, checked with the existing `verify-backup`; an opt-in weekly update that pulls the new image, checks health and goes back by itself if it fails (as `install.sh` already does for systemd). | half a day |
| ~~4~~ | **The guide, built**: a page per path (`server-home.html`, `server-rented.html`, `server-friend.html`, with what a host can see) and a troubleshooting table on `server.html`. Real output is pasted only for the home path's setup (from the real image); the rented path's certificate step is described, not shown, because it needs a public address | One page per path, at most ten steps each, with the real output to expect. A troubleshooting table in the person's words ("The app says it can't reach the server"). A "Running it for a friend" page that says what a host can and can't see (who and when, never the reports). | about 1 day |
| ~~5~~ | **Test matrix in CI, built** (`.github/workflows/server-helper.yml`, runs when `server/deploy/` changes): `test_ff.sh` inside Debian 12, Debian 13 and Ubuntu 24.04; `e2e_ff.sh` (real Docker, the published image, a stand-in Tailscale: setup, code, backup, verify, doctor) on x86-64 and on an arm64 runner, which is what a Raspberry Pi runs. The web-address step against a local certificate authority is not covered | The installer runs end to end in containers: Debian 12 and 13, Ubuntu 24.04, an arm64 image (Raspberry Pi). The web-address step is tested against a local certificate authority, since CI has no public domain. | half a day |
| 6 | *Later, on a branch* **in the app**: scan-to-connect and "Set up a server" | The installer's QR carries the server address and a one-use code; the app scans it. A guide opens from Partners. Branch `app-next`; merges only after F-Droid has merged the listing, then ships as a normal release (D-058). Until then the installer prints the two lines to type, which the app already accepts. | after 1 to 5 |

## The web address, the hard part (what we verified 2026-12-21)

The app only talks to `https://`. A free, working address is the whole difficulty.

| Path | Needs | Verdict |
|---|---|---|
| **Own domain** (about $10 a year) on a rented server; Caddy gets the certificate | A domain and one DNS record | Most reliable. Offered, never required. |
| **Free subdomain, DuckDNS** on a rented server | A free account and a token, once | **Pick for "rented, no domain".** DuckDNS is on the Public Suffix List, so each name has its own Let's Encrypt limits. |
| **Tailscale Funnel** on a home computer | A free Tailscale account | **Pick for "home".** No open ports, no router settings; the address looks like `host.tailnet.ts.net`. Cost: it is a third party in the path and Funnel is labelled beta, with a bandwidth limit that isn't published. Our traffic is a few kilobytes a minute, so the limit shouldn't matter, but it is the one dependency a home setup can't avoid. |
| `sslip.io` / `nip.io` (the server's IP as its name) | Nothing | **Not as the default.** Neither is on the Public Suffix List (checked 2026-12-21), so every user shares one Let's Encrypt limit. Fine to try in a minute, fragile to rely on. |
| Cloudflare quick tunnels | Nothing | **No.** The address changes every time, and phones keep the old one. |
| Port forwarding at home | Router access, a changing home IP | **No.** Too fragile for the people this is for. |

Rented servers: the guide names one or two hosts and a rough monthly cost, as examples. Prices and stock move (one big
host raised prices in June 2026 and had limited stock afterwards), so it says "about $5 a month, check the page" and
keeps the figure out of any test.

## Not doing

- Hosting for people (D-059).
- Accounts, a dashboard on our side, or any call home from the server. The installer fetches releases from GitHub and
  nothing else; the guide says so.
- Changing what the server stores or the protocol. This plan is packaging, checks and words.
- A graphical installer. A phone-first path (a server the phone sets up) is out of scope.

## Open questions (none block steps 1 to 3)

| # | Question | Default if unasked |
|---|---|---|
| 1 | A real end-to-end test needs a public address. Which subdomain of the maintainer's domain may a throwaway test server use? (The production box and its web server stay untouched.) | Use a DuckDNS name made for the test. |
| 2 | Should the installer ever install Docker for the person? | Yes on Debian/Ubuntu/Raspberry Pi OS from Docker's own script, after asking. |
| 3 | Should upkeep (updates) be on by default? | Backups on, updates off until chosen: a server that changes by itself is a surprise. |
| 4 | Email: keep it optional and out of the first run? App partners need none. | Skipped in the first run; the installer says how to add it later. |

## Done when

- A person who has never used a server follows the home path with a Raspberry Pi or an old laptop and ends with a phone
  connected, in 15 minutes, with `doctor` all green. (The maintainer tries it; nothing replaces that.)
- The installer passes the CI matrix; `doctor` has a test for each check's bad case.
- The guide's three paths each have the real output pasted in, and no step needs a command not shown.
