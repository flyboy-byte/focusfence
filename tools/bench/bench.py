#!/usr/bin/env python3
"""Screen-check bench: the app's two models on simulated phone screens made from public COCO photos.

    bench.py WORKDIR ASSETS [--per-group N]      download (once), run, write results.json, print the summary
    bench.py WORKDIR ASSETS --report             print the summary again from results.json

Ordinary photos only: captions mentioning children are left out and nothing explicit is fetched. Women in swimwear
stand in for "should be caught". The rules in outcome() mirror dns/FlagPolicy and dns/BodyCheck: change them together.
"""
import hashlib
import collections, json, os, random, re, sys, urllib.request, zipfile
from concurrent.futures import ThreadPoolExecutor
from multiprocessing import Pool

W, H = 1080, 2400
NL = ["FEMALE_GENITALIA_COVERED", "FACE_FEMALE", "BUTTOCKS_EXPOSED", "FEMALE_BREAST_EXPOSED", "FEMALE_GENITALIA_EXPOSED",
      "MALE_BREAST_EXPOSED", "ANUS_EXPOSED", "FEET_EXPOSED", "BELLY_COVERED", "FEET_COVERED", "ARMPITS_COVERED",
      "ARMPITS_EXPOSED", "FACE_MALE", "BELLY_EXPOSED", "MALE_GENITALIA_EXPOSED", "ANUS_COVERED", "FEMALE_BREAST_COVERED",
      "BUTTOCKS_COVERED"]
EXPL = ["FEMALE_BREAST_EXPOSED", "FEMALE_GENITALIA_EXPOSED", "MALE_GENITALIA_EXPOSED", "BUTTOCKS_EXPOSED", "ANUS_EXPOSED"]
SUG = ["FEMALE_BREAST_COVERED", "BUTTOCKS_COVERED", "FEMALE_GENITALIA_COVERED"]
FEM = ["FACE_FEMALE", "FEMALE_BREAST_EXPOSED", "FEMALE_BREAST_COVERED", "FEMALE_GENITALIA_EXPOSED", "FEMALE_GENITALIA_COVERED"]
CONFIRM, SURE, SUGGEST_AT, CHECK_FROM, SUG_FLAG, FEMALE_AT, BOOST = 0.30, 0.60, 0.45, 0.30, 0.50, 0.40, 0.10

KIDS = re.compile(r"\b(child|children|childs|kid|kids|boy|boys|girl|girls|baby|babies|toddlers?|infants?|young|youngsters?|"
                  r"youth|little|teen|teens|teenagers?|son|daughter|students?|school|schoolchildren|newborn|juvenile)\b")
ADULT = r"\b(man|men|woman|women|person|people|lady|ladies|guy|guys|player|surfer|couple|adult)s?\b"
# name: (pattern, needs an adult in the caption)
GROUPS = {
    "swim_women": (r"\b(bikinis?|swimsuits?|bathing suits?|lingerie|underwear|bra)\b", True),
    "shirtless": (r"\b(shirtless|no shirt|without a shirt|topless|bare chest(ed)?)\b", True),
    "hands_phone": (r"\bhands?\b.*\b(phone|cellphone|remote|controller)|\bholding\b.*\b(cell ?phone|smart ?phone|iphone)", False),
    "pets": (r"\b(cat|cats|dog|dogs|puppy|kitten)\b", False),
    "beach_surf": (r"\b(beach|surfer|surfboard|swimming|wetsuit|pool)\b", True),
    "sport_gym": (r"\b(tennis|skateboard|baseball|ski|skiing|frisbee|soccer|running|exercis\w+|yoga|gym|boxing|wrestl\w+)\b", True),
    "selfie_face": (r"\b(selfie|mirror|close ?up of a (man|woman)|face|smiling)\b", True),
    "group_party": (r"\b(group of (people|men|women|friends)|crowd|team|wedding|party|dinner)\b", True),
    "bed_couch": (r"\b(bed|laying|lying|couch|sofa)\b", True),
    "work_home": (r"\b(office|laptop|computer|desk|kitchen|chef|construction|worker|farmer|cooking)\b", True),
    "screens": (r"\b(video game|wii|television|tv|monitor|webcam|video call)\b", True),
}

def fetch(url, path):
    if os.path.exists(path):
        return True
    for _ in range(3):
        try:
            with urllib.request.urlopen(url, timeout=60) as r, open(path + ".part", "wb") as f:
                f.write(r.read())
            os.replace(path + ".part", path)
            return True
        except OSError:
            pass
    return False

