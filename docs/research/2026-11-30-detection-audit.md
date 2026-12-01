# Detection audit packet (2026-11-30)

For a second reviewer: what changed since 3.2.0, what was measured, how far to trust it, and what needs deciding.
Nothing here is released. The maintainer decides; this file only recommends.

## Goal

Fewer false flags **without** missing more. "Fewer flags" bought by catching less is not wanted (D-044's first
amendment). Testing uses ordinary public photos only; nothing explicit is ever downloaded.

## On `main`, unreleased (since 3.2.0)

| Commit | Change | Evidence |
|---|---|---|
| `bb4d974` | Covered parts can flag again (judged ≥ 0.50). Weak findings (exposed < 0.60, suggestive) get a second look 4 s later and flag only if found again | Unit tests. Not tried on a phone. Still photos can't test it |
| `f2f801e` | Risky screen with no nudity found: body check on three squares too | Helps only photos filling over 60% of the screen. Small sample |
| `750b6ee` | Covered-part bar 0.45 → 0.55 | First bench, small sample. **Undone after the audit** (below) |
| later | Bench scripts, research notes, `plans/18-second-look-audit.md` | |

## Suite results (`tools/bench/suite.py`)

Pass rule, fixed before the full run: fewer ordinary screens flagged (95% interval below zero, resampling photos) and
at least 95% as many swimwear screens caught as the app's rules on the same screens.

| Setup | Screens | Ordinary % | Random % | Ordinary vs current (95%) | Rule |
|---|---|---|---|---|---|
| current (`main`) | 22,063 | 2.05 | 0.60 | | |
| A+B rules | 22,063 | 1.43 | 0.44 | -30% (-36 to -25) | pass |
| Falconsai veto 0.10 | 22,063 | 0.49 | 0.04 | -76% (-82 to -70) | fail, swim 25.7 vs 30.5% |
| Marqo veto 0.80 | 22,063 | 0.58 | 0.05 | -72% (-78 to -66) | fail |
| AdamCodd veto 0.10 | 7,352 | 1.26 | 0.28 | -40% (-52 to -28) | pass |
| mean of 3 ≥ 0.20 | 7,352 | 1.10 | 0.14 | -48% (-60 to -37) | pass |
| NudeNet 640m instead of 320n | 7,352 | 1.22 | 0.18 | -42% (-57 to -24) | pass |
| **640m + Falconsai veto** | 7,352 | **0.33** | 0.07 | **-84% (-93 to -74)** | pass |
| Falconsai replacing the first model | 7,352 | 0.07 | 0.00 | -96% | fail, swim 4.5% |
| "rescue" (classifier ≥ 0.98 flags alone) | 7,352 | 2.14 | 0.64 | +2% | no gain |

A+B: ignore a female-breast finding under 0.60 beside a male chest (≥ 0.30) or male face (≥ 0.40 and above the female
face); male genitals need 0.45. Falconsai = int8 ViT, Apache-2.0, 87 MB. 640m = NudeNet, AGPL-3.0, about 100 MB.

### Same count is not the same catches (post-hoc, `overlap.py`; third of the photos: 6,741 ordinary, 112 swimwear screens)

| Setup | Ordinary flagged | Of current's 27 swimwear catches, kept | New catches |
|---|---|---|---|
| current | 141 | 27 | |
| A+B | 92 | 27 | 0 |
| 640m + Falconsai | 22 | 24 | 8 |
| 640m alone | 82 | 24 | 9 |
| Falconsai veto | 31 | 24 | 0 |
| Phone audit of today's held findings by 640m + Falconsai | 22 | 24 | 0 |
| Phone audit of today's held findings by Falconsai | 37 | 24 | 0 |

So 640m + Falconsai passes only as a **detector replacement** on every risky screen (it adds catches as well as
dropping some). As the deferred audit in plan 18, which only judges what today's rules held, it keeps 24 of 27 (89%)
and **fails** the rule.

Speed per picture on a 4-core x86 server, two threads: Marqo 0.10 s, Falconsai 0.25 s, 640m 0.61 s, AdamCodd 0.83 s.
No phone has run any of the new models.

## How far to trust it

- **Misses on explicit pictures are unmeasured** for every change and setup. Swimwear is a weak stand-in.
- Swimwear is 70 photos (292 screens); 27 swimwear catches in the third-of-photos rows. Differences of a few catches
  are noise.
