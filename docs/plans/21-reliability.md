# Plan 21: dependable accountability (the 2026-12-02 proposal, item by item)

**Status (2026-12-03):** built and released as app 3.5.0 with server 2.4.0 ([PR #189](https://github.com/flyboy-byte/focusfence/pull/189)).
Release notes: [`releases/3.5.0.md`](../releases/3.5.0.md). Follow-up fixes in
[3.5.1](../releases/3.5.1.md) and [3.6.0](../releases/3.6.0.md). Not yet checked on a phone.

**The proposal is the authority:** [`reviews/2026-12-02/README.md`](../reviews/2026-12-02/README.md) (R1-R17, product
changes, batches) and [`DETECTION.md`](../reviews/2026-12-02/DETECTION.md). This plan only tracks it. Where they
disagree, the proposal wins unless a deviation is listed below. The detailed build instructions this file held before
are in git history.

**Goal, in the proposal's words:** make accountability dependable and understandable across the phone, server and
partner. Keep standalone filtering, optional capture, on-device inference; no new accounts, cloud, database or UI
framework.

**Status words:** DONE = built with unit or server tests (not a phone check). PARTIAL = built, with the named part
missing. OPEN = not built.

## Verification so far

`tools/check.sh` and CI pass. An Android 15 emulator checked, for the filter only: upgrade from 3.4.1, a closed tunnel
(found a restart timing bug, fixed), off/on, reboot; later Home and screen-check changes were never seen running.
**No physical phone, partner device or browser, live server or real email provider.** The proposal's acceptance
criteria that need those are all open.

## 1. Delivery and recovery findings

| ID | Finding | Status | Missing against the proposal's acceptance |
|---|---|---|---|
| R1 | Email dropped without acceptance | DONE | Real provider refusal/throttle |
| R2 | Automatic VPN starts disagree | DONE | Phone: other VPN, consent, revoked, reboot, update |
| R3 | Feed ordered by clock | DONE | Two phones |
| R4 | "Queued" shown as delivered | DONE | Phone. "No partner" is as of the Partners tab's last load |
| R5 | Same-app repeat counted as confirmation | DONE | A repeat is quiet; sequences replayed in `SequenceTest`. Misses unmeasured |
| R6 | Feed read taken as ability to notify | DONE | Phone; email fallback is now the partner's choice |
| R7 | Screenshot retry duplicated | DONE | Timeout after commit on a real network |
| R8 | Owner notices with one time lost | DONE | |
| R9 | Only the last 20 alert lines sent | DONE | A 25-alert burst on phones |
| R10 | Truncated feed looked complete | DONE | |
| R11 | Pictures pushed out summaries | DONE | Counts capped apart; 64 KB a slice bounds the bytes |
| R12 | Partner failures looked like success | DONE | Phone |
| R13 | Dead tunnel reader left "running" | DONE | Phone |
| R14 | Unbounded relay queue | DONE | Bounded (12 + 256, oldest dropped), synthetic burst test; no phone p95 or memory figures |
| R15 | Installer could skip rollback | DONE | Failed rollback tested too; run on the host |
| R16 | SMTP capability mismatch | DONE | |
| R17 | Checks and copy drifted | DONE | Android integration suite (filter restart, deliberate off, share states) in CI's emulator job |

## 2. Make the product easier to trust

| Surface | Status | Missing |
|---|---|---|
| Home: filter, permissions, delivery, action needed | DONE | Seen on a phone |
| Checks: reason, note-window countdown, delivery state, scores on request | DONE | Phone |
| Partners: direction, key ready, channel health, last fetch | DONE | Two phones plus a browser |
| Report: group repeats, show gaps and recovery | DONE | Browser check |
| Admin: backlog, failed jobs, mail capability, storage, restore check | DONE | The page checks the live data reads; a backup copy is `admin verify-backup`. No outage drill |

## 3. Detection (DETECTION.md)

| Proposed flow | Status | Missing |
|---|---|---|
| 1. Candidates with region, crop, quality, model version; sample outside the gate | DONE | Crop and frame size recorded; 2% outside sample in debug builds. No separate quality measure |
| 2. On-device verifier, bounded, records disagreement and unavailability | DONE | Ships in all builds, candidates only; **phone cost unmeasured** |
| 3. Explicit / ambiguous / ordinary / unavailable kept apart | DONE | Doubtful routes go to quiet review; "unchecked" has its own report line |
| 4. One incident per continuing scene | DONE | Tuned on nothing real: picture closeness and 10/30 minutes are first values |
| 5. Only confident explicit incidents alert | DONE | Words-only, unchecked, repeat and second-model disagreement are quiet. Misses unmeasured |
| 6. Deliver reliably | DONE | See 1 |

| "Where the pipeline loses meaning" | Status |
|---|---|
| Keep region provenance through the decision | DONE: the context bar uses the risk score of the input the body finding came from |
| NudeNet post-processing parity | DONE: `BodyCheckParityTest` against NudeNet v3's own code with OpenCV 5.1 (`tools/bench/nudenet_parity.py`) |
| Face boost and porn/hentai/sexy maximum blur distinctions | DONE: boost off; the maximum only decides whether the body check runs. What partners are told comes from the body check, words or nothing, and every label is in the log |
| A second capture is not independent confirmation | DONE |
| A missing verifier must not produce stronger certainty; text stays text evidence | DONE |

## 4. Evaluation (the proposal's order)

| Step | Status |
|---|---|
| Label policy and frozen held-out split | DONE ([`models.md`](../models.md), `bench.held_out`) |
| Reproducible harness with sequences, repeated stills, model errors, unrelated text | DONE (`SequenceTest`, synthetic findings; no crop-edge or multi-region cases) |
| Provenance and incident-state tests | DONE |
| Record-only verifier with parity and phone resource measurements | Skipped to deciding: parity done, phone cost not measured |
| Held-out comparison: current, verifier-only, candidate+verifier, abstain | DONE on saved ordinary and swimwear scores ([`models.md`](../models.md)); recall unknown |
| Then a reviewed alert-policy change | See deviations |

Metrics to report: unwanted urgent incidents per device-day, precision, recall on known positives (unknown until
there are some), quiet-review load, unavailable-analysis rate. The proposal's target (at most one unwanted urgent
incident a week, with a recall floor) is **not agreed**.

## Deviations from the proposal

| What | Why it matters | Choice before release |
|---|---|---|
| The second model decides (quiet on disagreement) before a phone measurement or positive set | Some real alerts may become quiet; cost on a phone unknown | Shipped by the owner's choice, 2026-12-02 |
| Weak repeats are quiet **before** any evaluation | The proposal says measure first, then change what partners get. Misses are unmeasured | Ship as is, or revert to alerting until step 4 is done |
| NudeNet post-processing changed outside a held-out comparison | Slightly changes what is detected; the bench reads it the same way, old saved scores don't | Keep, or revert (`fix(checks): read NudeNet's output as its reference does`) |
| One branch, not five batches | Detection and reliability would ship together | Release together, or split detection out |
| Verifier gate: at least 10 answered flags, drop half the wrong ones and no right ones | This plan's addition, not the proposal's. It needs review answers on real flags, which may never be enough | Replace with the held-out comparison once there is a positive set; until then record only |

Unchanged on purpose: a reboot or update still restarts a filter that was disconnected from outside.

## Remaining work, in order

1. Owner: the three release choices above.
2. Server first (deploy before or with the app), then the app: "Before a release" in
   [`partner-phone-test.md`](../partner-phone-test.md), two phones and a browser.
3. After release: read `ver_ms`, `flag_quiet_*` and review answers from the first export; region provenance in the decision.