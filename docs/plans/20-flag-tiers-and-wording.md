# Plan 20: fewer wrong flags by site and app, honest review cards, and the logs to judge them (2026-12-01)

**Status:** built 2026-12-01 on local `main` (parts 0-4 and 6), not released; part 5 not built (bench first). Bars are the starting values in `dns/SiteTier`. Not done: telling partners which apps get a higher bar (Claude's default: documented, no new integrity key, which would alert every partner once on update).
**Order:** 0, 1, 2, 3, 4, then 5 only if the bench says so. Each part can ship alone. Don't release before the 3.3.0
phone checks ([`releases/3.3.0.md`](../releases/3.3.0.md)).

Rules that hold for every part:
- Detection logic stays in `dns/` (pure, JVM-tested); `monitor/ScreenCapture` only supplies the app, its group and the
  site.
- Any bar that changes is written down with the date and the reason in `research/ai-detection.md` (FlagPolicy's rule:
  no quiet retuning). The values come from logs (part 0), not guesses.
- Explicit words, alert-level words (`FlagPolicy.inContext`) and nudity at `FlagPolicy.SURE` (0.60) or more keep
  flagging everywhere. Only weak findings are affected.
- Public-repo rule: tests and docs use made-up cases; nothing from an export.

## What a real export showed (no content, mechanism only)

- A weak nudity finding was held, the 4 s second look saw the same video scene, and it flagged as `repeat`. The second
  look drops moving frames, not a scene that lasts a few seconds.
- On that frame the body check also scored a female face high, so a narrow "male chest beats female breast, no woman's
  face" rule would **not** have applied. That rule moves to part 5 (bench first).
- The browser's address (YouTube) was recorded about two minutes before the shot. A site tier read from the address bar
  would have applied.

---

## 0. Logs to judge this while the filter runs (first)

The maintainer keeps running the filter and sends exports. Each part below must be judgeable from them before a bar
goes live.

**0a. Offline replay, no app change (`tools/`).** A script (or an `analyze_logs.py --plan20` section) reads an export's
`shot` records (`parts`, `held`, `why`, `cap_t`, review answers) and `url` records, and prints for every flag and every
held finding:
- the site (the browser's last address before the shot) or the app, and its tier under this plan;
- what parts 2-4 would have decided, for each candidate bar (0.40 / 0.50 / 0.60);
- the owner's review answer (right / wrong / none).
Summary at the top: flags kept vs dropped per tier and bar, split by answer. Dropped flags answered "right" are the cost
and are listed in full. Works on exports from 3.3.0 on (they carry `parts` and `held`).

**0b. Record-only fields in the app (next release).** Added to the `shot` record (`LogEvents.shot`; add-only, update
`docs/specs/event-log.md` and `LogSchemaTest`):

| Field | What | Why |
|---|---|---|
| `site` | Host in the browser's address bar, read in the same accessibility pass as `pictureBoxes`, just before the shot | Part 2 for browsers; replay no longer guesses from older `url` records |
| `tier` | `youtube` / `medium` / `standard` / `games` | What the plan would apply |
| `would` | What the tier rules would decide (`flag`, `held`, `dropped`), **recorded only, nothing changes** | Compare with `why` in real use before switching on |
| `same_frame` | On a recheck: the image hash equals the held capture's | Measures how often "repeat" is the same scene, not a second sighting |

Size: 0a about two hours; 0b about two hours with tests. Battery: none (no new captures; the address read reuses the
tree walk already done for picture bounds).

## 1. Review cards say what happened (`ReviewActivity`, strings)

**Problem.** Every card's title is the first model's word (`review_meta`: app · "porn 84%" · time). On a card that
wasn't flagged it reads as a flag; on a flagged one it differs from what partners were told
(`FlagPolicy.partnerLabel`, e.g. "female breast exposed 38%").

**Change.**
- Not flagged: drop the label and score from the title; status line "Not flagged. Nothing was sent."
  (replaces `review_status_local` "Only on this phone.").
- Flagged: the title uses `partnerLabel`, the same words partners got.
- The breakdown lines (part of the screen, body check) stay as they are.

| Question | Answer |
|---|---|
| Where | `ReviewActivity` (lines ~93-104), `strings.xml` (`review_meta`, `review_status_local`), `dns/ReviewPolicy` if the label needs the stored body result |
| Older cards | Saved before the queued flag was recorded: `ReviewPolicy.queued` is null; keep today's wording for them |
| Size | Under an hour |

## 2. YouTube tier, in the app and in browsers (`dns/FlagPolicy`, new pure `dns/SiteTier`)

**Idea (maintainer).** YouTube moderates nudity hard, so a weak match there is more likely a mistake. It gets the
highest bar, in the YouTube app and on youtube.com in any browser.

| Question | Answer |
|---|---|
| Which | App `com.google.android.youtube`; sites `youtube.com`, `m.youtube.com`, `www.youtube.com`, `youtu.be` (by `Blocklist.normalize` host, not a substring) |
| Browser site | The `site` read at capture time (0b). No fresh address (unread, other app, address bar hidden in full screen) → standard rules. Never an older address: a tab switch to another site must not inherit YouTube's bar |
| Bar | Weak nudity flags only at or above the YouTube bar (value from 0a; 0.50 floated). Suggestive doesn't flag on YouTube |
| Repeat path | The bar applies on the second look too, or a held finding still flags as `repeat` |
| Not covered | YouTube Kids is already strict; embedded YouTube players on other sites use that site's rules |
| Partners | The report says which apps and sites get a higher bar (like `WatchScope.describe` for exclusions) |
| Tests | `FlagPolicyTest`/`SiteTierTest`: app and each host; stale or missing address → standard; repeat at the bar; in-context and SURE override |
| Size | Half a day with tests |

## 3. Other app tiers (`dns/WatchScope`)

| Tier | Apps | Weak findings |
|---|---|---|
| Medium | Instagram, Facebook, TikTok (apps and sites) | Higher bar than standard, lower than YouTube (value from 0a) |
| Standard | Reddit, X, Telegram, Discord, Snapchat, messaging, unknown apps, every other site | Today's rules |

- **Private messages.** Instagram, Facebook and Snapchat have unmoderated DMs inside the same app, so they are never
  above medium. Whether medium is safe for them is decided from 0a.
- **One list.** Extend `WatchScope.KNOWN`/`group` with a tier rather than start another package list.
- Size: an hour once part 2 exists.

## 4. Games

- Android's `CATEGORY_GAME` (`WatchScope.group` already maps it to `GAMES`).
- Weak findings don't flag; explicit words, alert-level words and nudity at 0.60 or more still do (games have chat and
  in-game browsers).
- The category is declared by the developer: many games leave it blank, and an adult game can claim it. A hint, so a
  very high bar, not "off". Partners are told, as in part 2.
- Size: an hour once part 2 exists.

## 5. Male-chest check (bench first, maybe)

`BodyCheck.confirm` takes the highest explicit part at or over 0.30 and never compares `FEMALE_BREAST_EXPOSED` with
`MALE_BREAST_EXPOSED`. A narrow rule (needs no woman's face) misses real cases; a looser one (the two chest scores close)
risks dropping real nudity. The bench holds ordinary photos only (no explicit downloads), so it can measure fewer wrong
flags but not lost catches. Build only if 0a and the bench show wrong flags this would remove that parts 2-4 don't.

## 6. Less blur on the partner picture (`dns/ShotBlur`, server `report.js`)

**Ask (maintainer, 2026-12-01):** less blur in the next update.

**Today.** `ShotBlur.MAX_EDGE` = 48 px on the long edge, area-averaged, then one 3×3 box blur. History (D-025): 24 px
with two blurs showed colours only; 96 px unblurred was compared and rejected as too close to a clear image. The rule
that stays: a partner never receives a clear image of explicit content.

| Option | Change | Server | Note |
|---|---|---|---|
| A | 48 px, no box blur | none | Smallest step; sharper edges at the same detail |
| B | 64 px, one box blur | release first: `report.js` `SHOT_MAX` is 48 and refuses anything larger | About 1.8× the pixels |
| C | 64 px, no blur | as B | Between B and the rejected 96 px |

- **Choosing.** A local comparison sheet of the bench's ordinary photos at today's setting and A, B, C (`tools/bench/`,
  never committed images), for the maintainer to pick from.
- **Order for B or C.** Server first (raise `SHOT_MAX`, keep refusing anything over the new ceiling), deploy, then
  the app. An older server would silently drop larger pictures, so the app sends the larger size only when the server's
  version says it accepts it, or the release notes say to update the server first.
- **Also update:** `ShotBlurTest` (the size ceiling), the `ShotBlur` comment, D-025 (a dated amendment), the owner's
  preview (`ShareQueue.preview` already shows exactly what is sent), the privacy text in the README if it names 48 px.
- **Size:** A under an hour; B or C half a day with the server release.

## Open

- ~~Blur option A, B or C (part 6)~~: **A chosen (maintainer, 2026-12-01)**, "for now": 48 px, no box blur. App
  release only (the owner's phone does the blur); no server release, partners need no update. B and C stay on file.

- Bar values for the YouTube and medium tiers (from 0a).
- Whether "repeat" should need a changed frame (`same_frame`, 0b) or stay as it is.
