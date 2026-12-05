# Android partner parity test matrix

Use this alongside the [partner phone smoke test](../partner-phone-test.md) and the
[model scorecard](../models.md). Baseline is Android 3.6.0 and server 2.5.0. Pin the exact
app builds, server build, sensitivity, notification permissions, and test account settings for every comparison.
Run the cases with consenting test accounts and benign fixtures on an isolated instance.

## What to compete on

A partner can tell what happened, how recent the evidence is, and where the signal stopped. An owner can
verify the scope and visibility of the checks. [Ever Accountable’s sample report](https://support.everaccountable.com/hc/en-us/articles/115003492372-Can-I-see-a-sample-Accountability-Report)
documents interruptions alongside incidents. [Accountable2You’s Reports App](https://support.accountable2you.com/article/842-manage-alert-settings)
documents push for highly questionable activity. These are product benchmarks. Measure each app’s observable behavior
before making comparative speed or coverage claims.

| Outcome | Focus Fence baseline | Evidence that would change the next decision |
| --- | --- | --- |
| Partner can explain an interruption | The report distinguishes silent devices, incomplete data and available summaries. | If readers misinterpret a gap as a clean period, fix the report label before adding detection sources. |
| Partner sees a timely important alert | The app polls, and can fall back to email when eligible. The server has durable feed receipts. | If upload is quick and screens-off observation is consistently late, investigate the partner notification path. Compare a push pilot against polling if that delay remains material. |
| Screens are observed within the agreed scope | Optional visible checks use Android accessibility. The released app still uses display-wide screenshot capture after checking the active window. | A repeatable out-of-scope capture is a privacy failure. Record the Android version and scenario so the owner can revisit the window-only capture tradeoff. |
| A deployment can recover access safely | The server supports backup access preflight when the operator has an authoritative newer copy. | Measure recovery and offboarding in staging before making managed-pilot promises. Company-owned device enrollment and delegated roles are a separate product track. [Accountable2You organization offering](https://www.accountable2you.com/business/) |

## First physical run

Use phone A as the monitored device and phone B as its partner. Start with the released build on both phones.
Use a partner browser as a second view. Review results before adding a candidate build so changes in tooling or setup
are visible. For each scenario record the expected observation, whether it occurred, and a timestamp in UTC.
Share counts and elapsed times. Keep raw exports, account links and images local.

| Case | Change one thing | Record | Pass condition for the run |
| --- | --- | --- | --- |
| Delivery | Trigger a benign supported protection change with B awake, then repeat with B locked and notifications allowed. Repeat with notifications denied and the backup channel configured. | Times for action, server acceptance, B seeing the notification or provider acceptance, and B opening the report. Keep the channels separate. | Each supported scripted event appears once in the feed. Record missing and late alerts, including the elapsed observation window. |
| Retry and report | On staging, interrupt the owner's network during a benign change. Use the existing synthetic retry test to exercise response loss after server commit. Inspect the report after return and after a report key rotation. | Missing or duplicate feed entries, recovery interval, and whether readable history remains visible for an authorized browser. | The commit/retry case yields one incident. A browser with both keys can read both eras. An unavailable era is visible as a gap. |
| Network and power | Run the same benign lookup sequence on steady Wi-Fi and through a Wi-Fi-to-cellular switch. Repeat both with Battery Saver off and on. Alternate order and match phone, resolver mode, signal conditions, and screen state where possible. | Final relay failures, expired queue work, query latency, time to recover, and successful and failed syncs. Mark the actual mode transition. | No persistent freeze after a validated link returns. Report both failure counts and denominators. Separate queue expiry from upstream failures. |
| Capture coverage | Show a benign reference in each priority app, then run the same case with a hidden toolbar, unavailable window, keyboard, or split-screen neighbor. Exercise screen-off and app-switch transitions separately. | Attempted, unavailable, and actually observed cases by app and Android version. Record time per usable capture and any scope refusal. | No out-of-scope retained or shared content. Intentional unavailable cases stay out of the detector accuracy denominator. |
| Policy and cost | Replay the same permitted, labeled inputs through baseline and one candidate. Exercise ordinary imagery, synthetic risk outputs, a missing verifier, and repeated scenes as separate cases. | Whether an observed input was classified, held for review, or alerted. Record verifier runs, wall time and CPU on the same hardware. | No new alerts on the pinned benign release-gate cases. Existing positive policy fixtures still pass. Model recall stays unknown until suitable held-out positive evidence exists. |

Start with five repeated delivery or transition cases per condition to find obvious failures. Keep all trials in the
denominator and record the observation timeout for missing events. Wait for at least 20 successful observations in a
condition before showing a first p95, and include its sample size and failure count. This is a local pilot check.
Larger cross-device runs are needed for a public service target.

## Prioritized hypotheses

1. **Network handoff increases queue expiry.** Compare the steady-link and handoff cells within each power setting.
   A failure that reproduces through handoff with both settings points toward link recovery. A failure that reproduces
   on steady links only in Battery Saver needs a different investigation. Keep the comparison conditional on equivalent
   signal and workload.
2. **Partner delay comes after the feed commit.** Compare action-to-acceptance and acceptance-to-observation
   distributions independently. A late upload and a late notification need different changes.
3. **Capture eligibility limits more cases than model scoring.** Track missing and refused inputs first. Improve a
   measured extraction or geometry gap in one app before changing a detector or threshold. Use record-only
   experiments on a pinned replay set and keep groups separated by source and session.
4. **Verifying only the deciding crop reduces device work.** For crop fixtures, compare baseline and candidate
   deciding outputs and incident decisions, then compare `ver_runs`, `ver_cpu_us` and `ver_ms`. Keep whole-input
   cases as a control. A lower cost with identical deciding inputs and outcomes supports the change.

Use explicit session bounds with the installed app’s export.

```sh
python3 tools/analyze_logs.py export.zip --detection-scorecard --since "$START_UTC" --until "$END_UTC"
```

Set both bounds as ISO timestamps with offsets. The scorecard reports local observations. Use both phones and the
server for delivery attribution. Keep the current thresholds until comparable evidence supports a change.
