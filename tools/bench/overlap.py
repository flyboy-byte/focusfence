"""Which swimwear screens leading setups keep, on the third of photos every model scored. Run from the repo root after
suite.py --slow. Post-hoc: written after the first results, unlike the pass rule in suite.py."""
import sys, io, contextlib
sys.dont_write_bytecode = True
sys.path.insert(0, 'tools/bench'); import suite as s, numpy as np
b = s.b; W = '.bench/w'
J = s.jobs_of(s.select(W)); D = {n: s.load(W, n) for n in s.FILES}
C = s.combos(); rows = {}
names = ["current", "A+B rules", "640m + falcon .10", "nudenet 640m", "falcon veto 0.10"]
res = {n: {} for n in names + ["audit: held need 640m+falcon", "audit: held need falcon"]}
for i, j in enumerate(J):
    if j[2][0] % 3: continue
    r = D["base"][i]
    sc = {"rec": s.app_record(r, r, r["mob"])}
    for m in ("falcon", "adam", "marqo"):
        if i in D[m]: sc[m] = D[m][i]
    sc["rec640"] = s.app_record(r, D["n640"][i], r["mob"]) if i in D["n640"] else {"verdict": max(r["mob"]), "body": None}
    for n in names: res[n][i] = C[n][1](sc)
    cur = res["current"][i]
    for n, src in (("audit: held need 640m+falcon", "640m + falcon .10"), ("audit: held need falcon", "falcon veto 0.10")):
        res[n][i] = cur if cur == "instant" else (cur if cur and res[src][i] else None)
idx = list(res["current"])
sw = [i for i in idx if J[i][0] == "swim_women"]; od = [i for i in idx if J[i][0] not in ("swim_women", "beach_surf")]
cs = {i for i in sw if res["current"][i]}; co = {i for i in od if res["current"][i]}
print("same third of photos: swimwear screens %d from %d photos; ordinary %d" % (len(sw), len({J[i][2][0] for i in sw if J[i][1] != 'call'}), len(od)))
print("%-30s %9s %14s %12s %10s" % ("setup", "ordinary", "swim: current's", "swim: new", "total swim"))
for n, r in res.items():
    hs = {i for i in sw if r[i]}; ho = {i for i in od if r[i]}
    print("%-30s %9d %10d/%d %12d %10d" % (n, len(ho), len(hs & cs), len(cs), len(hs - cs), len(hs)))
