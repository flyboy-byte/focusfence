# Security review: the partner's report page (2026-12-10)

Scope: the server-rendered pages under `/p/`, `/j/`, `/c/`, their scripts, the app's WebView that shows them, and the
reverse proxy in front of the maintainer's server. Read from the code and the live proxy config. Not a penetration test.

## Result

No serious finding.

| Checked | State |
|---|---|
| Script injection | Report text is written with `textContent`; server HTML escapes `& < > " \'`; CSP is `default-src 'none'` with own scripts only |
| Report key in the address | Sent in the fragment (never to the server), moved to browser storage and removed from the address bar |
| Token in logs | Proxy access log off; `Referrer-Policy: no-referrer` |
| Forged form posts | Every action needs the token in the URL, which another site doesn't have |
| Framing | `frame-ancestors 'none'` and `X-Frame-Options: DENY` |
| App WebView | No JavaScript bridge, file access off, other origins open in the browser, a dead renderer can't take the app down |
| Report data caching | `/data` and `/alerts` are `no-store` |

## Fixed here

1. The report page itself (partner name, device list) had no `Cache-Control`; it is now `no-store`.
2. The WebView still allowed `content://` access; now off.

## Accepted limits

- A server operator who changes the served script can take a browser's report key (D-023, D-042). The app's WebView
  runs the same script. Only a native report view would remove this.
- A browser keeps old report keys after its owner leaves. The server then refuses the token, and the phone starts a new
  key, so an old key opens nothing new.
- A shared computer keeps the key in that browser until its site data is cleared.
