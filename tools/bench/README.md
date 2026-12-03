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

`body()` reads NudeNet's output as the app has since plan 21. Scores saved before 2026-12-02 (the archives below, and
the tables in `docs/models.md`) used each label's highest score over every box, so they aren't directly comparable.
`held_out(photo_id)` is the frozen test split: don't tune on those photos.
Since 2026-12-02 what `outcome()` calls "held" no longer alerts when it only repeats (`dns/Incident`).

## The model suite (`suite.py`)

22,063 screens from 5,294 photos, every model scoring each screen once into `WORKDIR`, then rules compared offline.
Setup is in the script's docstring; `--slow` adds the two one-second models, `--report` re-reads saved scores (minutes,
no models run). `overlap.py` shows which swimwear catches each leading setup keeps. Results:
`docs/research/2026-11-30-detection-audit.md`.

## Saved data

The 2026-11-30 run is kept outside git, in the maintainer's `.bench/` folder (git-excluded), as two archives described
by `.bench/MANIFEST.md`:

- `bench-results-2026-11-30.tar.zst`, 15 MB: every model's scores per screen, the photo selection, the captions and the
  scripts as they ran. `suite.py --report` redoes every table from it alone (checked 2026-11-30).
- `bench-photos-2026-11-30.tar`, 812 MB: the 6,228 photos as lossless JPEG XL, restorable byte for byte with `djxl`.
  Safe to delete; the photos download again from COCO by id.

Score files are JSON lines keyed by screen index `i` (the order of `suite.jobs_of(selection)`): `mob` (MobileNet: whole
screen, then each picture box), `w` / `r` / `t` (NudeNet parts ≥ 0.05 for the whole screen, each box, the three
squares), `c` (a classifier's nsfw probability, whole screen then each box), `ms`.
