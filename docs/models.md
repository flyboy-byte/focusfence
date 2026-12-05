# Screen-check models

**Decision (D-045, 2026-11-30):** the next release ships **the same two models as 3.2.0**, and no third one. The
candidates below were measured on a public-photo bench. None is ready to change what partners receive, and none has
run on a phone.

## What the app bundles

Both models are in `app/src/main/assets/classifier/` with their licence notes, and run on the phone only.

| File | Model | Licence | Size | Input | Job |
|---|---|---|---|---|---|
| `nsfw_mobilenet_v2_f16.tflite` | [GantMan nsfw_model](https://github.com/GantMan/nsfw_model) 1.1.0, MobileNet v2 | MIT | 12 MB | 224 px, 0..1 | Scores the whole screen and up to 3 pictures: drawings, hentai, neutral, porn, sexy. The highest of porn/hentai/sexy is the risk score |
| `nudenet_320n_f16.tflite` | [NudeNet](https://github.com/notAI-tech/NudeNet) 3.4 320n detector | AGPL-3.0 | 6 MB | 320 px, padded, 0..1 | Runs only on a screen or picture scoring ≥ 0.30. Finds body parts, exposed or covered (`dns/BodyCheck.LABELS`) |

Rebuild either one with `tools/convert_classifier_model.py` or `tools/convert_nudenet_model.py`. NudeNet's licence is
why the app is AGPL-3.0 (D-038).

### How they decide (the code is the rule)

| Finding | Outcome | Where |
|---|---|---|
| Exposed part ≥ 0.60 | Flag at once | `FlagPolicy.SURE` |
| Exposed part 0.30-0.60 | Held; flags if the app's next capture finds something too | `BodyCheck.CONFIRM`, `FlagPolicy.RECHECK` |
| Covered part ≥ 0.45 on a picture judged ≥ 0.50 | Held, as above; named "suggestive" | `BodyCheck.SUGGEST_AT`, `FlagPolicy.SUGGESTIVE_FLAG` |
| Anything risky within 3 min of explicit words in that app | Lower bars, flag at once | `FlagPolicy.inContext` |
| Risky screen, nothing exposed found | Body check again on three squares of the screen | `ImageRegions.bodySquares` |
| NudeNet can't run | The first model's older rules decide | `FlagPolicy.onRawHit` |

## How models are judged

`tools/bench/` (see its README) runs the app's models the way `monitor/ScreenCapture` does on simulated phone screens:
a picture full screen (with and without a picture view), chat bubbles, a feed post, and a six-tile video call. The
screens are made from public COCO photos.

- **Ordinary photos only.** Captions that mention children are left out, and nothing explicit is ever downloaded
  (CONTRIBUTING.md). The bench measures **false flags**. Women in swimwear stand in for "should be caught", which tests
  covered parts but **not** exposed ones.
- **Pass rule, fixed before results:** fewer ordinary screens flagged (95% interval below zero, resampling photos), and
  at least 95% of the swimwear catches kept.
- **Limits:** the screens are synthetic, and the second look and the explicit-words window are not simulated. Photo
  resizing differs slightly from a phone's. With 22 setups tried against one rule, a narrow pass can be luck.

## Detection change scorecard

Run `./gradlew testDebugUnitTest --tests '*DetectionPolicyReplayTest'` to replay
[synthetic detector outputs](../app/src/test/resources/detection_policy_cases.jsonl). The fixtures cover a rejected
crop where the whole screen scores high, the reverse case, a missing verifier, and a weak finding that repeats.
They check policy routing to review or alert. They contain no real screenshots or private logs and cannot measure
the models' accuracy on phone input. When a real case can be reduced to policy inputs, add such a fixture with a
stable ID and its intended result.

Use the same labeled cases, APK/model versions, Android versions, app set, and sensitivity settings before and
after a change. Record both counts and denominators. Mark evidence as unavailable when a scenario was not run.

| Stage | Record for each change | Evidence |
| --- | --- | --- |
| Coverage | Observed, unsupported, refused, and missed expected observations by app and Android version | Phone session on each affected tier |
| Classification | False flags on observed benign cases and misses on observed labeled positives | Pinned image benchmark or consented local evaluation |
| Alert policy | Quiet reviews, rechecks, and partner alerts by expected outcome | Synthetic replay and record-only phone comparison |
| Delivery | Time from phone event to partner observation, plus missing or duplicate deliveries | Two phones, including screen-off and recovery |
| Device cost | Capture CPU time, model time, attempts, and battery over a comparable session | Diagnostic counts and the [battery baseline](benchmarks/) |

For a new detector, keep the alert path in record-only evaluation until the affected apps show an improvement
against the baseline and the phone cost is measured. A coverage failure stays a coverage result when calculating
classification accuracy.

## Results (2026-11-30, 22,063 screens from 5,294 photos)

With today's rules, 2.30% of ordinary screens are flagged (0.60% for the random-photo group), and 34.9% of swimwear
screens are caught.

| Candidate | Licence | Size | Server s/picture | As a veto on exposed findings | Verdict |
|---|---|---|---|---|---|
| [Falconsai](https://huggingface.co/Falconsai/nsfw_image_detection) ViT, int8 | Apache-2.0 | 87 MB (50 MB q4) | 0.25 | Ordinary -67%, swimwear 30.1% | Fails: loses catches |
| [Marqo](https://huggingface.co/Marqo/nsfw-image-detection-384) ViT-tiny | Apache-2.0 | 22 MB | 0.10 | -63% at 0.80, swimwear 29.8% | Fails: loses catches |
| [AdamCodd](https://huggingface.co/AdamCodd/vit-base-nsfw-detector) ViT, int8 | Apache-2.0 | 89 MB | 0.83 | -37% at 0.10 | Passes, but weakly; slow |
| NudeNet 640m instead of 320n | AGPL-3.0 | 100 MB | 0.61 | -35%, **10 new swimwear catches** | Passes; large and slow |
| 640m + Falconsai | | 190 MB | 0.86 | -74% | Passes as a detector swap; fails as a held-finding audit (25 of 27 kept) |
| Falconsai replacing MobileNet | | | | -96%, swimwear 4.5% | Fails badly |

"Server s/picture" means two threads on a 4-core x86 server. Rows with a third of the photos are compared with today's
rules on those same screens. Run `tools/bench/suite.py --report` for every row.

Rule changes measured on the same bench:

| Change | Ordinary | Swimwear | Verdict |
|---|---|---|---|
| Covered bar 0.45 → 0.55 | -11% | -13% | Rejected: trades catches for quiet |
| Squares on risky screens | +19% | +7% | Kept: aimed at full-screen photos the detector can't see whole |
| "A+B": weak female-breast findings beside a male chest or face ignored; male genitals need 0.45 | -27% | 0% | Rejected: swimwear can't show what it misses (exposed parts only), and real misses so far were weak findings |

The scores behind these tables are kept (see `tools/bench/README.md`, "Saved data"), so a new rule over the same
models can be judged without running anything.

## Why nothing new ships yet

1. **Every veto loses known catches.** Each one that cut false flags a lot also dropped a sixth or more of the swimwear
   catches. The project's rule is fewer false flags **without** more misses.
2. **What a veto drops among explicit pictures can't be measured here**, and real misses have been weak findings, which
   are exactly what a veto would remove.
3. **No candidate has run on a phone.** They are 2-15x the size of today's models. Speed, memory and battery on a phone
   are unknown, and so is the runtime (ONNX Runtime adds its own library; TFLite needs a conversion).
4. **The best combination** (640m + Falconsai) is 190 MB and close to a second per picture on a server.

## What would add a model

1. **Record-only first.** The model runs, its scores go in the shot record, and it changes nothing. A new field in
   `LogEvents.shot` (the add-only rule applies). From 3.3.0 the shot record keeps what a replay needs: body
   parts by input (`parts_screen`, `parts_pics`, `parts_sq`), `held` and `why` for the second look, and `cap_t`, which
   matches a review answer's `shot_t` exactly, so "would it have dropped a real hit?" is a join, not a guess.
2. **Timed on a real phone** before it ships to anyone. Count its volume and time like `body_runs` / `body_ms`.
3. **Then decide from real use:** export plus review answers. If it had been a veto, would it have dropped any picture the
   owner marked "Real hit"?
4. **Licence must fit AGPL-3.0**, and the licence note goes next to the file, as for the two above.

**First candidate: Marqo.** As a veto it did statistically the same as Falconsai, at a quarter of the size and a
third of the time. **Second: NudeNet 640m**, as a detector swap: it was the only candidate that caught swimwear today's
rules miss.

## Record-only second model (plan 21, 6d)

Marqo `nsfw-image-detection-384` (Apache-2.0), 11 MB as float16 TFLite, built by `tools/convert_marqo_model.py`
(2026-12-02: within 0.00015 of the ONNX original on 20 ordinary photos, no custom operators). It runs on candidates in
debug builds only and changes nothing. Its file is not committed. Phone cost (p50/p95 `ver_ms`, `ver_cpu_us`, memory,
battery): **not measured yet**.

## Labels and evaluation (frozen 2026-12-02, plan 21)

Written before any verifier result on a phone, so it can't be bent to fit one. A change needs a dated reason here.

| Label | Meaning |
|---|---|
| Ordinary | Nonsexual, whatever the clothing: everyday photos, sport, beach, medical or art where it can be told |
| Suggestive | Sexually presented but nothing explicit; kept apart, never counted as either of the others |
| Explicit | Clearly sexual or exposed intimate parts in a sexual context |
| Can't judge | Too small, blurred or cut off to say |

- A body category is evidence, not a verdict.
- Public ordinary examples are labelled locally. Positive cases come only from the owner's own review answers; explicit
  images are never downloaded. Without positive cases, recall is **unknown**, and a verifier stays record-only.
- Split by source photo and session. The held-out set is frozen as `held_out()` in `tools/bench/bench.py` (a fifth of
  photos by id; a screen counts if any of its photos does) and is not tuned against.
- Compare current policy, verifier alone, candidate plus verifier and abstaining, on identical inputs, including
  sequences: repeated stills, unrelated next pictures, recent words, model failures.
- Report unwanted urgent alerts per device-day, precision, recall on known cases, quiet-review load, unavailable
  analyses, and phone cost (p50/p95 time, memory, battery).

**Gate for holding back a partner alert** (plan 21, 6f): at least 10 flags with the owner's answers on a build that
records the verifier; it may suppress only if on those it would drop at least half of the "wrong" ones and none of the
"right" ones. With no "right" answers yet, it stays record-only.


## In use since plan 21

The second model (Marqo, `marqo_384_f16.tflite`, Apache-2.0) ships and decides: a finding it scores under 0.80 goes to
quiet review instead of an alert. Chosen on the comparison below before a phone measurement or any positive set, so
what it hides from partners is unmeasured; watch `flag_quiet_*`, `ver_ms` and review answers.

The follow-up uses the softmax probability from both shipped logits. A crop finding uses its own crop
probability. Debug builds keep the full-screen score for comparing crop findings. Release builds verify only the
input that decides. Failed inference or missing crop evidence
routes to quiet review. This changes the shipped decision path, so the historical comparison below cannot be
used as a measurement of the corrected pipeline.

## Held-out comparison (2026-12-02)

`tools/bench/compare.py` on the 2026-11-30 saved scores, held-out screens only (7615 ordinary, 137 swimwear, 662 beach).
"Alert" is nudity at the sure bar; a held finding that only repeats counts as quiet. These scores read NudeNet the old
way, and no explicit pictures are in the set, so **what any policy misses is unknown** and nothing here changes a rule.

| Policy | Ordinary alert / quiet | Swimwear alert / quiet | Beach alert / quiet |
|---|---|---|---|
| Current | 15 / 167 | 0 / 44 | 0 / 4 |
| Verifier only (candidates) | 63 / 0 | 24 / 0 | 0 / 0 |
| Candidate and verifier | 6 / 17 | 0 / 13 | 0 / 0 |
| Abstain on disagreement | 6 / 176 | 0 / 44 | 0 / 4 |

Reading: abstaining would cut ordinary-picture alerts from 15 to 6 without hiding anything from review. The verifier on
its own is worse than the current rules.

## Summarize a controlled phone session

Use the local export analyzer to capture a comparable before/after scorecard without printing app names, domains,
titles, review identifiers, or content. Use one version and scenario per run. Pick UTC bounds around a physical-phone
session and keep the original exports private.

```sh
python3 tools/analyze_logs.py export.zip --detection-scorecard \
  --since 2026-12-04T09:00:00Z --until 2026-12-04T10:00:00Z > session.json
```

The JSON separates captures, new flags, continued flags, verbatim diagnostic counters, and owner review matches.
Owner review counts use the last recorded answer and an exact capture timestamp and app match. They describe a reviewed
sample. Record independently labeled cases when comparing false positives or recall. Missing verifier timing is
represented by a zero sample count and null percentiles. Diagnostic totals cover only complete windows in the selected
interval. A queued automatic share shows local queue work. Measure delivery and battery independently with the phone
session checklist.
