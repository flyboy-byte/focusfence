#!/usr/bin/env python3
"""Summarize a Focus Fence log export (the .zip from Logs & diagnostics → Export).

    python3 tools/analyze_logs.py focusfence-logs-20261114-1830.zip
    python3 tools/analyze_logs.py export.zip --since 2026-11-14 --csv out/
    python3 tools/analyze_logs.py export.zip --shots flagged   # each flag with the screen, address and lookups
    python3 tools/analyze_logs.py export.zip --tiers           # plan 20
    python3 tools/analyze_logs.py export.zip --detection-scorecard --since 2026-12-04T09:00:00Z

Prints the same figures as the on-phone diagnostics report, plus what only
makes sense off-device: per-hour activity, protection-coverage gaps, battery
drain per screen state, and resolver health. With --csv, also writes one CSV
per record type for spreadsheets/pandas. Standard library only.

Schema: docs/specs/event-log.md. Exit status 0 on success, 2 on unreadable input.
"""
import argparse
import bisect
import collections
import csv
import datetime as dt
import io
import json
import math
import os
import statistics
import sys
import zipfile

HOUR = 3_600_000


def load(path):
    """Returns (meta, activity_records, diag_records), each list oldest-file-first."""
    files = {}
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as z:
            for name in z.namelist():
                files[name] = z.read(name).decode("utf-8", "replace")
    elif os.path.isdir(path):
        for name in os.listdir(path):
            with open(os.path.join(path, name), encoding="utf-8", errors="replace") as f:
                files[name] = f.read()
    else:
        raise ValueError(f"{path}: not a zip or directory")

    def ordered(base):
        # base.N.jsonl is older than base.(N-1).jsonl; base.jsonl is newest.
        rotated = sorted(
            (n for n in files if n.startswith(base + ".") and n.endswith(".jsonl") and n != base + ".jsonl"),
            key=lambda n: -int(n.split(".")[1]),
        )
        return rotated + ([base + ".jsonl"] if base + ".jsonl" in files else [])

    def records(base):
        out, bad = [], 0
        for name in ordered(base):
            for line in files[name].splitlines():
                if not line.strip():
                    continue
                try:
                    rec = json.loads(line)
                except json.JSONDecodeError:
                    bad += 1  # torn final line after a kill; expected, rare
                    continue
                if isinstance(rec, dict) and isinstance(rec.get("t"), int):
                    out.append(rec)
        return out, bad

    meta = {}
    if "meta.json" in files:
        meta = json.loads(files["meta.json"].splitlines()[0])
    activity, bad_a = records("activity")
    diag, bad_d = records("diag")
    meta["_bad_lines"] = bad_a + bad_d
    return meta, activity, diag


def ts(ms):
    return dt.datetime.fromtimestamp(ms / 1000).strftime("%Y-%m-%d %H:%M:%S")


def seq_gaps(records):
    """Missing sequence numbers: lines lost (process killed before flush) or files rotated away."""
    seqs = sorted(r["seq"] for r in records if isinstance(r.get("seq"), int))
    gaps = []
    for a, b in zip(seqs, seqs[1:]):
        if b > a + 1:
            gaps.append((a, b, b - a - 1))
    return gaps


def coverage(activity, end_t):
    """Intervals where the VPN was not running, from svc/integ records."""
    events = []
    for r in activity:
        if r["type"] == "svc" and r.get("comp") == "vpn" and r.get("state") in ("start",):
            events.append((r["t"], True))
        elif r["type"] == "svc" and r.get("comp") == "vpn" and r.get("state") in (
            "stop", "revoked", "destroyed", "establish_failed"
        ):
            events.append((r["t"], False))
        elif r["type"] == "integ" and r.get("key") == "vpn":
            events.append((r["t"], r.get("value") == "running"))
        elif r["type"] == "svc" and r.get("comp") == "app" and r.get("state") == "process_start":
            events.append((r["t"], None))  # unknown until a vpn record says otherwise
    events.sort()
    gaps, down_since, state = [], None, None
    for t, up in events:
        if up is None:
            continue
        if up and down_since is not None:
            gaps.append((down_since, t))
            down_since = None
        elif not up and state is not False:
            down_since = t
        state = up
    if down_since is not None:
        gaps.append((down_since, end_t))
    return gaps


