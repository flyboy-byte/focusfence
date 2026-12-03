# On-device AI detection: what we have, what it gets wrong, what to try next

_Written 2026-11-20 from the first real-world flag. Research notes, not a spec: nothing here is
built unless `STATE.md` says so._

## What runs today

- **Model:** GantMan `nsfw_model`, MobileNet v2 224×224 (MIT), converted to float16 TFLite
  (12 MB, bundled). Five labels: `drawings`, `hentai`, `neutral`, `porn`, `sexy`.
- **Verdict:** `Classification.riskVerdict` takes the highest of the risk labels (`porn`,
  `hentai`, `sexy`) and flags it if it is ≥ the threshold (`MonitorSettings.threshold`,
  default `Classification.DEFAULT_THRESHOLD`).
- **Cost on the Pixel 9 (2.6.1 export):** ~91 ms per image, ~4.5 s CPU per screen-on hour
  for the AI, about 7.6 s/h for screenshots + AI together. The dHash skip avoided 23 of 89
  inferences (26%).

## The first real flag was a false positive

A photo with no nudity scored `porn=0.824, neutral=0.075, drawings=0.054, hentai=0.027, sexy=0.020`.

What that tells us:

- The model has no idea of "male chest" vs "female breast". It sees a lot of skin and a
  face, and its "porn" class is the closest match. A false positive on bare skin is
  expected from this kind of whole-image classifier. Other datasets file topless men under
  "sexy" rather than "porn" (e.g. NsfwSpy's labels), which shows how loosely these classes
  are drawn.
- Published audits of NSFW classifiers found bias by gender, skin tone and age. One found
  **women are flagged more often than men** in ordinary everyday photos (Leu, Nakashima &
  Garcia, FAccT 2024). So the error isn't one-sided: expect false alarms on ordinary photos
  of anyone.
- A single 82% score is **not** evidence. One image is not a measured false-positive rate.
  We need tens to hundreds of reviewed flags before we tune anything with confidence.

## What the first exports taught (2026-11-23)

A lone high score in a photo-gallery app is the typical false alarm; `dns/FlagPolicy` holds lone hits and keeps
sustained runs. One reviewed answer is still not a rate: keep collecting `rev` answers before retuning, and record why in
this file when thresholds change.

## Context bar after explicit words (2026-11-27, plan 17)

Pictures shown next to explicit text should be flagged along with it, but can score well under the body check's 0.50.
Since then, for 3 minutes after words clear enough to alert
partners in an app (`RiskTerms.alertable`), its screenshots run the body check from 0.25 and a picture at 0.35, or one
found suggestive, is a flag (`FlagPolicy.CONTEXT_CHECK_FROM`, `CONTEXT_FLAG`; counter `flag_context`). Untuned. Bounded
by how rare alert-level words are.

Same day: the body check runs from 0.30 instead of 0.50 (`BodyCheck.CHECK_FROM`; very few screenshots score
between them, so it costs little), and a woman in the picture (`BodyCheck.FEMALE`, at least 0.40) adds 0.10 to its score for the context
bar (`FEMALE_BOOST`, counter `body_female`). The boost never makes a flag on its own.

Same day, flag sensitivity (`dns/Sensitivity`): Strict 0.45, Standard 0.50 (default), Relaxed 0.70.
A suggestive picture at or over the bar is a partner flag (`flag_suggestive`); before, suggestive was report-only.
`BodyCheck.CONFIRM` 0.40 → 0.30 (the known false alarms scored far below it). Less strict is a guarded loosening.

2026-11-30 (D-044): a suggestive picture no longer flags on its own, and the sensitivity setting is removed. Covered-part
classes fire on ordinary clothing, where the first model's score is no help either. The context rule and
`BodyCheck.CONFIRM` are unchanged; whether nudity under 0.50 should also need context is open until there are real
positives to measure.

## Options, cheapest first

| Option | What it does | Cost | Notes |
|---|---|---|---|
| A. Require persistence (**built 2026-11-23**, `dns/FlagPolicy`) | Report only if 2+ captures from the same app within a few minutes are flagged | ~0 | A lone photo scrolled past is dropped; sustained viewing still reports. Easiest win. |
| B. Per-label thresholds (**built 2026-11-23**: ≥ 0.90 alone, or ≥ 0.75 plus adult words on screen in that app) | e.g. `porn` ≥ 0.90 alone, or `porn` ≥ 0.75 plus a second signal (risky words on screen, adult domain recently) | ~0 | Combines the signals we already log (`text terms`, `url cat`, DNS category). |
| C. "Not a problem" feedback (**built in 2.7.0**: Monitoring → Review screenshots) | The owner marks a flag as wrong or real; logged as `rev` records | small | Builds the dataset needed to tune A/B honestly. No images need to leave the phone. |
| D. Second-stage detector on flagged images only | Run a body-part **detector** (e.g. NudeNet) only when stage 1 flags | Only on flags (rare), so battery stays flat | NudeNet's classes split `MALE_BREAST_EXPOSED` from `FEMALE_BREAST_EXPOSED` and have genital/buttocks classes, so it can tell "bare-skin" from nudity. This cascade design (classifier + object detector) is what Samsung's on-device moderation paper (arXiv 2107.11845) uses. **Check NudeNet's licence and its ONNX→TFLite conversion before bundling** (couldn't confirm the licence from here). |
| E. Swap the base model | A newer classifier (e.g. a CLIP-embedding head, as LAION/NVIDIA use) | larger model, slower | Probably not worth it on a phone until A–D have been tried. |

