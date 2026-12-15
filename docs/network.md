# Every network connection Focus Fence can make

**Last checked 2026-12-15 against 4.4.0 plus the built-in lists change.** With no partner server set up and every
switch left alone, the app opens **no connection of its own**: it only passes your phone's DNS lookups on to your
network's DNS server, as the phone would have done anyway. `NetworkContactsTest` fails if the code names a host this page
doesn't, so the table can't quietly go stale.

| Connection | Host | When | Switch | Default |
|---|---|---|---|---|
| Your lookups, passed on | Your network's own DNS servers (UDP) | Filter on, every allowed lookup | none: this is the filter's job | on with the filter |
| Lookups, if the network's DNS fails | `1.1.1.1` and `8.8.8.8` (DNS over HTTPS), or the resolver you chose: `family.cloudflare-dns.com`, `dns.quad9.net` | Only after the network's own DNS didn't answer | Settings → DNS server | automatic fallback |
| "Check it works" | One made-up name (`….filter-check.invalid`), looked up like any other and answered by the filter itself | When you tap it. Only if something bypasses the filter does it reach that DNS server, which finds nothing | none | on tap |
| Full block lists | `raw.githubusercontent.com` (HaGeZi, GPL-3.0) | Once when turned on, then weekly on Wi-Fi | Settings → Download full block lists | **off** |
| Ad list | `raw.githubusercontent.com` (StevenBlack) | When you turn the ad list on or tap update | Settings → Ad list | **off** |
| Update check | `api.github.com` | On opening the app, at most every 20 minutes | Settings → Check for updates | **off** |
| Update download | `github.com` | Only when you tap Update | Home banner | on tap |
| Partners and reports | The server **you** enter or are invited to | Only once a server is set up | Partners tab | no server |
| Web links | GitHub issues and the setup guide, opened in your browser | When you tap them | none | on tap |

**What no connection carries:** no account, no analytics, no crash reports, no advertising ID. Logs, goals, screenshots
and checks stay on the phone unless you export them or join a partner's server (reports are sealed on the phone first).

**Built in, so no download is needed:** the adult list, the ways-around-the-filter list and the three screen-check models
(`app/src/main/assets/`). `tools/update_core_lists.py` refreshes the two lists before a release.

**How to check it yourself:** run a firewall or packet logger (for example PCAPdroid) on a fresh install with the filter
on and nothing else turned on. You should see only DNS.
