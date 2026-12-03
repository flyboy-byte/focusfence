# Validation record

Baseline: `20a623a420d7af7f0750e720b93e06e19d82d8c8`. Checked 2026-12-02.

| Check | Result | Meaning |
|---|---|---|
| Fresh fetch of origin/main | Matches the pinned baseline | Assessment did not start from a stale local branch |
| Open PR search | None at audit start | No open implementation PR was represented as missing work |
| Eight opt-in ReassessmentProbe tests | All passed, freshly compiled/executed | Confirm the baseline behavior described in R1/R3/R5/R6/R7/R11 |
| `tools/check.sh` | Passed | Public-docs check, app JVM tests, debug build, lint, server tests |
| Normal server suite after probes | Passed; audit probes excluded | Opt-in source inclusion does not persist into ordinary builds |
| Pinned evidence links | 42 paths/line bounds validated | Source locations exist at the audited baseline |
| `git diff --check` | Passed | No whitespace errors |
| Public-content review | Synthetic inputs and code facts only | No private exports, screenshots, local notes or credentials included |

The normal app tasks used Gradle's up-to-date results; the ordinary server test suite recompiled/reran after the
opt-in probes were removed. This is not a claim of a clean-room rebuild. The opt-in probes compile against normal
server production classes, including the app's pure Kotlin policies; they use temporary stores and a fake notifier.

The probes deliberately assert current problematic behavior. They are historical evidence, not desired product
regressions, and are excluded from ordinary CI. Their source and exact command are in the adjacent README.

Not verified here: Android lifecycle behavior, actual notification delivery, provider outages, browser rendering,
Doze, VPN load/throughput, production configuration, backup restoration, installation rollback on a host, or model
accuracy. SOURCE and RISK findings must receive the specified fault-injection/device tests before being presented as
observed user failures. This packet makes no security-audit or release-readiness certification.

No runtime source, protocol, version, deployed service or release tag was changed by this PR. CI results belong to
the PR checks; they are not frozen into this document before the remote run completes.