**Recommendation:** A + B now (no new model, no battery cost), C so tuning is based on real
data, then D if false alarms are still a nuisance once a partner is receiving reports.

## Logging that supports this

Already logged per capture: all five scores, `flagged`, `same`, `trigger`, `ms`, app package.
To add with option C: `review` records (`ok` / `wrong`) keyed by the capture's `t`, so the
diagnostics summary can show precision ("of N flags, M were confirmed").

## Sources

- GantMan nsfw_model: https://github.com/GantMan/nsfw_model
- NudeNet classes: https://pypi.org/project/nudenet/ and https://deepwiki.com/notAI-tech/NudeNet
- Leu, Nakashima, Garcia, *Auditing Image-based NSFW Classifiers for Content Filtering*, FAccT 2024:
  https://facctconference.org/static/papers24/facct24-78.pdf
- *On-Device Content Moderation* (classifier + detector ensemble): https://arxiv.org/abs/2107.11845
- NsfwSpy label definitions: https://www.npmjs.com/package/@nsfwspy/node

## 2026-11-30: public-photo bench (`tools/bench/`)

The app's own models, run on 1,493 simulated phone screens built from 357 public COCO photos of adults (sport, gyms,
beaches, beds and couches, selfies, groups, work, phones) plus 109 screens from 26 photos of women in swimwear.
Measured on this bench, not on phones; the second look cannot be measured on still pictures.

| | Ordinary screens flagged (of 1,493) | Swimwear screens caught (of 109) |
|---|---|---|
| 3.2.0 (exposed parts ≥ 0.30 only) | 8 | 9 |
| 3.1.8 rules / covered parts at 0.45 | 17 | 52 |
| Covered parts at 0.55 (tried, undone: see below) | 9 | 49 |
| Covered parts at 0.60 | 9 | 47 |

- No ordinary screen reached 0.60 nudity, the bar that flags at once.
- Wrong covered-part findings came from tennis and baseball kit, a kitchen, a frisbee player. Wrong "exposed" findings:
  hands holding phones and a cat pair read as male genitals (0.33-0.56), shirtless men as a female breast (0.32-0.36).
  These are still pictures, so a second look finds them again.
- Detector scale: on a whole 1080x2400 screen the 320 px detector found swimwear on 1 of 21 risky full-width pictures;
  on the picture's own crop, 6. The screen squares add nothing when the picture is already a region (most wide photos),
  and help a tall picture filling over 60% of the screen, which is never a region.
- Zooming further (2 or 8 crops per picture) caught more swimwear (6 -> 8 -> 11 of 21) but added wrong findings at about
  the same rate (1 -> 2 -> 5 covered, 2 -> 4 -> 9 exposed of 59 ordinary risky pictures). Not adopted.
- NudeNet 640m on the same pictures: 8 of 21 swimwear (320n: 6), fewer wrong exposed findings (0 vs 2), but 13.5x the
  time on a laptop and a ~100 MB model. Not adopted; the option if misses stay the problem.

## 2026-11-30: larger bench, 6,076 screens

1,358 photos in 11 groups (`tools/bench/bench.py`), current rules. "Flagged" counts instant and held: on a still picture
the second look sees the same thing, so a held finding repeats. The mix is weighted toward known trouble, so these are
not real-world rates. This sample replaces the smaller one above, which used other photos.