def battery(diag, max_gap=2 * HOUR):
    samples = sorted((r for r in diag if r["type"] == "bat"), key=lambda r: r["t"])
    acc = {True: [0, 0, 0], False: [0, 0, 0]}  # ms, pct, cpu
    excluded = 0
    for a, b in zip(samples, samples[1:]):
        d = b["t"] - a["t"]
        if d <= 0:
            continue
        if a["plugged"] or b["plugged"] or b["up"] < a["up"] or d > max_gap:
            excluded += d
            continue
        k = acc[bool(a["screen"])]
        k[0] += d
        k[1] += a["level"] - b["level"]
        if a.get("pid") == b.get("pid") and b["cpu"] >= a["cpu"]:
            k[2] += b["cpu"] - a["cpu"]
    return acc, excluded, len(samples)


def problems(diag):
    """Crashes, why the app stopped, and network switches: the first things to read for an app or connection bug."""
    print("\n== app & connection problems ==")
    crashes = [r for r in diag if r["type"] == "crash"]
    print(f"  crashes              {len(crashes)}")
    for r in crashes[-5:]:
        print(f"    {ts(r['t'])}  [{r.get('thread')}] {r.get('at')}")
    exits = sorted((r for r in diag if r["type"] == "exit"), key=lambda r: r["t"])
    if exits:
        c = collections.Counter(r.get("reason") for r in exits)
        print("  app stopped          " + ", ".join(f"{k}={v}" for k, v in c.most_common()))
        for r in exits[-8:]:
            print(f"    {ts(r['t'])}  {r.get('reason')} importance={r.get('importance')} rss={r.get('rss_kb', 0) // 1024} MB {r.get('note', '')}")
    changes = [r for r in diag if r["type"] == "net" and r.get("ev")]
    if changes:
        print(f"  network changes      {len(changes)}; last:")
        for r in changes[-8:]:
            print(f"    {ts(r['t'])}  {r['ev']} {r.get('tr')} validated={r.get('val')}")
    errs = [r for r in diag if r["type"] == "err"]
    for r in errs[-10:]:
        print(f"  error {ts(r['t'])}  {r.get('comp')}:{r.get('what')} {r.get('detail', '')[:120]}")


def page(r):
    """host plus the first part of the path, enough to tell a feed from a search."""
    first = str(r.get("path") or "").strip("/").split("/")[0]
    return f"{r.get('host')}/{first}"


