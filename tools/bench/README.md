# Detection bench (public photos)

Runs the app's two bundled models the way `monitor/ScreenCapture` does on simulated phone screens (a picture full screen
with and without a picture view, chat bubbles, a feed post, a six-tile video call) made from public COCO photos.
Captions mentioning children are left out and nothing explicit is fetched, so it measures false flags; women in swimwear
stand in for what should be caught. Nothing it downloads belongs in git.

```sh
uv venv -p 3.12 /tmp/bench/venv && VIRTUAL_ENV=/tmp/bench/venv uv pip install ai-edge-litert pillow numpy
/tmp/bench/venv/bin/python -I tools/bench/bench.py /tmp/bench/work app/src/main/assets/classifier
```

About 7 minutes on a 16-thread laptop plus the download (about 250 MB of captions and 1,400 photos). Add `--report` to
print the summary again from `results.json`. The flag rules in `outcome()` are copied by hand from `dns/FlagPolicy` and
`dns/BodyCheck`: change them together. Resizing uses Pillow, so scores differ slightly from a phone's.

## The model suite (`suite.py`)

22,063 screens from 5,294 photos, every model scoring each screen once into `WORKDIR`, then rules compared offline.
Setup is in the script's docstring; `--slow` adds the two one-second models, `--report` re-reads saved scores (minutes,
no models run). `overlap.py` shows which swimwear catches each leading setup keeps. Results:
`docs/research/2026-11-30-detection-audit.md`.