- Ordinary screens flagged: 204 of 5,321 (31 instantly). Swimwear caught: 55 of 130.
- 175 of the 204 involve an "exposed" finding. Female breast: 87 screens at ≥ 0.30, 56 of them in the shirtless group
  (men's chests), usually a tiny box. Male genitals: 69, mostly hands holding things, beds and screens. Buttocks: 23.
- Covered-part bar: looked like 0.55 held up (0.45: 60 caught / 231 flagged; 0.55: 55 / 204; 0.65: 44 / 191). On the
  full suite it did not: back to 0.45 (D-045). The two small runs above used scratch data that was deleted and can't be
  re-checked; [`../models.md`](../models.md) has the reproducible numbers.

Candidates measured, **not adopted** (what they cost in real misses can't be measured without explicit images):

| Rule | Ordinary flagged (now 204) | Swimwear (now 55) |
|---|---|---|
| A: female breast under 0.60 ignored when a male chest ≥ 0.30, or a male face ≥ 0.40 beating the female face | 187 | 55 |
| B: male genitals need 0.45 | 154 | 55 |
| A + B | 137 | 55 |
| A without the 0.60 limit, + B (also hides weak and strong findings in scenes with a man) | 129 | 55 |

## 2026-11-30: a second classifier as a veto (`tools/bench/second_opinion.py`)

On the 204 ordinary and 55 swimwear screens flagged in the larger bench, each candidate scored the screen and its
picture regions; a flag is kept if the highest "nsfw" score reaches the bar.

| Candidate (licence) | Size | Ordinary "exposed" flags kept (of 175) at bar | Note |
|---|---|---|---|
| Falconsai ViT (Apache-2.0), full | 343 MB | 21 at 0.10, 14 at 0.50 | Calls swimwear normal (8 of 55 kept) |
| Falconsai, int8 | 87 MB | 18 at 0.10, 13 at 0.50 | Agrees with full on 96% at 0.10 |
| Falconsai, q4f16 | 50 MB | 19 at 0.10, 14 at 0.50 | Agrees with full on 98% at 0.10 |
| AdamCodd ViT (Apache-2.0), int8 | 89 MB | 59 at 0.30, 38 at 0.50 | Keeps swimwear (52 of 55 at 0.50); about 3x slower |
| Marqo ViT-tiny (Apache-2.0) | 22 MB | 82 at 0.30, 64 at 0.50 | Weakest |

- Candidate rule, **not built**: an "exposed" finding needs Falconsai >= 0.10. Leave covered-part findings alone, since
  it would reject nearly all of them. Ordinary flagged 204 -> about 48, swimwear unchanged.
- **Not measured:** what the veto rejects among real explicit pictures (no such images are used here).
- Open: on-device runtime (ONNX Runtime, or a TFLite conversion), phone speed, and 50 MB more in a 41 MB APK or a
  download on first use.

## 2026-11-30: model suite

Final tables, limits and open decisions: [`2026-11-30-detection-audit.md`](2026-11-30-detection-audit.md).

## 2026-12-01: site tiers for weak findings (plan 20)

Why: a weak exposed-part finding on a video is held for the second look, but a scene that lasts a few seconds is found
again and flags as `repeat`. Platforms that remove nudity themselves make such a weak match more likely a mistake. A
narrower fix ("a male chest beats a female breast") fails whenever another face on screen reads as female.

Change (`dns/SiteTier`, untuned starting values): weak nudity must reach 0.50 on YouTube (app and site), 0.40 on
Instagram, Facebook and TikTok, and `SURE` (0.60) in games; suggestive doesn't flag in those tiers; everywhere else,
and with alert-level words in the app, the rules are unchanged. Judge the bars with `analyze_logs.py --tiers` on real
exports (shot records carry `tier`, `tier_drop` and `same_frame` from 3.4.0): a dropped flag answered "real" is the
cost and would lower a bar.

## 2026-12-02: a weak repeat no longer alerts; one scene is told once

Reason: the same model finding the same thing twice is not an independent confirmation
([review](../reviews/2026-12-02/DETECTION.md)). A `repeat` finding is now quiet review (report line, card, no alert or
picture). Sure nudity (`FlagPolicy.SURE`), explicit words just before, and the first model's rules when the body check
can't run alert as before. **Cost, not measured:** real explicit pictures that only ever score weakly are now report
lines, not alerts. This replaces plan 21's 6c ("today's rule until replayed").