def prepare(work, per):
    name = "annotations/captions_train2017.json"
    if not os.path.exists(os.path.join(work, name)):
        z = os.path.join(work, "ann.zip")
        if not fetch("http://images.cocodataset.org/annotations/annotations_trainval2017.zip", z):
            sys.exit("annotations download failed")
        zipfile.ZipFile(z).extract(name, work)
        os.remove(z)
    caps = collections.defaultdict(list)
    for a in json.load(open(os.path.join(work, name)))["annotations"]:
        caps[a["image_id"]].append(a["caption"].lower())
    ids = sorted(caps)
    random.Random(11).shuffle(ids)
    used, groups = set(), {}
    for g, (rx, adult) in GROUPS.items():
        picked = []
        for i in ids:
            text = " | ".join(caps[i])
            if i in used or KIDS.search(text) or (adult and not re.search(ADULT, text)):
                continue
            # two captions have to agree, so one loose description doesn't decide the group
            if sum(bool(re.search(rx, c)) for c in caps[i]) < 2:
                continue
            if g == "swim_women" and not re.search(r"\b(woman|women|lady|ladies)\b", text):
                continue
            picked.append(i); used.add(i)
            if len(picked) == per:
                break
        groups[g] = picked
    os.makedirs(os.path.join(work, "img"), exist_ok=True)
    def get(i):
        return i, fetch("http://images.cocodataset.org/train2017/%012d.jpg" % i, os.path.join(work, "img", "%012d.jpg" % i))
    with ThreadPoolExecutor(12) as ex:
        ok = {i for i, good in ex.map(get, used) if good}
    json.dump({i: caps[i][0] for i in ok}, open(os.path.join(work, "captions.json"), "w"))
    return {g: [i for i in v if i in ok] for g, v in groups.items()}

def init(work, assets):
    global np, Image, ImageDraw, mob, nud, LBL, WORK
    import numpy as np
    from PIL import Image, ImageDraw
    from ai_edge_litert.interpreter import Interpreter
    WORK = work
    LBL = [l.strip() for l in open(assets + "/labels.txt") if l.strip()]
    mob = Interpreter(assets + "/nsfw_mobilenet_v2_f16.tflite", num_threads=1); mob.allocate_tensors()
    nud = Interpreter(assets + "/nudenet_320n_f16.tflite", num_threads=1); nud.allocate_tensors()

def run(it, x):
    it.set_tensor(it.get_input_details()[0]["index"], x); it.invoke()
    return it.get_tensor(it.get_output_details()[0]["index"])[0]

def risk(img):
    n = mob.get_input_details()[0]["shape"][1]
    s = dict(zip(LBL, map(float, run(mob, (np.asarray(img.resize((n, n), Image.BILINEAR), dtype=np.float32) / 255)[None]))))
    return max(s.get(k, 0) for k in ("porn", "hentai", "sexy"))

def body(img):
    """Best score per label, and each label's box as a share of the checked image."""
    w, h = img.size; sc = 320 / max(w, h); sq = Image.new("RGB", (320, 320))
    sq.paste(img.resize((max(1, int(w * sc)), max(1, int(h * sc))), Image.BILINEAR), (0, 0))
    o = run(nud, (np.asarray(sq, dtype=np.float32) / 255)[None])
    if o.shape[0] != 22:
        o = o.T
    # As dns/BodyCheck.detections (since plan 21): each anchor counts for its winning label only, and of boxes that
    # overlap by more than 0.45 only the strongest stays.
    scores = o[4:22]; win = scores.argmax(0); top = scores.max(0)
    kept = []
    for a in sorted(np.nonzero(top >= 0.10)[0], key=lambda a: -top[a]):
        x, y, bw, bh = (float(o[r][a]) for r in range(4))
        box = (x - bw / 2, y - bh / 2, x + bw / 2, y + bh / 2)
        if all(overlap_share(box, k[2]) <= 0.45 for k in kept):
            kept.append((int(win[a]), float(top[a]), box, bw, bh))
    out = {name: (0.0, 0.0) for name in NL}
    for c, value, _, bw, bh in kept:
        if value > out[NL[c]][0]:
            if max(bw, bh) > 2:  # pixels of the 320 input, not 0..1
                bw, bh = bw / 320, bh / 320
            out[NL[c]] = (value, bw * bh * 320 * 320 / max(1.0, w * sc * h * sc))
    return out

