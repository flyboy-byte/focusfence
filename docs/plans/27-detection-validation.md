# Plan 27: knowing how much detection misses

Status: written 2026-12-10, not started. Nothing here changes a threshold.

## The problem

False flags are measured (`tools/bench/`, about 22,000 simulated screens). Misses are not: the project never
downloads explicit images, so there is no labeled positive set. "No flags" says nothing about recall.

## What can be measured within that rule

| Step | Measures | Needs | Says nothing about |
|---|---|---|---|
| 1. Covered parts on swimwear and underwear photos (the bench has this) | Recall for "suggestive" | Existing public photos | Exposed parts |
| 2. Policy replay (`detection_policy_cases.jsonl`) with a case per routing rule | That a model output reaches the right outcome | Nothing new | Model accuracy |
| 3. Count near misses on phones: findings from 0.20 up to the bar, by app group (a counter, no pictures) | How often the bar decides an outcome | One counter in `ScreenCapture`, an export | Whether those were real |
| 4. The owner's review answers ("wrong" / "right") kept per score band in the export scorecard | Precision by band | Already logged; extend `--detection-scorecard` | Anything never held for review |
| 5. Published evaluations of NudeNet and the Marqo model, with their test sets named | An outside estimate of recall | Reading, citing | Phone screens: small, cropped and compressed pictures |

## What it can't answer

Recall on exposed nudity on a phone screen stays **unknown** unless someone else evaluates the same models on such a
set and publishes it. Say so wherever detection is described.

## Gate

A threshold change needs: bench false flags not worse, swimwear catches kept at 95% (existing rule), and a replay case
for the behaviour it changes.
