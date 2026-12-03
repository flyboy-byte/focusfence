#!/usr/bin/env python3
"""The held-out comparison from docs/reviews/2026-12-02/DETECTION.md, on scores suite.py already saved.

    compare.py WORKDIR [--all]      WORKDIR holds selection.json, base.jsonl and marqo.jsonl

Only screens with a held-out photo (bench.held_out) are counted unless --all. Policies, fixed before the first run:
current rules; verifier only; candidate and verifier; abstain (disagreement goes to quiet review). "Alert" is nudity at
the SURE bar or, in the context-free current rules, nothing else: a held finding that only repeats is quiet since plan 21.
No explicit pictures are in the set, so none of this measures what a policy misses.
"""
import collections, json, math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bench as b
import suite as s

VERIFY = 0.80  # reused from the 2026-11-30 comparison, not chosen as a setting

def levels(rec, v):
    """policy -> "alert", "quiet" or None for one screen."""
    cur = {"instant": "alert", "held": "quiet", None: None}[b.outcome(rec)]
    yes = v is not None and v >= VERIFY
    return {
        "current": cur,
        "verifier only": None if v is None else ("alert" if yes else None),
        "candidate and verifier": cur if yes else None,
        "abstain on disagreement": cur if cur is None or yes else "quiet",
    }

def wilson(k, n, z=1.96):
    if n == 0:
        return (0.0, 0.0)
    p, d = k / n, 1 + z * z / n
    c, h = p + z * z / (2 * n), z * math.sqrt(p * (1 - p) / n + z * z / (4 * n * n))
    return (100 * (c - h) / d, 100 * (c + h) / d)

def main():
    work = sys.argv[1]
    jobs = s.jobs_of(json.load(open(os.path.join(work, "selection.json"))))
    base, marqo = s.load(work, "base"), s.load(work, "marqo")
    if len(base) < len(jobs):
        sys.exit("base.jsonl is incomplete")
    count = collections.Counter()
    seen = collections.Counter()
    for i, (group, kind, ids) in enumerate(jobs):
        if "--all" not in sys.argv and not any(b.held_out(x) for x in ids):
            continue
        row = base[i]
        part = "swimwear" if group == "swim_women" else "beach" if group == "beach_surf" else "ordinary"
        rec = s.app_record(row, row, row["mob"])
        # The verifier ran on candidate screens only; a non-candidate has no score, so "verifier only" skips it.
        v = max(marqo[i]["c"]) if i in marqo else None
        seen[part] += 1
        for name, level in levels(rec, v).items():
            if level:
                count[name, part, level] += 1
    print("screens: " + ", ".join("%s %d" % kv for kv in sorted(seen.items())))
    print("%-26s %-9s %18s %8s" % ("policy", "group", "alert (95%)", "quiet"))
    for name in levels({"verdict": 0, "body": None}, None):
        for part in sorted(seen):
            a, q, n = count[name, part, "alert"], count[name, part, "quiet"], seen[part]
            lo, hi = wilson(a, n)
            print("%-26s %-9s %5d (%.2f-%.2f%%) %8d" % (name, part, a, lo, hi, q))
    print("'verifier only' counts candidate screens only. Recall on explicit pictures: unknown.")

if __name__ == "__main__":
    main()