def shots_in_context(activity, which, top):
    """What was around each picture: for telling what wrong flags have in common (shot fields since after 3.1.8)."""
    shots = [r for r in activity if r["type"] == "shot" and not r.get("same")]
    answers = {r.get("shot_t"): r.get("verdict") for r in activity if r["type"] == "rev"}
    risky = [r for r in shots if (r.get("score") or 0) >= 0.5 or r.get("flagged") or r.get("why") or r.get("held")]
    held = [r for r in shots if r.get("why") == "recheck"]
    if held:
        settled = [r for r in shots if r.get("held")]
        print(f"\n== second look: {len(held)} held, {sum(r.get('why') == 'repeat' for r in settled)} confirmed, "
              f"{sum(r.get('why') != 'repeat' for r in settled)} dropped by the next capture ==")
    print("\n== where pictures look risky (scored / risky / flagged) ==")
    where = collections.defaultdict(lambda: [0, 0, 0])
    for r in shots:
        c = where[(r.get("pkg"), r.get("win") or "-", r.get("audio") or "-")]
        c[0] += 1
        c[1] += (r.get("score") or 0) >= 0.5
        c[2] += bool(r.get("flagged"))
    for (pkg, win, audio), (n, hot, flagged) in sorted(where.items(), key=lambda kv: (-kv[1][2], -kv[1][1]))[:top]:
        if hot or flagged:
            print(f"  {n:5d} {hot:4d} {flagged:3d}  {pkg}  screen={win} audio={audio}")
    chosen = risky if which == "risky" else [r for r in shots if r.get("flagged")]
    print(f"\n== {which} pictures in context ({len(chosen)}) ==")
    times = [r["t"] for r in activity]

    def between(a, b):
        return activity[bisect.bisect_left(times, a):bisect.bisect_right(times, b)]

    for r in chosen:
        t = r["t"]
        # 3.2.2 records carry cap_t, the time a review answer points at; older ones only match approximately
        answer = answers.get(r["cap_t"]) if "cap_t" in r else next(
            (v for k, v in answers.items() if isinstance(k, int) and abs(k - t) < 5000), None)
        print(f"{ts(t)}  {r.get('pkg')}  {r.get('label')} {r.get('score') or 0:.2f}"
              f"{'  FLAGGED' if r.get('flagged') else ''}{f'  answered={answer}' if answer else ''}")
        for k in ("why", "held", "context", "win", "audio", "trigger", "body", "parts", "found_in", "parts_screen",
                  "parts_pics", "parts_sq", "regions", "site", "tier", "tier_drop", "same_frame"):
            if r.get(k) not in (None, ""):
                print(f"    {k:12} {r[k]}")
        pages = [f"{ts(x['t'])[11:]} {page(x)}" for x in between(t - 180_000, t + 30_000) if x["type"] == "url"]
        if pages:
            print("    address   " + " | ".join(pages[-4:]))
        near = [x for x in between(t - 60_000, t + 30_000) if x["type"] == "dns"]
        hosts = collections.Counter(x.get("host") for x in near if x.get("decision") == "allowed")
        if hosts:
            print("    looked up " + ", ".join(h for h, _ in hosts.most_common(8)))
        cats = collections.Counter(c for x in near for c in str(x.get("cat") or "").split(",") if c)
        if cats:
            print("    lists     " + ", ".join(f"{k}={v}" for k, v in cats.most_common()))
        terms = [str(x.get("terms")) for x in between(t - 180_000, t + 30_000) if x["type"] == "text" and x.get("terms")]
        if terms:
            print("    words     " + " | ".join(terms[-3:]))


# Plan 20 (dns/SiteTier.kt): keep these in step with the app. Bars are what a weak nudity finding must reach.
SURE = 0.60
MEDIUM_BAR = 0.40
YOUTUBE_APPS = {"com.google.android.youtube"}
MEDIUM_APPS = {"com.instagram.android", "com.facebook.katana", "com.facebook.lite", "com.zhiliaoapp.musically",
               "com.ss.android.ugc.trill"}
YOUTUBE_SITES = ("youtube.com", "youtu.be")
MEDIUM_SITES = ("instagram.com", "facebook.com", "tiktok.com")
FRESH_MS = 3 * 60_000


def under(host, sites):
    h = str(host or "").lower().strip(".")
    return any(h == x or h.endswith("." + x) for x in sites)


def finding(body):
    """("nudity"|"suggestive"|None, part, score) from a shot's `body` text."""
    b = str(body or "")
    if not b or b == "none found":
        return None, None, 0.0
    kind = "suggestive" if b.startswith("suggestive: ") else "nudity"
    part, _, pct = b.removeprefix("suggestive: ").rpartition(" ")
    try:
        return kind, part, float(pct.rstrip("%")) / 100
    except ValueError:
        return None, None, 0.0


