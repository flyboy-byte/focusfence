# Plan 18: a bigger second look at uncertain screenshots, on the phone or a server (2026-11-30)

**Status:** scoped only, nothing built. **Decided (maintainer, 2026-11-30):** if this is built, it runs **on the
phone** for now. The server version below is written down so it can be judged later; it is parked.

## The idea (both versions)

1. A clear finding alerts as it does today.
2. An uncertain one is held.
3. Every couple of hours, or on the charger, bigger models than the live ones look at the held pictures.
4. Only what they confirm goes to partners.

Waiting makes slow models usable: seconds per picture don't matter when nobody is waiting. Which models, and whether any
of them earns its size, comes from the bench (`tools/bench/suite.py`, results in `research/ai-detection.md`). A second
opinion that cuts false findings also drops some that should be kept, and what it drops among explicit pictures is not
measured.

## On the phone (the chosen direction, not built)

| Question to settle | Starting point |
|---|---|
| Which model(s) | Whichever the bench favours; Apache-2.0 or AGPL-compatible only |
| Runtime and size | ONNX Runtime or a TFLite conversion; bundled, or downloaded once on Wi-Fi with a checksum. Candidates are 22 to 100 MB each |
| Speed, memory, battery | Not measured on any phone. First step: time one model on a real device |
| Held pictures | Encrypted at rest in app storage, deleted once judged, never in an export |
| Never silent | If the audit can't run (no model, killed, too old after a few hours), the finding goes out as it would today, and the report says why |
| What the owner sees | Both scores on the review card, so wrong rejections can be spotted |
| Loosening | Turning the audit on removes some alerts, so partners are told and the PIN rules apply |

Order: time a model on a phone, then run it in **record-only** mode (scores logged, nothing held back), then decide from
an export whether it may reject anything.

## On a server (parked)

### What it would change

- **A promise changes.** Today a server relays only ciphertext (D-023) and partners get a 48 px blur. A model can't judge
  that blur, so the server would receive readable screenshots: chats, and other people's faces from video calls.
  That needs a new decision record, a protocol level (D-041), an opt-in screen, and a rewritten privacy page.
- **Whoever runs the server can see the pictures** and can decide every verdict. If the watched person runs it, the audit
  proves nothing. It only makes sense where someone else is trusted to run it.
- **Legal duties.** Pictures from calls and chats can show anyone, possibly children. Get legal advice on holding and
  reporting duties before accepting a single upload.

### Capacity (measured)

A 4-core x86 server, two threads per model, random input, so speed only:

| Model | Seconds per picture |
|---|---|
| Marqo ViT-tiny | 0.10 |
| Falconsai ViT (int8) | 0.25 |
| NudeNet 640m | 0.61 |
| AdamCodd ViT (int8) | 0.83 |

About 650 MB peak with each loaded in turn. For the few held pictures one phone makes in two hours, a small server is far
more than enough. Many phones at once was not tested.

### Pieces, if reopened (estimates)

| # | Piece | Size |
|---|---|---|
| 1 | Decision record, threat model, legal advice | before any code |
| 2 | Upload endpoint: signed by the device key, size and rate limits, picture kept in memory only, nothing logged but counts | about a day |
| 3 | Scoring worker with pinned model files, its own user and resource limits | about a day |
| 4 | App: opt-in, queue, retry, and the same "never silent" fallback as on the phone | about a day |
| 5 | Privacy page, server docs, protocol compat tests | half a day |

### What would reopen it

The phone version proves too slow or too big on real devices, **and** the people sharing the pictures agree to a named
operator seeing them.
