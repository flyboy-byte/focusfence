# Focus Fence docs

Where things stand is [`../STATE.md`](../STATE.md); how to work here is [`../AGENTS.md`](../AGENTS.md); the code's shape
is [`../CLAUDE.md`](../CLAUDE.md). Why things are the way they are: [`../DECISIONS.md`](../DECISIONS.md).

| Path | What it is |
|---|---|
| [`network.md`](network.md) | Every network connection the app can make, with its switch and default; a test keeps it complete. |
| [`audit.md`](audit.md) | Every permission and promise, the code behind it and the test that proves it; promises with no test are listed. |
| [`threat-model.md`](threat-model.md) | What the owner, a partner, the server operator, the network and someone holding the phone can read, change or fake. |
| [`fdroid.md`](fdroid.md) | F-Droid playbook: blockers, what was checked, the submission and release steps. |
| [`models.md`](models.md) | The screen-check models: what ships, how they decide, how candidates are judged, and why none was added (D-045). |
| [`HANDOFF.md`](HANDOFF.md) | The latest session's handoff: what's live, what's next, what's parked. Read after `STATE.md`. |
| [`architecture.md`](architecture.md) | How the app works as built, and why the non-obvious parts are that way. |
| [`plans/`](plans) | One file per piece of work, numbered. Current: 29 easier everywhere (scoped), 21 reliability and quiet review, 20 site tiers, 19 filter restart and cleanup (released in 3.3.0, except the key change groundwork), 18 second-look audit (scoped), 17 screen text and screenshots, 15 repo health, 13 partners, 14 groups, 16 outside API (parked), 11 F-Droid, 12 partner options. Older plans are dated history. |
| [`specs/`](specs) | Formats and behaviour that code must match: `event-log.md` (the logs), `bundles.md` (block lists), `friction-tiers.md` (strict mode levels). `accountability-architecture.md` and `device-owner.md` are historical. |
| [`site/`](site) | The public pages (privacy, limits, server), published to GitHub Pages. |
| [Competitor parity review](reviews/2026-12-04-competitor-parity.md) | Android accountability and enterprise operations compared with Accountable2You and Ever Accountable. |
| [`reviews/2026-12-02/`](reviews/2026-12-02/) | Code-grounded reliability reassessment: 17 findings, opt-in synthetic probes, acceptance criteria and implementation order. |
| [`research/`](research) | Dated research notes; `ai-detection.md` and `ui-design.md` are still referred to. |
| [`audits/`](audits) | The August 2026 outside research, checked against the code in `audits/findings.md`. History. |
| [`releases/`](releases) | What a release changed, why, and how to check it, when a changelog line isn't enough. |
| [`partner-phone-test.md`](partner-phone-test.md) | Five checks with two phones, for after a release that touches alerts. |
| [`benchmarks/`](benchmarks) | Battery and CPU measurements. |
| [`parked.md`](parked.md) | Ideas set aside, with what would reopen each. |
| [`public-release.md`](public-release.md), [`signing-key-custody.md`](signing-key-custody.md), [`partner-lock-direction.md`](partner-lock-direction.md) | Going public, the release key, and the partner-lock reasoning. How changes land is in `../AGENTS.md`. |
| [`archive/`](archive) | Superseded docs, kept for their history. |