def tiers(activity, bars):
    """
    Replays plan 20's tiers on an export: for every flag and every held finding, the tier it falls in and whether each
    candidate YouTube bar keeps it. Records from 3.4.0 carry `tier`/`site`; older ones are judged from the browser's
    last recorded address (FRESH_MS) and the package, and games can't be told apart (no category in the export).
    Dropped flags the owner answered "ok" (real) are the cost, so they are listed in full.
    """
    shots = [r for r in activity if r["type"] == "shot" and not r.get("same")]
    answers = {r.get("shot_t"): r.get("verdict") for r in activity if r["type"] == "rev"}
    urls = [r for r in activity if r["type"] == "url"]
    browsers = {r.get("pkg") for r in urls}
    rows = []
    for r in shots:
        if not (r.get("flagged") or r.get("why") or r.get("tier_drop")):
            continue
        kind, part, score = finding(r.get("body"))
        tier, site = r.get("tier"), r.get("site")
        if tier is None:
            pkg = r.get("pkg")
            if pkg in browsers:
                prior = [u for u in urls if u.get("pkg") == pkg and 0 <= r["t"] - u["t"] <= FRESH_MS]
                site = prior[-1].get("host") if prior else None
                tier = "youtube" if under(site, YOUTUBE_SITES) else "medium" if under(site, MEDIUM_SITES) else "standard"
            else:
                tier = "youtube" if pkg in YOUTUBE_APPS else "medium" if pkg in MEDIUM_APPS else "standard"
        answer = answers.get(r.get("cap_t"))
        why = r.get("why")

        def kept(bar):
            if tier == "standard" or why in ("body", "context", "strong", "persistent", "corroborated"):
                return True
            if kind == "suggestive":
                return False
            return kind == "nudity" and (score >= SURE or score >= bar)
        rows.append((r, tier, site, kind, part, score, answer, {b: kept(b if tier == "youtube" else MEDIUM_BAR) for b in bars}))
    print(f"\n== plan 20 tiers: {len(rows)} flags or held findings (YouTube bars {', '.join(map(str, bars))}; "
          f"medium {MEDIUM_BAR}) ==")
    for b in bars:
        n = collections.Counter((row[6] or "none", row[7][b]) for row in rows if row[0].get("flagged"))
        print(f"  YouTube bar {b}: flags kept {sum(v for (a, k), v in n.items() if k)}, "
              f"dropped {sum(v for (a, k), v in n.items() if not k)} "
              f"(answered wrong: {n[('wrong', False)]}, real: {n[('ok', False)]}, unanswered: {n[('none', False)]})")
    print()
    for r, tier, site, kind, part, score, answer, k in rows:
        marks = " ".join(f"{b}:{'keep' if v else 'DROP'}" for b, v in k.items())
        print(f"{ts(r['t'])}  {r.get('pkg')}  tier={tier}{f' site={site}' if site else ''}  why={r.get('why')}"
              f"{'  FLAGGED' if r.get('flagged') else ''}  {kind or '-'} {part or ''} {score:.2f}"
              f"{f'  answered={answer}' if answer else ''}  {marks}"
              f"{'  same_frame' if r.get('same_frame') else ''}{'  tier_drop' if r.get('tier_drop') else ''}")
    lost = [row for row in rows if row[6] == "ok" and not all(row[7].values())]
    if lost:
        print("\n  !! flags answered real that a bar would drop: see the rows above marked DROP with answered=ok")


def repeats(activity):
    """
    Plan 21, 6c: every flag whose reason was "repeat" (a held finding confirmed by a later one), with whether the second
    look saw the same picture and what the owner answered, to choose the repeat rule from real cases.
    """
    answers = {r.get("shot_t"): r.get("verdict") for r in activity if r["type"] == "rev"}
    shots = [r for r in activity if r["type"] == "shot" and r.get("why") == "repeat"]
    print(f"== repeat flags: {len(shots)} ==")
    count = collections.Counter()
    for r in shots:
        same = {True: "same picture", False: "different picture", None: "not recorded"}[r.get("same_frame")]
        answer = answers.get(r.get("cap_t")) or "none"
        count[(same, answer)] += 1
        print(f"{ts(r['t'])}  {r.get('pkg')}  {same}  risk={r.get('score') or 0:.2f}  body={r.get('body')}  answered={answer}")
    if count:
        print()
        for (same, answer), n in sorted(count.items()):
            print(f"  {same:18} answered {answer:6} {n}")


