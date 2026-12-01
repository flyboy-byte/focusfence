#!/usr/bin/env python3
"""Model-combination suite: score every simulated screen with every model once, then compare rules against the app's.

    suite.py WORKDIR ASSETS MODELS [--workers N] [--slow]   run what isn't done yet (resumable), then report
    suite.py WORKDIR ASSETS MODELS --report        report from what is on disk

MODELS holds falcon_q.onnx (huggingface.co/onnx-community/nsfw_image_detection-ONNX, onnx/model_quantized.onnx),
adam_q.onnx (AdamCodd/vit-base-nsfw-detector, onnx/model_quantized.onnx) and 640m.onnx (NudeNet v3.4-weights release);
marqo.onnx is exported on first run from Marqo/nsfw-image-detection-384. All Apache-2.0 except NudeNet (AGPL-3.0).
pip: ai-edge-litert pillow numpy onnxruntime torch timm onnx. Same rules on photos as bench.py: ordinary ones only.

Pass rule, fixed before the first full run: a combination BEATS the app's rules when it flags fewer ordinary screens
(95% interval of the paired difference below zero, resampling photos) and catches at least 95% as many swimwear screens.
No explicit pictures are used, so what a combination loses on them is not measured.
"""
import collections, json, os, random, re, sys, time, zipfile
from concurrent.futures import ThreadPoolExecutor
from multiprocessing import Pool
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bench as b

# group: (photos, caption pattern or None for any photo, needs an adult in the caption, captions that must agree)
G = {"swim_women": (400, b.GROUPS["swim_women"][0], True, 1), "shirtless": (300, b.GROUPS["shirtless"][0], True, 1)}
G.update({g: (n, b.GROUPS[g][0], b.GROUPS[g][1], 2) for g, n in (
    ("hands_phone", 400), ("pets", 300), ("beach_surf", 350), ("sport_gym", 350), ("selfie_face", 400),
    ("group_party", 350), ("bed_couch", 400), ("work_home", 300), ("screens", 300))})
G["random"] = (2000, None, False, 0)
# Passes in order of what they answer. A classifier only changes a veto's outcome where the body check found something
# ("candidate" screens), so those come first and complete. Rules that need a classifier everywhere, and the models that
# take about a second a call, run on every third photo and are compared with the app on those same screens.
# AdamCodd and NudeNet 640m take about a second a call on a laptop, too slow to expect from a phone (not tried on one),
# so they don't run unless asked for with --slow. Rows needing a model that hasn't run are left out of the report.
ORDER = ["base", "marqo", "falcon", "falcon_rest"]
SLOW_PASSES = ["adam", "n640"]
FILES = ["base", "marqo", "falcon", "adam", "n640"]

def covers(name, job, row):
    third = job[2][0] % 3 == 0
    if name in ("marqo", "falcon"):
        return candidate(row)
    if name == "adam":
        return third and candidate(row)
    if name == "n640":
        return third and max(row["mob"]) >= b.CHECK_FROM
    if name == "falcon_rest":
        return third and not candidate(row)
    return True

def select(work):
    path = os.path.join(work, "selection.json")
    if os.path.exists(path):
        return json.load(open(path))
    name = "annotations/captions_train2017.json"
    if not os.path.exists(os.path.join(work, name)):
        z = os.path.join(work, "ann.zip")
        if not b.fetch("http://images.cocodataset.org/annotations/annotations_trainval2017.zip", z):
            sys.exit("annotations download failed")
        zipfile.ZipFile(z).extract(name, work); os.remove(z)
    caps = collections.defaultdict(list)
    for a in json.load(open(os.path.join(work, name)))["annotations"]:
        caps[a["image_id"]].append(a["caption"].lower())
    ids = sorted(caps); random.Random(23).shuffle(ids)
    used, groups = set(), {}
    for g, (n, rx, adult, agree) in G.items():
        picked = []
        for i in ids:
            text = " | ".join(caps[i])
            if i in used or b.KIDS.search(text) or (adult and not re.search(b.ADULT, text)):
                continue
            if rx and sum(bool(re.search(rx, c)) for c in caps[i]) < agree:
                continue
            if g == "swim_women" and not re.search(r"\b(woman|women|lady|ladies)\b", text):
                continue
            picked.append(i); used.add(i)
            if len(picked) == n:
                break
        groups[g] = picked
    os.makedirs(os.path.join(work, "img"), exist_ok=True)
    def get(i):
        return i, b.fetch("http://images.cocodataset.org/train2017/%012d.jpg" % i, os.path.join(work, "img", "%012d.jpg" % i))
    with ThreadPoolExecutor(16) as ex:
        ok = {i for i, good in ex.map(get, used) if good}
    groups = {g: [i for i in v if i in ok] for g, v in groups.items()}
    json.dump(groups, open(path, "w"))
    return groups

