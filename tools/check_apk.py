#!/usr/bin/env python3
"""Fail when a signed APK carries anything in its signing block besides signatures.

    tools/check_apk.py app.apk

Android's build tools can add a list of the app's dependencies there, encrypted so that only Google can read it. F-Droid
refuses such an APK, and nobody else can check it. app/build.gradle.kts turns it off (dependenciesInfo); this proves it.
Standard library only, because release.yml runs it in the job that holds the signing key.
"""
import struct
import sys

MAGIC = b"APK Sig Block 42"
SIGNATURES = {0x7109871A: "v2", 0xF05368C0: "v3", 0x1B93AD61: "v3.1"}
PADDING = 0x42726577
KNOWN_EXTRAS = {0x504B4453: "dependency metadata, readable only by Google", 0x2146444E: "Google Play metadata"}


def block_ids(data):
    """The ids in the APK Signing Block, in order; empty when there is no block."""
    end = data.rfind(b"PK\x05\x06")
    if end < 0:
        raise ValueError("not an APK: no zip directory")
    directory = struct.unpack_from("<I", data, end + 16)[0]
    if directory < 32 or data[directory - 16:directory] != MAGIC:
        return []
    size = struct.unpack_from("<Q", data, directory - 24)[0]
    at, stop = directory - size, directory - 24
    ids = []
    while at < stop:
        length, block = struct.unpack_from("<QI", data, at)
        if length < 4:
            raise ValueError("damaged signing block")
        ids.append(block)
        at += 8 + length
    return ids


def problems(data):
    ids = block_ids(data)
    found = [f"extra signing block 0x{i:08x} ({KNOWN_EXTRAS.get(i, 'unknown')})"
             for i in ids if i not in SIGNATURES and i != PADDING]
    if not any(i in SIGNATURES for i in ids):
        found.append("no v2 or v3 signature")
    return found


def main(argv):
    if len(argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    with open(argv[1], "rb") as f:
        data = f.read()
    found = problems(data)
    for p in found:
        print(f"apk: {p}", file=sys.stderr)
    if not found:
        print("apk: only signatures in the signing block (" + ", ".join(SIGNATURES[i] for i in block_ids(data) if i in SIGNATURES) + ")")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
