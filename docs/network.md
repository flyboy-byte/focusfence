# Every network connection Focus Fence can make

**Last checked 2026-12-15 against 4.5.0 plus the Connections screen.** With no partner server set up and every
switch left alone, the app opens **no connection of its own**: it only passes your phone's DNS lookups on, to your
network's DNS server or to public DNS when that is slow or down. `NetworkContactsTest` fails if the code names a host this page
doesn't, so the table can't quietly go stale.

A partner's report opens in Android's web view, which loads only that partner's server. Its own usage statistics and Safe
Browsing, which would contact Google, are turned off in the manifest.

| Connection | Host | When | Switch | Default |
|---|---|---|---|---|
| Your lookups, passed on | Your network's own DNS servers (UDP) | Filter on, every allowed lookup | none: this is the filter's job | on with the filter |
| Lookups, public DNS | `1.1.1.1` and `8.8.8.8` (DNS over HTTPS), or the resolver you chose: `family.cloudflare-dns.com`, `dns.quad9.net` | When the network's own DNS takes over 0.6 seconds or fails. Public DNS then goes first for up to 10 minutes, or until you change networks; after that the network's own is tried first again. A resolver you chose always goes first | Settings → DNS server | automatic, if needed |
| Block lists | `raw.githubusercontent.com` (HaGeZi, GPL-3.0; ads included) | Once when turned on, then weekly on Wi-Fi | Settings → Download block lists | **off** |
| Update check | `api.github.com` | On opening the app and in the background, at most every 20 minutes. Also when you tap Check now or open What's new, even with the switch off | Settings → Check for updates | **off** |
| Partners and reports | The server **you** enter or are invited to | Only once a server is set up | Partners tab | no server |
| Check it works | One made-up name (`….filter-check.invalid`), looked up like any other and answered by the filter itself | When you tap it. Only if something bypasses the filter does it reach that DNS server, which finds nothing | none | on tap |
| Update download | `github.com` | Only when you tap Update | Home banner | on tap |
| Web links | `github.com` and `flyboy-byte.github.io` (guides, source, bug forms), or your server's own page, opened in your browser | When you tap them | none | on tap |

**In the app:** Settings → Connections shows the same rows, whether each is on, and when it last happened.

**What no connection carries:** no account, no analytics, no crash reports, no advertising ID. Logs, goals, screenshots
and checks stay on the phone unless you export them or join a partner's server (reports are sealed on the phone first).

**Built in, so no download is needed:** the adult list, the ways-around-the-filter list and the three screen-check models
(`app/src/main/assets/`). `tools/update_core_lists.py` refreshes the two lists before a release.

**How to check it yourself:** run a firewall or packet logger (for example PCAPdroid) on a fresh install with the filter
on and nothing else turned on. You should see only DNS.