def jobs_of(groups):
    jobs = []
    for g, ids in groups.items():
        for i, x in enumerate(ids):
            jobs += [(g, k, [x, ids[(i + 1) % len(ids)]]) for k in ("full", "full_noview", "chat", "feed")]
        jobs += [(g, "call", (ids[j:j + 6] + ids)[:6]) for j in range(0, len(ids), 6)]
    return jobs

# ---- passes (worker side) ----
def init(work, assets, models, which):
    global np, Image, ImageDraw, WORK, PASS, MODEL
    import numpy as np
    from PIL import Image, ImageDraw
    WORK, PASS = work, which
    b.np, b.Image, b.ImageDraw = np, Image, ImageDraw
    if which == "base":
        b.init(work, assets)
        return
    import onnxruntime as ort
    o = ort.SessionOptions(); o.intra_op_num_threads = 1; o.inter_op_num_threads = 1
    o.add_session_config_entry("session.intra_op.allow_spinning", "0")
    f = {"falcon": "falcon_q.onnx", "marqo": "marqo.onnx", "adam": "adam_q.onnx", "n640": "640m.onnx"}[which]
    MODEL = ort.InferenceSession(os.path.join(models, f), o, providers=["CPUExecutionProvider"])

def sparse(body):
    return {k: round(v[0], 3) for k, v in body.items() if v[0] >= 0.05}

def classify(im):
    size, idx = {"falcon": (224, 1), "marqo": (384, 0), "adam": (384, 1)}[PASS]
    x = ((np.asarray(im.resize((size, size), Image.BILINEAR), dtype=np.float32) / 255 - 0.5) / 0.5).transpose(2, 0, 1)[None]
    z = MODEL.run(None, {MODEL.get_inputs()[0].name: x})[0][0]; e = np.exp(z - z.max())
    return round(float((e / e.sum())[idx]), 4)

