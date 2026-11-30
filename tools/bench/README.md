# Detection bench (public photos)

Runs the app's two bundled models (`app/src/main/assets/classifier/`) the way `monitor/ScreenCapture` does on
simulated phone screens (picture full screen with and without a picture view, chat bubbles, a feed post, a six-tile
video call) built from public COCO photos of adults. Captions mentioning children are excluded. No explicit images are
used, so it measures false flags; swimwear photos stand in for what should be caught. Nothing it downloads belongs in git.

```sh
W=$(mktemp -d); cd "$W"
curl -LO http://images.cocodataset.org/annotations/annotations_trainval2017.zip
unzip annotations_trainval2017.zip annotations/captions_val2017.json annotations/captions_train2017.json
uv venv -p 3.12 venv && VIRTUAL_ENV=venv uv pip install ai-edge-litert pillow numpy
python3 -I ~/projects/focusfence/tools/bench/select_coco.py "$W"     # groups.json, ids.txt
mkdir img && (cd img && xargs -P8 -I{} curl -sSfo {}.jpg http://images.cocodataset.org/val2017/{}.jpg < ../ids.txt)
# swim_ids.json + swim/: adult women in swimwear from captions_train2017 (see the 2026-11-30 note in docs/research/ai-detection.md)
venv/bin/python -I ~/projects/focusfence/tools/bench/run_bench.py "$W" ~/projects/focusfence/app/src/main/assets/classifier
```

`results.json` holds, per screen, the first model's score, the body check before and after the screen squares, and the
outcome under 3.2.0, 3.1.8 and the current rules. `run_bench.py` mirrors the rules by hand: change it with them.
