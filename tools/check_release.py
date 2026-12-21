#!/usr/bin/env python3
"""Fail when the version, its release notes, the changelog and STATE.md disagree (plan 21, R17).

    tools/check_release.py
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def read(path):
    return (ROOT / path).read_text(encoding="utf-8")


def main():
    version = re.search(r'versionName\s*=\s*"([^"]+)"', read("app/build.gradle.kts")).group(1)
    short = version.split("-")[0]
    problems = []
    if not (ROOT / f"docs/releases/{short}.md").exists() and not (ROOT / "docs/releases/NEXT.md").exists():
        problems.append(f"no docs/releases/{short}.md (or NEXT.md)")
    top = re.search(r"^## (\S+)", read("CHANGELOG.md"), re.M)
    if not top or top.group(1) != f"v{version}":
        problems.append(f"CHANGELOG.md starts with {top.group(1) if top else 'nothing'}, not v{version}")
    # F-Droid (D-058): a changelog for this version code, and the build settings its byte comparison depends on.
    gradle = read("app/build.gradle.kts")
    code = re.search(r"versionCode\s*=\s*(\d+)", gradle).group(1)
    if not (ROOT / f"fastlane/metadata/android/en-US/changelogs/{code}.txt").exists():
        problems.append(f"no fastlane/metadata/android/en-US/changelogs/{code}.txt")
    if "vcsInfo.include = false" not in gradle:
        problems.append("app/build.gradle.kts lost vcsInfo.include = false (F-Droid's build would differ from ours)")
    if 'apk="focus-fence-accountable-${{ github.ref_name }}.apk"' not in read(".github/workflows/release.yml"):
        problems.append("release.yml no longer names the APK focus-fence-accountable-<tag>.apk (the recipe's Binaries URL)")
    row = re.search(r"^\| Latest release \|.*$", read("STATE.md"), re.M)
    if not row or f"v{version}" not in row.group(0):
        problems.append(f"STATE.md's \"Latest release\" row doesn't name v{version}")
    for p in problems:
        print(f"release: {p}", file=sys.stderr)
    if not problems:
        print(f"release: v{version} agrees")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
