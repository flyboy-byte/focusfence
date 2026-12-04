#!/usr/bin/env python3
"""Writes the NudeNet parity fixture for BodyCheckParityTest: random model outputs and what NudeNet v3's own
_postprocess (winning class per anchor, cv2.dnn.NMSBoxes at 0.25 / 0.45) keeps from them. Needs numpy, opencv-python.

    nudenet_parity.py OUT.txt

Format, one case per three lines: anchor count; the outputs; kept "label:score" pairs, best first.
"""
import json, sys
import cv2, numpy as np

LABELS = 18
SIZE = 320.0

def reference(out, anchors):
    rows = out.reshape(4 + LABELS, anchors).T
    boxes, scores, ids = [], [], []
    for r in rows:
        cs = r[4:]; m = float(np.amax(cs))
        if m < 0.2:
            continue
        x, y, w, h = (float(v) for v in r[:4])
        x, y = x - w / 2, y - h / 2
        x = max(0, min(x, SIZE)); y = max(0, min(y, SIZE))
        w = min(w, SIZE - x); h = min(h, SIZE - y)
        boxes.append([x, y, w, h]); scores.append(m); ids.append(int(np.argmax(cs)))
    keep = cv2.dnn.NMSBoxes(boxes, scores, 0.25, 0.45)
    return sorted(([ids[i], round(scores[i], 5)] for i in np.array(keep).flatten()), key=lambda d: -d[1])

def main():
    rng = np.random.default_rng(20261203)
    cases = []
    for _ in range(12):
        anchors = 80
        out = np.zeros((4 + LABELS, anchors), np.float32)
        centers = rng.uniform(-20, 340, (6, 2))
        for a in range(anchors):
            cx, cy = centers[rng.integers(6)] + rng.normal(0, 18, 2)
            out[0, a], out[1, a] = cx, cy
            out[2, a], out[3, a] = rng.uniform(10, 140, 2)
            out[4:, a] = rng.uniform(0, 0.15, LABELS)
            out[4 + rng.integers(LABELS), a] = rng.uniform(0, 0.95)
        flat = out.flatten()
        cases.append({"anchors": anchors, "out": [round(float(v), 4) for v in flat],
                      "kept": reference(np.array([round(float(v), 4) for v in flat], np.float32), anchors)})
    with open(sys.argv[1], "w") as f:
        f.write("# NudeNet v3 _postprocess with OpenCV %s; regenerate with tools/bench/nudenet_parity.py\n" % cv2.__version__)
        for c in cases:
            f.write("%d\n%s\n%s\n" % (c["anchors"], " ".join("%g" % v for v in c["out"]),
                                         " ".join("%d:%.5f" % (i, s) for i, s in c["kept"])))

if __name__ == "__main__":
    main()
