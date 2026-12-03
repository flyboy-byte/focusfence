#!/usr/bin/env python3
"""Convert the record-only second model, Marqo/nsfw-image-detection-384 (Apache-2.0), to TFLite (plan 21, 6d).

    uv venv -p 3.12 v && VIRTUAL_ENV=v uv pip install "tensorflow-cpu==2.19.*" onnx onnxslim onnx2tf \
        onnx_graphsurgeon sng4onnx psutil onnxruntime tf_keras pillow
    PATH=v/bin:$PATH v/bin/python tools/convert_marqo_model.py marqo.onnx photos/ out/

marqo.onnx is the model exported to ONNX, input 1x3x384x384. photos/ holds ordinary pictures to compare on.
The model's GELUs use Erf, which plain TFLite doesn't have (it would pull in the large TF Select library), so Erf is
rewritten as Abramowitz and Stegun 7.1.26 (error under 1.5e-7). Preprocessing, from the model's published config and
used by the app (dns/VerifierInput): shorter side to 384 and a centre crop, RGB scaled to 0..1, then (x - 0.5) / 0.5. Output [1, 2], index 0 is NSFW.
Writes out/marqo_384_f16.tflite and fails unless it agrees with the ONNX original within 0.001 and has no custom op.
"""
import glob, os, shutil, subprocess, sys
import numpy as np, onnx, onnxslim, onnxruntime as ort
from onnx import helper, numpy_helper

src, photos, out = sys.argv[1], sys.argv[2], sys.argv[3]
os.makedirs(out, exist_ok=True)


def without_erf(model):
    nodes, constants = [], {}

    def const(value):
        name = f"erf_c{len(constants)}"
        constants[name] = numpy_helper.from_array(np.array(value, np.float32), name)
        return name

    for n in model.graph.node:
        if n.op_type != "Erf":
            nodes.append(n)
            continue
        x, y, i = n.input[0], n.output[0], f"{n.output[0]}_erf"

        def add(op, inputs, name):
            nodes.append(helper.make_node(op, inputs, [name]))
            return name

        # erf(x) = sign(x) * (1 - poly(t) * exp(-x^2)), t = 1 / (1 + p|x|)
        a = add("Abs", [x], i + "a")
        t = add("Div", [const(1.0), add("Add", [const(1.0), add("Mul", [const(0.3275911), a], i + "pa")], i + "d")], i + "t")
        poly = const(1.061405429)
        for k, c in enumerate((-1.453152027, 1.421413741, -0.284496736, 0.254829592)):
            poly = add("Add", [add("Mul", [poly, t], f"{i}m{k}"), const(c)], f"{i}s{k}")
        poly = add("Mul", [poly, t], i + "pt")
        e = add("Exp", [add("Neg", [add("Mul", [x, x], i + "xx")], i + "n")], i + "e")
        r = add("Sub", [const(1.0), add("Mul", [poly, e], i + "pe")], i + "r")
        nodes.append(helper.make_node("Mul", [add("Sign", [x], i + "sg"), r], [y]))
    del model.graph.node[:]
    model.graph.node.extend(nodes)
    model.graph.initializer.extend(constants.values())
    return model


fixed = os.path.abspath(os.path.join(out, "fixed.onnx"))
onnx.save(without_erf(onnxslim.slim(onnx.load(src))), fixed)
np.save(os.path.join(out, "calibration_image_sample_data_20x128x128x3_float32.npy"),
        np.random.rand(20, 128, 128, 3).astype("float32"), allow_pickle=False)
subprocess.run(["onnx2tf", "-i", fixed, "-o", "tf_out", "-n"], cwd=out, check=True, stdout=subprocess.DEVNULL)
result = os.path.join(out, "marqo_384_f16.tflite")
shutil.copy(os.path.join(out, "tf_out", "fixed_float16.tflite"), result)

import tensorflow as tf
from PIL import Image
from tensorflow.lite.python import schema_py_generated as schema

ref = ort.InferenceSession(src, providers=["CPUExecutionProvider"])


def prob(a):
    if abs(a.sum() - 1) < 1e-3 and a.min() >= 0:
        return a
    e = np.exp(a - a.max())
    return e / e.sum()


it = tf.lite.Interpreter(result)
it.allocate_tensors()
i, o = it.get_input_details()[0], it.get_output_details()[0]
paths = sorted(glob.glob(os.path.join(photos, "*.jpg")))[:20]
assert paths, "no photos to compare on"
worst = 0.0
for p in paths:
    im = Image.open(p).convert("RGB").resize((384, 384), Image.Resampling.BILINEAR)
    x = (np.asarray(im, np.float32) / 255 - 0.5) / 0.5
    a = prob(ref.run(None, {ref.get_inputs()[0].name: x.transpose(2, 0, 1)[None]})[0][0])
    it.set_tensor(i["index"], x[None])
    it.invoke()
    worst = max(worst, float(np.abs(a - prob(it.get_tensor(o["index"])[0])).max()))
codes = schema.ModelT.InitFromPackedBuf(open(result, "rb").read(), 0).operatorCodes
custom = [c.customCode for c in codes if c.customCode]
print(f"{result}: {os.path.getsize(result)} bytes, {len(paths)} photos, max difference {worst:.6f}, custom ops {custom}")
sys.exit(1 if worst >= 1e-3 or custom else 0)