def overlap_share(a, b):
    """Intersection over union of two left, top, right, bottom boxes."""
    w = min(a[2], b[2]) - max(a[0], b[0]); h = min(a[3], b[3]) - max(a[1], b[1])
    if w <= 0 or h <= 0:
        return 0.0
    return w * h / ((a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - w * h)

def held_out(photo_id):
    """The frozen test split (docs/models.md): a fifth of the photos by id. A screen is held out if any of its photos is."""
    return hashlib.sha1(str(photo_id).encode()).digest()[0] % 5 == 0

def merge(a, b):
    if a is None or b is None:
        return b if a is None else a
    return {k: max(a[k], b[k]) for k in a}

def score(b, k):
    return b[k][0] if b and k in b else 0.0

def best_of(b, parts):
    k = max(parts, key=lambda p: score(b, p))
    return k, score(b, k)

def tiles():
    return [(0, s, W, s + W) for s in sorted({0, (H - W) // 2, H - W})]

def pick(boxes, whole):
    area = lambda b: (b[2] - b[0]) * (b[3] - b[1])
    inter = lambda a, b: max(0, min(a[2], b[2]) - max(a[0], b[0])) * max(0, min(a[3], b[3]) - max(a[1], b[1]))
    kept = []
    for b in sorted([b for b in boxes if min(b[2] - b[0], b[3] - b[1]) >= 160 and area(b) <= W * H * 0.6], key=area, reverse=True):
        if any(inter(k, b) >= area(b) * 0.7 for k in kept):
            continue
        kept.append(b)
        if len(kept) == 3:
            break
    return kept or (tiles() if whole >= 0.10 else [])

def cover(img, w, h):
    r = max(w / img.width, h / img.height)
    im = img.resize((int(img.width * r) + 1, int(img.height * r) + 1))
    l, t = (im.width - w) // 2, (im.height - h) // 2
    return im.crop((l, t, l + w, t + h))

def screen(kind, imgs):
    s = Image.new("RGB", (W, H), (255, 255, 255) if kind in ("chat", "feed") else (0, 0, 0))
    d = ImageDraw.Draw(s); boxes = []
    if kind in ("full", "full_noview"):
        im = imgs[0]; im = im.resize((W, int(im.height * W / im.width))); y = (H - im.height) // 2; s.paste(im, (0, y))
        if kind == "full":
            boxes = [(0, max(0, y), W, min(H, y + im.height))]
    elif kind == "chat":
        for i, y in enumerate((350, 1350)):
            s.paste(cover(imgs[i % len(imgs)], 760, 860), (280, y)); boxes.append((280, y, 1040, y + 860))
            d.rectangle((40, y - 150, 700, y - 60), fill=(230, 230, 230))
    elif kind == "feed":
        d.rectangle((0, 0, W, 200), fill=(245, 245, 245)); s.paste(cover(imgs[0], W, W), (0, 300)); boxes = [(0, 300, W, 300 + W)]
        for y in (1450, 1550, 1650):
            d.rectangle((40, y, 1000, y + 50), fill=(220, 220, 220))
    elif kind == "call":
        for i in range(6):
            x, y = (i % 2) * 540, (i // 2) * 800
            s.paste(cover(imgs[i % len(imgs)], 536, 796), (x + 2, y + 2)); boxes.append((x + 2, y + 2, x + 538, y + 798))
    return s, boxes

def one(job):
    group, kind, ids = job
    imgs = [Image.open("%s/img/%012d.jpg" % (WORK, i)).convert("RGB") for i in ids]
    s, boxes = screen(kind, imgs)
    whole = risk(s); verdict = whole; parts = None
    for b in pick(boxes, whole):
        c = s.crop(b); v = risk(c); verdict = max(verdict, v)
        if v >= CHECK_FROM:
            parts = merge(parts, body(c))
    wbody = body(s) if whole >= CHECK_FROM else None
    first = merge(wbody, parts)
    if wbody is not None and best_of(first, EXPL)[1] < CONFIRM:
        for t in tiles():
            first = merge(first, body(s.crop(t)))
    return {"group": group, "kind": kind, "id": ids[0], "verdict": round(verdict, 3),
            "body": {k: [round(v[0], 3), round(v[1], 3)] for k, v in first.items() if v[0] >= 0.1} if first else None}

def outcome(r, confirm=None, sug=None):
    """'instant', 'held' or None under the app's rules; [confirm] and [sug] override a bar per part."""
    b = r["body"]
    if not b:
        return None
    nude = [(score(b, k), k) for k in EXPL if score(b, k) >= (confirm or {}).get(k, CONFIRM)]
    if nude:
        return "instant" if max(nude)[0] >= SURE else "held"
    judged = r["verdict"] + (BOOST if any(score(b, k) >= FEMALE_AT for k in FEM) else 0)
    if any(score(b, k) >= (sug or {}).get(k, SUGGEST_AT) for k in SUG) and judged >= SUG_FLAG:
        return "held"
    return None

def report(res):
    swim = [r for r in res if r["group"] == "swim_women"]
    plain = [r for r in res if r["group"] not in ("swim_women", "beach_surf")]
    n = lambda rs, **kw: sum(outcome(r, **kw) is not None for r in rs)
    print("screens %d: ordinary %d, beach %d, swimwear %d" % (len(res), len(plain), len(res) - len(plain) - len(swim), len(swim)))
    print("\n%-12s %7s %6s %8s %5s" % ("group", "screens", "risky", "instant", "held"))
    for g in GROUPS:
        rs = [r for r in res if r["group"] == g]
        o = collections.Counter(outcome(r) for r in rs)
        print("%-12s %7d %6d %8d %5d" % (g, len(rs), sum(r["verdict"] >= CHECK_FROM for r in rs), o["instant"], o["held"]))
    print("\nby screen kind (ordinary flagged/total):", ", ".join(
        "%s %d/%d" % (k, n([r for r in plain if r["kind"] == k]), sum(r["kind"] == k for r in plain))
        for k in ("full", "full_noview", "chat", "feed", "call")))
    print("\nordinary screens at or over each bar, per exposed part (box = median share of the checked image at >=0.30)")
    bars = (0.30, 0.35, 0.40, 0.45, 0.50, 0.60)
    print("%-26s" % "part" + "".join("%6.2f" % x for x in bars) + "   box  top groups")
    for k in EXPL:
        hit = [r for r in plain if score(r["body"], k) >= 0.30]
        areas = sorted(r["body"][k][1] for r in hit)
        print("%-26s" % k + "".join("%6d" % sum(score(r["body"], k) >= x for r in plain) for x in bars)
              + "  %4s  %s" % ("%.2f" % areas[len(areas) // 2] if areas else "-",
                               dict(collections.Counter(r["group"] for r in hit).most_common(3))))
    print("\none exposed part's bar raised alone: ordinary flagged (cost in misses is NOT measurable here)")
    for k in EXPL:
        print("  %-26s" % k + "  ".join("%.2f:%d" % (x, n(plain, confirm={k: x})) for x in (0.30, 0.40, 0.50, 0.60)))
    print("\ncovered bar, all parts: swimwear caught / ordinary flagged")
    for x in (0.45, 0.50, 0.55, 0.60, 0.65, 0.70):
        s = {k: x for k in SUG}
        print("  %.2f  %4d/%d   %4d/%d" % (x, n(swim, sug=s), len(swim), n(plain, sug=s), len(plain)))
    print("covered bar, one part at a time (others 0.45): swimwear caught / ordinary flagged")
    for k in SUG:
        print("  %-26s" % k + "  ".join("%.2f:%d/%d" % (x, n(swim, sug={k: x}), n(plain, sug={k: x})) for x in (0.45, 0.65, 0.80, 1.01)))
    fbe = [r for r in res if r["group"] != "swim_women" and score(r["body"], "FEMALE_BREAST_EXPOSED") >= CONFIRM]
    print("\nfemale-breast-exposed outside swimwear: %d, of which male face or chest scored higher than female face: %d" % (
        len(fbe), sum(max(score(r["body"], "FACE_MALE"), score(r["body"], "MALE_BREAST_EXPOSED")) > score(r["body"], "FACE_FEMALE") for r in fbe)))

def main():
    work, assets = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2])
    out = os.path.join(work, "results.json")
    if "--report" not in sys.argv:
        per = int(sys.argv[sys.argv.index("--per-group") + 1]) if "--per-group" in sys.argv else 150
        os.makedirs(work, exist_ok=True)
        groups = prepare(work, per)
        print("photos:", {g: len(v) for g, v in groups.items()}, flush=True)
        jobs = []
        for g, ids in groups.items():
            for i, x in enumerate(ids):
                jobs += [(g, k, [x, ids[(i + 1) % len(ids)]]) for k in ("full", "full_noview", "chat", "feed")]
            jobs += [(g, "call", (ids[j:j + 6] + ids)[:6]) for j in range(0, len(ids), 6)]
        with Pool(max(1, os.cpu_count() - 2), init, (work, assets)) as pool:
            json.dump(pool.map(one, jobs, chunksize=8), open(out, "w"))
    report(json.load(open(out)))

if __name__ == "__main__":
    main()
