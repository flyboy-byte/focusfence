# Contributing

Thanks for looking. Focus Fence is small and has one active maintainer, so a few habits keep things easy.

## Before you start

- Read [`STATE.md`](STATE.md) for where things stand and [`DECISIONS.md`](DECISIONS.md) for why. Some things that look
  like gaps are on purpose: the filter only ever sees DNS, partners never get a clear screenshot, and nothing is ever
  enforced against the phone's owner (they can always turn things off; partners are told).
- For anything bigger than a bug fix, open an issue first so we can say whether it fits. There are forms for bug
  reports, feature requests and feedback; the app's Settings → Feedback & bug reports fills in versions.
- The repository is public: never paste logs, log exports or screenshots into an issue or PR. Log exports hold
  everything the phone recorded; describe a problem in your own words, or as counts.
- Detection changes (word lists, score bars) come with a reason: a case it missed or a false alarm, written up in
  [`docs/research/ai-detection.md`](docs/research/ai-detection.md) or the plan, without private details. Thresholds
  aren't retuned quietly.
- Screenshot-check changes are measured on the public-photo bench ([`tools/bench/`](tools/bench)) before and after:
  fewer false flags **and** at least 95% of known catches kept (D-045). Fewer flags bought by catching less is not an
  improvement. Say which numbers changed in the PR.
- **Never download, commit or link explicit images**, for tests or anything else. The bench uses ordinary public
  photos (people, sport, swimwear) and leaves out any whose caption mentions children.
- New or changed models: read [`docs/models.md`](docs/models.md). A model's licence must fit AGPL-3.0, its licence note
  goes next to the file, and it starts record-only.
- Security problems go through private reporting, not issues: see [`SECURITY.md`](SECURITY.md).

## Building

JDK 17 or 21 and the Android SDK (platform 36).

```sh
./gradlew testDebugUnitTest assembleDebug lint   # app
./gradlew -p server test                         # server
tools/check.sh                                   # all of it, plus the public-docs check
```

A few Android integration tests (`app/src/androidTest/`) run on an emulator in CI, and `tools/e2e_phone.sh` switches
Android users and turns the screen off there. Decision logic lives in `app/src/main/java/app/focusfence/dns/`, free of Android
types, so it can have JVM tests: put new logic there and test it. The server compiles that folder too.

**Changing what the app and server send each other** (a path, a JSON field, a signature format) means raising
`dns/Protocol.LEVEL` and adding a compatibility suite for the new level under `server/src/test/.../compat/`. The old
suites must keep passing: app and server support each other two levels back (D-041).

## F-Droid

The app is listed there and F-Droid builds it from source, so a change to build inputs (repositories, flavours,
dependencies, permissions, network hosts) needs a yes from the maintainer first: [`docs/fdroid.md`](docs/fdroid.md).

## Pull requests

- One change per PR, branched from `main`. We squash-merge, and CI must pass.
- **The title is what users read.** It becomes a line in the changelog and in the app's "What's new", so write it
  plainly for someone using the app, with a type in front: `feat: block notices for gambling sites`,
  `fix(server): …`, `docs: …`.
- Say how you tested it: on a phone, or tests only.
- Don't bump the version number. The maintainer makes releases.

The maintainer pushes small changes straight to `main` and uses PRs for risky ones (D-043; the table is in
[`AGENTS.md`](AGENTS.md), "How changes land").

## Licence

Focus Fence is AGPL-3.0 (since 2.22; D-038). By sending a pull request you agree your change is published under it.

AI agents working in this repo: read [`AGENTS.md`](AGENTS.md) and [`CLAUDE.md`](CLAUDE.md) first.