def detection_scorecard(activity, diag, since=None, until=None):
    """Counts only. Activity, local policy, and queue records are different observations."""
    shots = [r for r in activity if r.get("type") == "shot"]
    by_capture = collections.Counter(
        (r["cap_t"], r.get("pkg")) for r in shots if isinstance(r.get("cap_t"), int)
    )
    reviews = sorted(
        (r for r in activity if r.get("type") == "rev" and r.get("verdict") in ("ok", "wrong")),
        key=lambda r: (r["t"], r.get("seq") or 0),
    )
    answers = {(r.get("shot_t"), r.get("pkg")): r["verdict"] for r in reviews}
    matched = [answer for key, answer in answers.items() if by_capture[key] == 1]
    timings = sorted(r["ver_ms"] for r in shots if type(r.get("ver_ms")) is int and r["ver_ms"] >= 0)

    windows = [
        r for r in diag
        if r.get("type") == "perf" and type(r.get("win")) is int and r["win"] > 0
        and (since is None or r["t"] > since)
        and (until is None or r["t"] - r["win"] < until)
    ]
    full = [r for r in windows if (since is None or r["t"] - r["win"] >= since)
            and (until is None or r["t"] <= until)]
    counters = (
        "shot_req", "shot_fail", "shot_scope_skipped", "shot_scope_discarded", "shot_decode_fail",
        "shot_auto_queued", "shot_auto_fail", "shot_cpu_us", "shot_review_kept", "flag_uncertain",
        "ver_runs", "ver_fail", "ver_load_fail", "ver_cpu_us",
    )

    return {
        "activity_records": len(activity),
        "capture_records": len(shots),
        "scored_capture_records": sum(
            isinstance(r.get("score"), (int, float)) and r.get("same") is not True for r in shots
        ),
        "unchanged_capture_records": sum(r.get("same") is True for r in shots),
        "new_flag_records": sum(r.get("flagged") is True and r.get("same_scene") is not True for r in shots),
        "continued_flag_records": sum(r.get("same_scene") is True for r in shots),
        "recheck_records": sum(r.get("why") == "recheck" for r in shots),
        "verifier_unavailable_records": sum(r.get("ver_unavailable") is True for r in shots),
        "owner_reviews": {
            "matched_wrong": matched.count("wrong"),
            "matched_ok": matched.count("ok"),
            "unmatched_or_ambiguous": len(answers) - len(matched),
        },
        "verification_wall_ms": {
            "samples": len(timings),
            "p50": timings[math.ceil(len(timings) * 0.50) - 1] if timings else None,
            "p95": timings[math.ceil(len(timings) * 0.95) - 1] if timings else None,
        },
        "diagnostic_windows": {
            "included": len(full),
            "crossing_cutoff": len(windows) - len(full),
            "window_ms": sum(r["win"] for r in full),
            "counters": {k: sum(r.get(k, 0) for r in full if type(r.get(k, 0)) is int)
                         for k in counters} if full else None,
        },
    }


