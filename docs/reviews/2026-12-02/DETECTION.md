# Improving detection without exhausting partner trust

Research checked 2026-12-02 against app baseline `20a623a420d7af7f0750e720b93e06e19d82d8c8`.
**Experimental evidence, not a shipped change.** No new model, policy, release or remote inference was enabled.

The best next experiment is an on-device image-content verifier, evaluated separately from the decision to notify a
partner. Small changes to the existing body-part rules did not substantially reduce ordinary-image candidates in the
saved public benchmark. A content classifier did, but its ability to retain actual explicit findings remains unknown.
Do not replace that missing evidence with confidence scores or swimwear retention.

## What commercial products establish

[Ever Accountable's sample-report documentation](https://support.everaccountable.com/hc/en-us/articles/115003492372-Can-I-see-a-sample-Accountability-Report)
(updated October 2026) distinguishes red incidents with immediate alerts from yellow potentially concerning items for
review. This supports separating review from interruption. It does not disclose a reproducible model, thresholds or
head-to-head accuracy. Its [older instant-alert article](https://support.everaccountable.com/hc/en-us/articles/115003492352-Does-Ever-Accountable-send-instant-alerts-to-accountability-partners)
describes a narrower set of triggers; do not infer the current image-alert implementation by combining articles of
different ages. Its [legal terms](https://www.everaccountable.com/legal/) also acknowledge inaccurate or incomplete
reports. Good user experience is a worthwhile target; zero false positives is not an established competitor result.

[Covenant Eyes describes](https://support.covenanteyes.com/hc/en-us/articles/11976472404763-How-does-monitoring-work)
periodic screenshots, AI analysis, modification and blurring on-device, and highlighted material for partner review.
[Accountable2You explicitly does not offer screenshot accountability](https://support.accountable2you.com/article/806-will-accountable2you-provide-screenshot-accountability).
These are different evidence strategies, not interchangeable benchmarks of a single detector's accuracy.

**Design inference:** Focus Fence can pursue comparable practical usefulness through a narrower, measurable target:
trustworthy high-priority incidents, useful quiet review, visible uncertainty, and reliable delivery. Competitor docs
do not establish how to reproduce their proprietary detection.

## Where the present pipeline loses meaning

These are source observations at the pinned baseline, not observations of a particular person's content:

- `monitor/ScreenCapture.kt` combines maxima from whole-screen and region inference. The strongest first-model score
  and strongest body finding can come from different inputs. Preserve region provenance through the decision.
- `dns/BodyCheck.kt` takes each class maximum across detector anchors. The
  [NudeNet reference implementation](https://raw.githubusercontent.com/notAI-tech/NudeNet/v3/nudenet/nudenet.py)
  instead selects a winning class per anchor, decodes boxes and suppresses overlapping detections. This mismatch
  warrants parity tests, but the experiment below shows it is not the main explanation for unwanted candidates.
- Covered anatomy is not evidence of sexual intent. A face-based boost and the maximum of porn, hentai and sexy
  scores blur distinctions the final report needs to preserve.
- `dns/FlagPolicy.kt` can promote a second qualifying capture in the same app. Seeing the same mistake twice does not
  make it independent confirmation. `sameFrame` is available in capture processing but does not establish incident
  identity in this policy. Rapidly changing screens can also combine unrelated findings.
- Recent text can lower picture bars, and failure of the body model falls back to older first-model rules. Preserve
  text-only findings as text evidence; a missing verifier should produce an unavailable state, not stronger certainty.

The [GantMan model repository](https://raw.githubusercontent.com/GantMan/nsfw_model/master/README.md) describes five
classes. Its headline accuracy for Inception is not a measurement of the MobileNet model bundled here. Likewise,
a detector's body-part score is not the probability that a partner should be interrupted.

## Experiments actually run

Inputs were already saved public COCO-photo synthetic screens: 22,063 screens, comprising 20,312 ordinary,
292 swimwear and 1,459 beach screens. No explicit images were downloaded and no private exports were used.
The existing static benchmark produced 467 ordinary candidates, 102 swimwear candidates and 10 beach candidates.
A candidate includes a held finding; it is **not a delivered partner alert**.

| Experiment | Ordinary candidates remaining | Swimwear candidates remaining | Interpretation |
|---|---:|---:|---|
| Existing static baseline | 467 | 102 | Reference only; not the full current phone policy |
| Remove the 0.10 boost | 442 | 92 | Small reduction; fails the existing 95% swimwear-retention rule |
| Pair risk and body evidence by input | 458 | 101 | Small effect; body-square gate inherits whole-screen risk in this approximation |
| Winning detector class per anchor | 467 | 102 | No reduction among baseline candidates |
| Winning class plus reference-like box suppression | 460 | 102 | Only seven ordinary candidates removed |
| Existing Marqo exposed-finding veto at 0.8 | 171 | 87 | Covered findings can still pass through the existing fallback |
| Require Marqo agreement at 0.8 for every baseline candidate | 53 | 16 | Largest reduction; actual explicit recall is unmeasured |

Boost, region and verifier comparisons replayed cached inference. Detector postprocessing freshly ran the bundled
TFLite model on all 579 baseline candidates, including the beach group. The raw implementation reproduced the
baseline counts. The suppression variant uses a reference-like NumPy implementation, not exact OpenCV parity.
Candidate-conditioned experiments do not establish the absence of new findings elsewhere, especially when body-square
eligibility changes. Nine of the 40 ordinary baseline candidates eligible for an immediate finding also exceeded the
Marqo threshold: even classifier agreement is not a guarantee.

A separate preprocessing sensitivity run checked all 102 swimwear candidates and a seeded sample of 120 ordinary
candidates. Replacing bilinear stretching with an approximation of Marqo's published bicubic center-crop transform
changed the threshold decision for nine ordinary screens and two swimwear screens. Ordinary passes were 15 versus 16;
swimwear passes were 16 versus 14. Therefore preprocessing is consequential and must be fixed before evaluation.
Center cropping can discard relevant content near an edge; this run does not establish it as a quality improvement.

**Limits:** caption-derived categories are not adjudicated labels; multiple layouts share source photos; no independent
confidence intervals were calculated for these comparisons. The historical benchmark does not simulate current
site tiers, text context or temporal decisions. Swimwear tests covered anatomy, not explicit-content recall. Its
retention criterion cannot establish that a change preserves explicit findings. The 0.8 cutoff was reused from an
existing comparison, not selected as a deployment setting. There was no Android latency, battery or accuracy test.

Research scripts and raw outputs are retained locally under ignored `.bench/reassessment-20261202/`, with the
working originals in `build/detection-reassessment/`. Inputs remain in the existing `.bench` cache. These exploratory
scripts are not a portable public test suite. The next implementation should move a cleaned, versioned evaluation
harness into `tools/bench/`; this document alone is not a reproducibility or release gate.

## Alternatives and recommendation

| Approach | Assessment | Next action |
|---|---|---|
| Raise thresholds or remove a boost | Easy, but small measured benefit and potentially substantial misses | Keep as ablations; do not declare a fix |
| Fix detector postprocessing and region attribution | Correctness work with limited measured quality gain | Parity tests, then independent evaluation |
| Add a small image-content verifier | Strongest measured candidate reduction | First challenger, record-only |
| Replace all detection with one classifier | Simpler, but unknown failure modes and scene blind spots | Compare offline before considering replacement |
| Require every model to agree | Can remove useful findings; correlated errors remain | Measure joint errors and abstain on disagreement |
| Accept any model's warning | Expands coverage and unwanted findings | Unsuitable as an automatic urgent-alert rule |
| Train a model from scratch | Requires representative labels, negative examples and ongoing evaluation | Not the first investment |
| Cloud vision or a large multimodal model | Potential richer context; changes privacy, cost and availability | No deployment proposed; optional lab comparison only |
| Activity/text/domain evidence without image alerts | Useful complementary evidence; does not identify images | Keep evidence channels distinct |

[Marqo](https://huggingface.co/Marqo/nsfw-image-detection-384/raw/main/README.md) is the first challenger because there
is existing measured evidence here, an approximately 22 MB local ONNX artifact and an Apache-2.0 model card. Its
reported balanced-test accuracy is not transferable to rare alerts on phone screens. Lock preprocessing to the
[published configuration](https://huggingface.co/Marqo/nsfw-image-detection-384/raw/main/config.json), verify conversion
against reference outputs, and measure on-device cost before proposing inclusion. Model size alone does not establish
Android feasibility.

[Freepik's model](https://huggingface.co/Freepik/nsfw_image_detector/raw/main/README.md) offers four content levels and
MIT licensing, but its larger architecture and synthetic training labels need evaluation; it was not run here.
[Viddexa mini](https://huggingface.co/viddexa/nsfw-detection-mini/raw/main/README.md) is another licensed challenger,
not a demonstrated improvement. Do not download and integrate every candidate before defining the evaluation.

## Proposed decision flow

1. **Generate candidates cheaply.** Preserve original region, crop coordinates, quality and model version. Existing
   models can propose candidates, but sample outside that gate during evaluation so their misses remain measurable.
2. **Verify content on-device.** Run the challenger on the original candidate region and relevant screen context.
   Bound work per capture. Record disagreement and unavailable results. Do not upload images for inference.
3. **Represent uncertainty explicitly.** Separate likely explicit content, ambiguous/suggestive content, ordinary
   content and unavailable analysis. Text, domain and protection-state findings retain their own reasons.
4. **Group incidents.** A continuing scene is one incident, not repeated independent confirmations. A new scene is
   not corroboration of the previous scene merely because both occurred in the same app.
5. **Choose the communication level.** Proposed default: validated high-confidence explicit incidents may alert;
   uncertain material stays in quiet review. Ordinary nonsexual content should not generate partner interruptions.
   This is a proposed policy boundary, not an approved change to existing suggestive-content behavior.
6. **Deliver reliably.** Apply the main review's acknowledgement, retry and completeness fixes. Better detection
   cannot compensate for alerts that are missing, duplicated or described as delivered before acknowledgement.

Calibration can help make scores interpretable on representative held-out data, but cannot repair poor discrimination
([Guo et al.](https://proceedings.mlr.press/v70/guo17a.html)). An explicit abstention path is a useful design principle
([SelectiveNet](https://proceedings.mlr.press/v97/geifman19a.html)); this proposal does not require adopting that network.

## Evaluation gate before changing partner behavior

Write and freeze this protocol before choosing final thresholds; any revision must explain why. It supplements, and
does not silently replace, D-045 or its existing benchmark criterion.

- Agree the label policy: ordinary nonsexual bodies/clothing, suggestive but ambiguous material, clearly explicit,
  and unjudgeable. Keep nonsexual medical/art contexts separate where labels permit. A body category is not a verdict.
- Adjudicate public ordinary examples locally. Measure legitimate owner-reviewed positive cases locally where available;
  never download explicit images. If representative positives are unavailable, report recall as unknown and do not
  graduate the verifier into suppression of existing alerts.
- Split by source identity and session, including all photos used in composite screens. Freeze a held-out test set;
  avoid tuning repeatedly against the same failures. Keep image-level and incident-level evaluation separate.
- Compare current policy, verifier-only, candidate-plus-verifier, and abstention policy on identical inputs. Include
  sequential scenes, repeated stills, model errors, crop edges, multiple regions and unrelated recent text.
- Report unwanted urgent incidents per device-day, alert precision, positive-case recall, quiet-review burden,
  unavailable-analysis rate, and subgroup results with uncertainty. A balanced benchmark accuracy is insufficient.
- A possible product target is at most one unwanted urgent incident per week of representative use, alongside a
  separately agreed recall floor. This is a proposed target, not an achieved result or permission to hide misses.
  Short runs with no errors do not certify it.
- Run record-only on a phone. Measure inference p50/p95, peak memory, thermal behavior and incremental battery cost.
  Compare decisions without altering partner delivery. Only then propose one batched release with rollback criteria.

**Implementation order:** reproducible evaluation and label policy; provenance and incident-state tests; record-only
Marqo adapter with parity and resource measurements; held-out comparison; then a separately reviewed alert-policy
change. No new release is justified by this research alone.