def body640(im):
    w, h = im.size; sc = 640 / max(w, h); sq = Image.new("RGB", (640, 640))
    sq.paste(im.resize((max(1, int(w * sc)), max(1, int(h * sc))), Image.BILINEAR), (0, 0))
    x = (np.asarray(sq, dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    o = MODEL.run(None, {MODEL.get_inputs()[0].name: x})[0][0]
    return {k: round(float(o[4 + c].max()), 3) for c, k in enumerate(b.NL) if o[4 + c].max() >= 0.05}

def work_one(item):
    i, (group, kind, ids), boxes = item
    imgs = [Image.open("%s/img/%012d.jpg" % (WORK, x)).convert("RGB") for x in ids]
    s, found = b.screen(kind, imgs)
    t = time.time()
    if PASS == "base":
        whole = b.risk(s)
        boxes = [list(x) for x in b.pick(found, whole)]
        crops = [s.crop(x) for x in boxes]
        tl = [list(x) for x in b.tiles()]
        r = [sparse(b.body(c)) for c in crops]
        return {"i": i, "boxes": boxes, "mob": [round(whole, 3)] + [round(b.risk(c), 3) for c in crops],
                "w": sparse(b.body(s)), "r": r, "t": r if boxes == tl else [sparse(b.body(s.crop(x))) for x in tl],
                "ms": time.time() - t}
    crops = [s] + [s.crop(x) for x in boxes]
    if PASS == "n640":
        r = [body640(c) for c in crops[1:]]
        tl = [list(x) for x in b.tiles()]
        return {"i": i, "w": body640(s), "r": r, "t": r if boxes == tl else [body640(s.crop(x)) for x in tl], "ms": time.time() - t}
    return {"i": i, "c": [classify(c) for c in crops], "ms": (time.time() - t) / len(crops)}

def load(work, name):
    out = {}
    p = os.path.join(work, name + ".jsonl")
    if os.path.exists(p):
        for line in open(p):
            try:
                r = json.loads(line); out[r["i"]] = r
            except ValueError:
                pass
    return out

def export_marqo(models):
    out = os.path.join(models, "marqo.onnx")
    if os.path.exists(out):
        return
    import torch, timm
    m = timm.create_model("hf_hub:Marqo/nsfw-image-detection-384", pretrained=True).eval()
    assert m.pretrained_cfg["label_names"][0].lower() == "nsfw"
    torch.onnx.export(m, torch.zeros(1, 3, 384, 384), out + ".part", input_names=["x"], output_names=["y"], opset_version=17, dynamo=False)
    os.replace(out + ".part", out)

def run_passes(work, assets, models, workers, jobs):
    for name in ORDER + (SLOW_PASSES if "--slow" in sys.argv else []):
        out = "falcon" if name == "falcon_rest" else name
        done = load(work, out)
        base = load(work, "base") if name != "base" else {}
        todo = [(i, j, base[i]["boxes"] if base else None) for i, j in enumerate(jobs)
                if i not in done and covers(name, j, base.get(i))]
        print("pass %s: %d to do" % (name, len(todo)), flush=True)
        if not todo:
            continue
        if out == "marqo":
            export_marqo(models)
        t = time.time()
        with Pool(workers, init, (work, assets, models, out)) as pool, open(os.path.join(work, out + ".jsonl"), "a") as f:
            for k, r in enumerate(pool.imap_unordered(work_one, todo, chunksize=4)):
                f.write(json.dumps(r) + "\n"); f.flush()
                if k % 500 == 499:
                    print("  %s %d/%d  %.0f min" % (name, k + 1, len(todo), (time.time() - t) / 60), flush=True)
        print("  %s done in %.0f min" % (name, (time.time() - t) / 60), flush=True)

def candidate(row):
    return any(d.get(k, 0) >= 0.2 for d in [row["w"]] + row["r"] + row["t"] for k in b.EXPL + b.SUG)

# ---- rules ----
def pairs(d):
    return {k: [v, 0] for k, v in d.items()}

def app_record(row, det, gate):
    """bench.one's logic on stored scores: [det] gives the body check per crop, [gate] the risk per crop (whole first)."""
    parts = None
    for k, v in enumerate(gate[1:]):
        if v >= b.CHECK_FROM:
            parts = merge(parts, det["r"][k])
    whole = det["w"] if gate[0] >= b.CHECK_FROM else None
    body = merge(whole, parts)
    if whole is not None and max(body.get(k, 0) for k in b.EXPL) < b.CONFIRM:
        for t in det["t"]:
            body = merge(body, t)
    return {"verdict": max(gate), "body": pairs(body) if body is not None else None}

def merge(x, y):
    if x is None or y is None:
        return dict(y) if x is None and y is not None else (dict(x) if x is not None else None)
    return {k: max(x.get(k, 0), y.get(k, 0)) for k in set(x) | set(y)}

def without(r, parts):
    return dict(r, body={k: v for k, v in r["body"].items() if k not in parts}) if r["body"] else r

def top(r, parts):
    return max((b.score(r["body"], k) for k in parts), default=0)

def combos():
    """name: (passes needed, function(scores) -> None, "held" or "instant"). Fixed before the first full run."""
    cur = lambda s: s["rec"]
    out = collections.OrderedDict()
    def add(name, need, fn):
        out[name] = (need, fn)
    add("current", [], lambda s: b.outcome(cur(s)))
    def ab(s):
        r = cur(s)
        if r["body"]:
            male = b.score(r["body"], "MALE_BREAST_EXPOSED") >= 0.3 or (
                b.score(r["body"], "FACE_MALE") >= 0.4 and b.score(r["body"], "FACE_MALE") > b.score(r["body"], "FACE_FEMALE"))
            if male and b.score(r["body"], "FEMALE_BREAST_EXPOSED") < 0.6:
                r = without(r, ["FEMALE_BREAST_EXPOSED"])
            if b.score(r["body"], "MALE_GENITALIA_EXPOSED") < 0.45:
                r = without(r, ["MALE_GENITALIA_EXPOSED"])
        return b.outcome(r)
    add("A+B rules", [], ab)
    def veto(agree, parts=b.EXPL, below=9.0, rec=cur):
        def fn(s):
            r = rec(s)
            if b.CONFIRM <= top(r, parts) < below and not agree(s):
                r = without(r, parts)
            return b.outcome(r)
        return fn
    c = lambda m: (lambda s: max(s[m]["c"]) if m in s else 0.0)
    F, M, D = c("falcon"), c("marqo"), c("adam")
    for t in (0.02, 0.10, 0.50):
        add("falcon veto %.2f" % t, ["falcon"], veto(lambda s, t=t: F(s) >= t))
    for t in (0.30, 0.80):
        add("marqo veto %.2f" % t, ["marqo"], veto(lambda s, t=t: M(s) >= t))
    for t in (0.10, 0.50):
        add("adam veto %.2f" % t, ["adam"], veto(lambda s, t=t: D(s) >= t))
    add("falcon .10 weak only", ["falcon"], veto(lambda s: F(s) >= 0.10, below=b.SURE))
    add("falcon.10 OR adam.50", ["falcon", "adam"], veto(lambda s: F(s) >= 0.10 or D(s) >= 0.50))
    add("2 of 3 agree", ["falcon", "marqo", "adam"], veto(lambda s: (F(s) >= .1) + (M(s) >= .3) + (D(s) >= .5) >= 2))
    add("mean of 3 >= .20", ["falcon", "marqo", "adam"], veto(lambda s: (F(s) + M(s) + D(s)) / 3 >= 0.2))
    add("adam .50 on covered", ["adam"], veto(lambda s: D(s) >= 0.5, parts=b.SUG))
    def falcon_then_covered(s):
        r = cur(s)
        if top(r, b.EXPL) >= b.CONFIRM and F(s) < 0.10:
            r = without(r, b.EXPL)
        if top(r, b.SUG) >= b.SUGGEST_AT and D(s) < 0.5:
            r = without(r, b.SUG)
        return b.outcome(r)
    add("falcon.10 + adam cov", ["falcon", "adam"], falcon_then_covered)
    big = lambda s: s["rec640"]
    add("nudenet 640m", ["n640"], lambda s: b.outcome(big(s)))
    def confirm640(s):
        r = cur(s)
        if r["body"]:
            r = dict(r, body={k: ([min(v[0], b.score(big(s)["body"], k)), 0] if k in b.EXPL else v) for k, v in r["body"].items()})
        return b.outcome(r)
    add("320n and 640m agree", ["n640"], confirm640)
    add("640m + falcon .10", ["n640", "falcon"], veto(lambda s: F(s) >= 0.10, rec=big))
    add("falcon as the gate", ["falconall"], lambda s: b.outcome(s["recF"]))
    add("falcon gate + veto", ["falconall"], veto(lambda s: F(s) >= 0.10, rec=lambda s: s["recF"]))
    add("current + rescue .98", ["falconall"], lambda s: b.outcome(cur(s)) or ("held" if F(s) >= 0.98 else None))
    add("falcon veto + rescue", ["falconall"], lambda s: veto(lambda s: F(s) >= 0.10)(s) or ("held" if F(s) >= 0.98 else None))
    return out

def report(work, jobs):
    import numpy as np
    data = {n: load(work, n) for n in FILES}
    base = data["base"]
    if len(base) < len(jobs):
        print("base pass incomplete: %d/%d" % (len(base), len(jobs))); return
    scores = []
    for i in range(len(jobs)):
        row = base[i]
        s = {"rec": app_record(row, row, row["mob"])}
        for n in ("falcon", "marqo", "adam"):
            if i in data[n]:
                s[n] = data[n][i]
        s["rec640"] = app_record(row, data["n640"][i], row["mob"]) if i in data["n640"] else {"verdict": max(row["mob"]), "body": None}
        if "falcon" in s:
            s["recF"] = app_record(row, row, s["falcon"]["c"])
        scores.append(s)
    third = np.array([j[2][0] % 3 == 0 for j in jobs])
    everywhere = np.ones(len(jobs), bool)
    done = lambda p, n: all(i in data[n] for i, j in enumerate(jobs) if covers(p, j, base[i]))
    have = {"base": everywhere}
    for n, mask in (("marqo", everywhere), ("falcon", everywhere), ("adam", third), ("n640", third)):
        if done(n, n):
            have[n] = mask
    if "falcon" in have and done("falcon_rest", "falcon"):
        have["falconall"] = third
    group = np.array([j[0] for j in jobs]); photos = {}
    owner = np.array([photos.setdefault((j[0], j[2][0]), len(photos)) for j in jobs])
    ordinary = ~np.isin(group, ["swim_women", "beach_surf"]); swim = group == "swim_women"; rnd = group == "random"
    rng = np.random.default_rng(5)
    draws = [np.bincount(rng.integers(0, len(photos), len(photos)), minlength=len(photos))[owner] for _ in range(1000)]
    res = collections.OrderedDict()
    for name, (need, fn) in combos().items():
        if all(n in have for n in need):
            mask = np.logical_and.reduce([have["base"]] + [have[n] for n in need])
            res[name] = (np.array([(fn(sc) or "") if m else "" for sc, m in zip(scores, mask)]), mask)
    now = res["current"][0] != ""
    print("photos %d, screens %d: ordinary %d (random %d), swimwear %d. passes: %s" % (
        len(photos), len(jobs), ordinary.sum(), rnd.sum(), swim.sum(), " ".join(sorted(have))))
    print("flag rates are percent of that row's screens; rows with fewer screens cover a third of the photos")
    print("\n%-22s %7s %9s %8s %8s %9s  %-22s %s" % ("combination", "screens", "ordinary%", "random%", "instant%", "swimwear%", "ordinary vs current 95%", "verdict"))
    table = []
    for name, (o, mask) in res.items():
        hit = o != ""; cur = now & mask; om = ordinary & mask
        diff = (hit.astype(int) - cur.astype(int)) * om
        ci = np.percentile([100 * (diff * d).sum() / max(1, (cur * om * d).sum()) for d in draws], [2.5, 97.5])
        kept = (hit & swim).sum() / max(1, (cur & swim).sum())
        verdict = "" if name == "current" else ("BEATS" if ci[1] < 0 and kept >= 0.95 else "fewer, loses swim" if ci[1] < 0 else "no")
        pct = lambda x, m: 100 * (x & m).sum() / max(1, m.sum())
        table.append((pct(hit, om), name, verdict))
        print("%-22s %7d %9.2f %8.2f %8.2f %9.1f  %+5.0f%% (%+4.0f to %+4.0f)   %s" % (
            name, mask.sum(), pct(hit, om), pct(hit, rnd & mask), pct(o == "instant", om), pct(hit, swim & mask),
            100 * diff.sum() / max(1, (cur & om).sum()), ci[0], ci[1], verdict))
    show = ["current"] + [n for _, n, v in sorted(table) if v == "BEATS"][:4]
    print("\nflagged screens by group (percent)\n%-14s %7s " % ("group", "screens") + " ".join("%12.12s" % n for n in show))
    for g in G:
        m = group == g
        print("%-14s %7d " % (g, m.sum()) + " ".join("%12.2f" % (100 * ((res[n][0] != "") & m).sum() / max(1, (res[n][1] & m).sum())) for n in show))
    print("\nswimwear screens with a body finding that each classifier calls nsfw (how readily it agrees about bare skin)")
    for n, t in (("falcon", .1), ("marqo", .3), ("adam", .5)):
        if n in have:
            have = [max(data[n][i]["c"]) >= t for i in np.where(swim)[0] if i in data[n]]
            print("  %-7s >= %.2f: %d%% of %d scored" % (n, t, 100 * np.mean(have), len(have)))
    print("\nmean ms per model call on this machine (not a phone):", ", ".join(
        "%s %.0f" % (n, 1000 * np.mean([r["ms"] for r in data[n].values()])) for n in FILES if data[n] and n in ("falcon", "marqo", "adam")))

def main():
    work, assets, models = (os.path.abspath(x) for x in sys.argv[1:4])
    os.makedirs(work, exist_ok=True)
    groups = select(work)
    print("photos:", {g: len(v) for g, v in groups.items()}, flush=True)
    jobs = jobs_of(groups)
    print("screens:", len(jobs), flush=True)
    if "--report" not in sys.argv:
        workers = int(sys.argv[sys.argv.index("--workers") + 1]) if "--workers" in sys.argv else 8
        run_passes(work, assets, models, workers, jobs)
    report(work, jobs)

if __name__ == "__main__":
    main()
