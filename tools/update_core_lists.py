#!/usr/bin/env python3
"""Refresh the two block lists built into the app (app/src/main/assets/lists/).

They are HaGeZi's `nsfw` and `doh-vpn-proxy-bypass` lists (GPL-3.0, compatible with this project's AGPL-3.0), the same
files `dns/Categories` downloads when list downloads are on. Run before a release, review the diff, commit.
"""
import pathlib, sys, urllib.request

RAW = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard"
OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/lists"
LISTS = {"adult.txt": "nsfw-onlydomains.txt", "bypass.txt": "doh-vpn-proxy-bypass-onlydomains.txt"}

for name, remote in LISTS.items():
    data = urllib.request.urlopen(f"{RAW}/{remote}", timeout=60).read()
    entries = [l for l in data.decode().splitlines() if l and not l.startswith("#")]
    if len(entries) < 1000:
        sys.exit(f"{remote}: only {len(entries)} entries, not writing")
    (OUT / name).write_bytes(data)
    print(f"{name}: {len(entries)} entries")