def timestamp_arg(value):
    try:
        return int(dt.datetime.fromisoformat(value).timestamp() * 1000)
    except (ValueError, OverflowError, OSError) as e:
        raise argparse.ArgumentTypeError("use an ISO date or timestamp") from e


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("export", help="export .zip or an unzipped directory")
    ap.add_argument("--since", type=timestamp_arg, help="include records from this ISO date or timestamp")
    ap.add_argument("--until", type=timestamp_arg, help="include records before this ISO date or timestamp")
    ap.add_argument("--detection-scorecard", action="store_true", help="write only detection counts and timing as JSON")
    ap.add_argument("--top", type=int, default=15)
    ap.add_argument("--csv", metavar="DIR", help="also write one CSV per record type")
    ap.add_argument("--shots", choices=("flagged", "risky"),
                    help="only show pictures with what was around them: flagged ones, or every risky one")
    ap.add_argument("--tiers", action="store_true", help="plan 20: replay the site tiers on every flag and held finding")
    ap.add_argument("--repeats", action="store_true", help="plan 21: list repeat flags with their second look and answer")
    ap.add_argument("--bars", default="0.4,0.5,0.6", help="YouTube bars to compare (the app uses 0.5)")
    args = ap.parse_args()

    try:
        meta, activity, diag = load(args.export)
    except (ValueError, OSError, zipfile.BadZipFile, json.JSONDecodeError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 2

    if args.since is not None and args.until is not None and args.since >= args.until:
        ap.error("--until must be later than --since")

    def in_range(record):
        return ((args.since is None or record["t"] >= args.since)
                and (args.until is None or record["t"] < args.until))

    activity = [r for r in activity if in_range(r)]
    if args.detection_scorecard:
        scorecard = detection_scorecard(activity, diag, args.since, args.until)
        scorecard["malformed_json_lines_in_export"] = meta["_bad_lines"]
        print(json.dumps(scorecard, indent=2))
        return 0
    diag = [r for r in diag if in_range(r)]

    if args.tiers:
        bars = [float(x) for x in args.bars.split(",")]
        tiers(sorted(activity, key=lambda r: r["t"]), bars)
        return 0

    if args.repeats:
        repeats(sorted(activity, key=lambda r: r["t"]))
        return 0

    if args.shots:
        shots_in_context(sorted(activity, key=lambda r: r["t"]), args.shots, args.top)
        return 0

    allr = activity + diag
    if not allr:
        print("no records")
        return 0
    t0, t1 = min(r["t"] for r in allr), max(r["t"] for r in allr)
    span_h = (t1 - t0) / HOUR

    print("== export ==")
    for k, v in meta.items():
        if k not in ("type", "t", "seq") and not k.startswith("_"):
            print(f"  {k:20} {ts(v) if k.startswith('sync_last_') and isinstance(v, int) and v else v}")
    print(f"  span                 {ts(t0)} → {ts(t1)}  ({span_h:.1f} h)")
    print(f"  records              activity={len(activity)} diag={len(diag)} unreadable_lines={meta.get('_bad_lines', 0)}")
    for name, recs in (("activity", activity), ("diag", diag)):
        gaps = seq_gaps(recs)
        lost = sum(g[2] for g in gaps)
        if gaps:
            print(f"  {name} seq gaps     {len(gaps)} gaps, {lost} lines missing (kill before flush, or rotation)")

    problems(diag)

    print("\n== protection coverage (VPN) ==")
    gaps = coverage(activity, t1)
    down = sum(b - a for a, b in gaps)
    print(f"  down {down / HOUR:.2f} h of {span_h:.1f} h  in {len(gaps)} interval(s)")
    for a, b in gaps[:20]:
        print(f"    {ts(a)} → {ts(b)}  ({(b - a) / 60000:.0f} min)")
    integ = [r for r in activity if r["type"] == "integ"]
    if integ:
        print("  integrity changes:")
        for r in integ[-25:]:
            print(f"    {ts(r['t'])}  {r['key']}={r['value']}  (was {r.get('was')})")

    print("\n== battery (sampled while a Focus Fence service ran) ==")
    acc, excluded, n = battery(diag)
    for screen in (True, False):
        ms, pct, cpu = acc[screen]
        h = ms / HOUR
        label = "screen on " if screen else "screen off"
        if h > 0:
            print(f"  {label}  {h:6.2f} h  {pct / h:5.2f} %/h device drain   {cpu / h:8.0f} ms/h app cpu")
        else:
            print(f"  {label}  no usable samples")
    print(f"  excluded {excluded / HOUR:.2f} h (charging/reboot/gaps), {n} samples")
    print("  %/h is the whole device; compare against a baseline run (tools/battery-baseline.sh).")

    saver = None
    transitions = []
    for r in sorted((r for r in diag if r["type"] == "bat"), key=lambda r: r["t"]):
        observed = r.get("power_save")
        if type(observed) is bool and observed != saver:
            transitions.append((r["t"], observed))
            saver = observed
    if transitions:
        print("  battery saver       " + " → ".join(f"{ts(at)} {'on' if on else 'off'}"
                                                       for at, on in transitions[-8:]))

    print("\n== how well it works (diag perf) ==")
    perf = [r for r in diag if r["type"] == "perf"]
    tot = collections.Counter()
    p95s = []
    for r in perf:
        for k, v in r.items():
            if k in ("seq", "t", "type", "win", "p50", "p95", "p99", "max"):
                continue
            if isinstance(v, int):
                tot[k] += v
        if isinstance(r.get("p95"), int):
            p95s.append(r["p95"])
    q = tot["q"]
    fwd, fail = tot["fwd"], tot["fwd_fail"]
    print(f"  dns queries          {q}  ({q / span_h:.0f}/h)" if span_h else f"  dns queries {q}")
    if fwd + fail:
        print(f"  forward failure      {fail / (fwd + fail):.2%}  (failovers {tot['fwd_failover']})")
    if p95s:
        print(f"  latency p95          median {statistics.median(p95s):.0f} ms, worst window {max(p95s)} ms")
    if tot["url_read"] + tot["url_miss"]:
        print(f"  url read miss        {tot['url_miss'] / (tot['url_read'] + tot['url_miss']):.1%}"
              + (f"  (bar hidden, not counted: {tot['url_hidden']})" if tot["url_hidden"] else ""))
    print(f"  a11y events          {tot['a11y_ev']}  ({tot['a11y_ev'] / span_h:.0f}/h)" if span_h else "")
    shown = ("q", "fwd", "fwd_fail", "fwd_failover", "url_read", "url_miss", "url_hidden", "a11y_ev", "http_req", "http_ms", "http_4xx", "http_5xx")
    if tot["sync_ms"]:
        shown += ("sync", "sync_fail", "sync_ms", "sync_cpu_us", "ask_poll")
    other = {k: v for k, v in tot.items() if k not in shown and not k.startswith(("http_fail_", "feed_"))}
    if other:
        print("  other counters       " + ", ".join(f"{k}={v}" for k, v in sorted(other.items())))
    errs = collections.Counter(f"{r.get('comp')}:{r.get('what')}" for r in diag if r["type"] == "err")
    if errs:
        print("  errors               " + ", ".join(f"{k}={v}" for k, v in errs.most_common()))
    # Partners and sync (2026-11-25): requests, how they fail, and why a partner's phone did or didn't show an alert.
    if tot["http_req"]:
        req = tot["http_req"]
        fails = {k[len("http_fail_"):]: v for k, v in tot.items() if k.startswith("http_fail_")}
        nfail = sum(fails.values())
        print(f"  requests             {req}" + (f" ({req / span_h:.0f}/h)" if span_h else "") +
              f", avg {tot['http_ms'] / max(1, req - nfail):.0f} ms, failed {nfail / req:.1%} {fails or ''}, "
              f"4xx {tot['http_4xx']}, 5xx {tot['http_5xx']}")
    if tot["sync_ms"]:
        print(f"  syncs                {tot['sync']} ({tot['sync_fail']} with an error), avg {tot['sync_ms'] / tot['sync']:.0f} ms, "
              f"{tot['sync_cpu_us'] / tot['sync'] / 1000:.0f} ms cpu; ask polls {tot['ask_poll']}")
    if tot["feed_read"]:
        print(f"  partner feed         reads {tot['feed_read']} (failed {tot['feed_fail']}), new {tot['feed_new']}: "
              f"shown {tot['feed_now']}, other {tot['feed_other']}, held {tot['feed_held']}, not shown {tot['feed_skip']}, "
              f"held sent {tot['feed_flush']}, links gone {tot['feed_gone']}")
    sync_errs = [r for r in diag if r["type"] == "err" and r.get("comp") == "sync"]
    if sync_errs:
        print("  sync errors          " + "; ".join(f"{r.get('what')}: {r.get('detail', '')[:60]}" for r in sync_errs[-5:]))
    notes = [r for r in diag if r["type"] == "svc" and r.get("comp") in ("notify", "partner", "link")]
    for r in notes[-6:]:
        print(f"  {r.get('comp')}/{r.get('state'):<14} {r.get('detail', '')}")
    loads = [r for r in diag if r["type"] == "svc" and r.get("comp") == "adlist"]
    if loads:
        print(f"  ad-list loads        {len(loads)}; last: {loads[-1].get('detail')}")

    print("\n== detection (activity) ==")
    dns = [r for r in activity if r["type"] == "dns"]
    dec = collections.Counter(r.get("decision") for r in dns)
    print("  dns decisions        " + ", ".join(f"{k}={v}" for k, v in dec.most_common()))
    reasons = collections.Counter(r.get("reason") for r in dns if r.get("decision") == "blocked")
    if reasons:
        print("  blocked by           " + ", ".join(f"{k}={v}" for k, v in reasons.most_common()))
    ruled = collections.Counter((r.get("rule"), r.get("mode"), r.get("decision")) for r in dns if r.get("rule"))
    if ruled:
        print("  user-rule matches:")
        for (rule, mode, d), c in ruled.most_common(args.top):
            print(f"    {c:7d}  {rule} [{mode}] {d}")
    for label, recs, key in (
        ("top blocked hosts", [r for r in dns if r.get("decision") == "blocked"], "host"),
        ("top allowed hosts", [r for r in dns if r.get("decision") == "allowed"], "host"),
        ("top browser sites", [r for r in activity if r["type"] == "url"], "host"),
    ):
        c = collections.Counter(r.get(key) for r in recs)
        if c:
            print(f"  {label}:")
            for k, v in c.most_common(args.top):
                print(f"    {v:7d}  {k}")

    # Foreground time per app from fg/bg pairs.
    fg_time = collections.Counter()
    current = {}
    for r in sorted((r for r in activity if r["type"] in ("app", "screen")), key=lambda r: r["t"]):
        if r["type"] == "app" and r["state"] == "fg":
            current = {r["pkg"]: r["t"]}
        elif r["type"] == "app" and r["state"] == "bg" and r["pkg"] in current:
            fg_time[r["pkg"]] += r["t"] - current.pop(r["pkg"])
        elif r["type"] == "screen" and r["state"] == "off":
            for pkg, start in current.items():  # normally already closed by a bg record
                fg_time[pkg] += r["t"] - start
            current = {}
    if fg_time:
        print("  foreground time by app:")
        for pkg, ms in fg_time.most_common(args.top):
            print(f"    {ms / 60000:7.1f} min  {pkg}")
    enf = collections.Counter((r.get("action"), r.get("pkg")) for r in activity if r["type"] == "enforce")
    if enf:
        print("  enforcement actions:")
        for (a, p), c in enf.most_common(args.top):
            print(f"    {c:7d}  {a} {p}")

    print("\n== activity by hour (dns lookups / app switches / urls) ==")
    hours = collections.defaultdict(lambda: [0, 0, 0])
    for r in activity:
        h = dt.datetime.fromtimestamp(r["t"] / 1000).strftime("%m-%d %H:00")
        i = {"dns": 0, "app": 1, "url": 2}.get(r["type"])
        if i is not None:
            hours[h][i] += 1
    for h in sorted(hours)[-48:]:
        d, a, u = hours[h]
        print(f"  {h}  {d:6d} {a:5d} {u:5d}")

    if args.csv:
        os.makedirs(args.csv, exist_ok=True)
        by_type = collections.defaultdict(list)
        for r in allr:
            by_type[r["type"]].append(r)
        for typ, recs in by_type.items():
            cols = sorted({k for r in recs for k in r}, key=lambda k: (k not in ("seq", "t", "type"), k))
            with open(os.path.join(args.csv, f"{typ}.csv"), "w", newline="") as f:
                w = csv.DictWriter(f, fieldnames=cols)
                w.writeheader()
                w.writerows(recs)
        print(f"\nwrote {len(by_type)} CSV files to {args.csv}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