- 22 setups against one rule, no correction for that. Intervals cover the ordinary side only.
- Screens are synthetic. Pillow resizing differs from Android's. The second look and explicit-words context are not
  simulated. `bench.outcome` and `suite.app_record` copy the app's rules by hand: **check them against
  `dns/FlagPolicy`, `dns/BodyCheck` and `monitor/ScreenCapture`.**
- "Ordinary" excludes the beach group; the group mix leans toward known trouble, so "random %" is the nearest thing to
  an everyday rate.
- An earlier small run suggested the Falconsai veto lost no swimwear. The larger one says it loses about 1 in 6.

## Code to audit before any release

1. **A held finding on an unchanged screen may never confirm.** The `recheck` capture bypasses the same-screen skip, but
   if it is lost (capture busy, screenshot failure), later timer captures of a still picture take the skip and never
   call `FlagPolicy.decide`. The hold then expires. Looks like a real miss path; confirm and fix.
2. Leaving the app within 4 s drops a held finding (`shot_recheck_gone`). Intended, but easy to use on purpose.
3. Any other capture of that app settles the hold, including one taken mid-scroll.
4. The second-look thresholds (0.60, 4 s, 30 s) are untuned guesses.
5. D-044's amendments and README describe the new rule: check they match the code.

## Decisions wanted

| # | Question | Recommendation going in |
|---|---|---|
| 1 | Release the unreleased changes? | After item 1 above is fixed |
| 2 | Apply A+B? | Yes: only change that kept every swimwear catch. Cost in explicit misses unmeasured (male scenes) |
| 3 | Add a second model on the phone? | Record-only first (scores logged, nothing blocked), then decide from real use |
| 4 | Which? | 640m + Falconsai measured best; about 190 MB. Falconsai alone is the cheaper start |
| 5 | Server audit | Parked (plan 18). Decided: phone for now |

## Audit result (2026-11-30, second reviewer)

- **Item 1 confirmed and fixed.** `lastHash` was saved before `decide()`, so after a lost recheck every capture of a
  still picture took the same-screen exit and the hold expired. Now any capture while a finding is held runs the models
  (`FlagPolicy.holding`, test `aHeldFindingKeepsTheNextCaptureFromSkippingTheModels`). Items 2-4 stand as known limits.
- **Bench rules match the app** (`bench.outcome`, `suite.app_record` against `FlagPolicy.decide`, `BodyCheck.classify`,
  `ScreenCapture`: body-check gates, squares, female boost, judged score).
- **The pass rule can't judge A+B.** Swimwear is caught through covered parts, and A+B only removes exposed findings,
  so "kept every swimwear catch" says nothing about what A+B would miss. The real misses so far were real pictures the
  detector scored low or not at all on a phone screen, which is where A+B cuts. **Not adopted.**
- The vetoes have the same blind spot for exposed findings, plus a measured cost on covered ones (about 1 in 6).

| Change | Verdict |
|---|---|
| Second look (`bb4d974`) + the fix | Keep. Helps moving pictures; still pictures confirm as before |
| Screen squares (`f2f801e`) | Keep. Cheap, only on risky screens, aimed at a seen miss |
| Covered bar 0.55 (`750b6ee`) | Keep (corrected below: undone) |
| A+B | No, for now |
| Second model | Record-only first: score and log, never block. Falconsai (q4f16, 50 MB) is the smaller start; 640m + Falconsai if it earns its size |

Next, in order: release the kept changes; build record-only Falconsai (runtime choice and phone timing first); real use
with review answers; decide from an export which findings it would have rejected, real ones included.

## Full verification and final call (2026-11-30, second pass)

Checked from the saved scores and the sources, not from earlier summaries:

- Every suite and overlap number above reproduces exactly from `.bench/` (no models re-run).
- Model labels and preprocessing match each model's own config: Falconsai and AdamCodd class 1 is nsfw, Marqo class 0
  is NSFW, and all three use mean 0.5 / std 0.5 at their stated size. Licences are Apache-2.0 (the ONNX copy of
  Falconsai is a conversion of the same model).
- 5,294 photos, none with a child word in any caption. The bench rules match the app's.
- **Corrections:**
  - The covered bar of 0.55 lost 13% of swimwear catches for 11% fewer false findings, so it is back to 0.45.
  - The squares add catches (+7%) and false findings (+19%). They are kept, because they target a seen miss.
  - Sections built from the two small runs cite deleted data and are marked as such.
- **Final call:** D-045, details in [`../models.md`](../models.md). The next release ships the same two models.
