# Reddit — Chat Search implementation and verification

- **Parent:** [Chat Search](README.md)
- **Updated:** `2026-12-13`
- **Verified:** `2026.49.0`
- **Summary:** Redesign tasks, prototype evidence, offline checks and remaining device tests.

# Part B — Implementation

## Target

| App | Package | APK type | Experimental pin | Device targets |
|---|---|---|---|---|
| Reddit | `com.reddit.frontpage` | APKMirror APKM | `2026.49.0` (2649050), min SDK 32 | Universal input for x86_64, arm64-v8a input for the phone |

## Execution plan

R01–R06 and C01 cover the next offline build. C02 requires a separate decision. A and B record prototype work.

| ID | Task | Files | Depends on | Verify | Status |
|---|---|---|---|---|---|
| R01 | Map Chats home variants, insertion row and session ownership without an open room | Fingerprints.kt, ChatSearchPatch.kt | B01 | One unique match per hook, session and native navigation available from home | todo |
| R02 | Separate home and room entry, state and return paths | ChatSearch.java, ChatSearchMode.java, ChatPeople.kt | R01 | X10, no room model needed at home | todo |
| R03 | Give each avatar one image or placeholder and reset on recycle | ChatSearchRows.java, ChatPeople.java, ChatPeople.kt | A05 | X11 with cached, missing and delayed images | todo |
| R04 | Preserve scrollable content tabs across query changes | ChatSearchMode.java, ChatSearchRows.java, Fingerprints.kt | R02, R03 | X12, direct and group, empty and typed | todo |
| R05 | Bind anchored menu, pickers and stable IDs to fixed scope | ChatFilters.java, ChatQuery.java, ChatSearchIndex.java | R02 | X13, OR, duplicate names, inclusive dates and filter-only queries | todo |
| R06 | Check performance and package one user test build | ChatCache.java, verification record | R04, R05, C01 | X14, L0–L2, enabled and default x86_64 | todo |
| A01 | Trace timeline, paging and session ownership | [Dossier](../../apps/reddit/README.md#chat) | — | Compare the presentation snapshot against the SDK [note:chat-search] | done |
| A02 | Define stage A and acceptance criteria | [Product](README.md) | A01 | Review X1–X7 | done |
| A03 | Register the opt-in patch, extension and pin | ChatSearchPatch.kt, Constants.kt, extensions/reddit | A02 | L0–L2 with explicit enable and default control | done |
| A04 | Validate text, sender, time, IDs and session boundaries | ChatSearchIndex.java, ChatSearchPatch.kt | A03 | L2, edited and removed messages, room and account isolation | todo |
| A05 | Replace dropdown with full screen, recents, coverage, day headings and avatars | ChatSearchMode.java, ChatSearchUi.java, strings.xml | A04 | X2, X3, X6 with rapid typing and large snapshots | done |
| A06 | Connect result jump, match navigation and reopen to the new screen | ChatSearch.java, ChatSearchMode.java | A05 | X4 with a result outside the viewport | done |
| A07 | Add the group Members tab, Host badges and profile navigation | Fingerprints.kt, ChatSearchPatch.kt, ChatSearchMode.java | A05 | X5 in a joined group and a direct chat | done |
| A08 | Highlight matches in bubbles and cache spans while active | ChatSearchHighlight.java, Fingerprints.kt | A06 | Preserve links and mentions, clear highlights on close | done |
| A09 | Verify enabled and default builds on both ABIs | Verification record below | A06, A07, A08, R06 | L3 on emulator and phone, record X1–X7 and S1–S8 | todo |
| B01 | Read visible joined chats from the active session and open results | ChatCache.java, ChatCache.kt, ChatPeople.kt | A06 | Validate SQL scope and patch bridges | done |
| B02 | Add filters, phrases, boolean operators and date ranges | ChatQuery.java, ChatFilters.java | B01 | Synthetic query checks | done |
| B03 | Exercise cache, navigation and filters in one device pass | Verification record below | B01, B02, R06 | X8–X14 on x86_64 first | todo |
| C01 | Unify local reader and verify room parity | [History](history.md) | R02 | H1, H4 | todo |
| C02 | Prove account store and safe gap scheduler before opt-in | [ADR 0010](../../decisions/0010-reddit-chat-search-index-and-coverage.md) | C01 | H2–H5 | todo |

See [Kotlin fingerprints and hooks](hooks.md).

### Implementation constraints

- Confirm the active Chats list in both home variants and its lifecycle. Use a real layout slot. If a variant lacks a reliable hook, record the gap before implementing. Leave native list controls and empty states accessible.
- Snapshot scope once at entry. Keep account, optional room, query, applied filters, unfinished picker, tab and scroll anchor distinct. Key work by session and revision. Drop late results and clear views on detach.
- Measure cold open, warm queries and rapid edits with 20,000 synthetic rows. Verify no cache scan on home render, no SQL, image decoding or message indexing on the UI thread, one cache read per unchanged snapshot and binding only visible rows. Bound edit work too. Check cancellation, recycled rows, cache invalidation and memory after closing.

## Dead ends

- `@v2026.49.0` The design in `6b89d76` assumed a bottom sheet with Apply. The follow-up screenshots show a menu anchored to the sliders button and a scrollable category row. Use a single anchored menu and commit individual choices. The sheet was never built.

- `@v2026.49.0` Build `5fc6d84` buried global search in a room switch and changed scope on media selection. The user requested global entry from Chats home and Discord-style browse and result modes. Retire the permanent filter strip and per-filter popups.
- `@v2026.49.0` The user reported an overlapping Snoo. The prototype sets fallback backgrounds on multiple avatar children. Verify the exact layer and adjacent button bounds before fixing. Use one exclusive placeholder.

- `@v2026.49.0` The first dialog sheet felt detached from the header. The dropdown prototype proved the motion and jump but lacked room for avatar rows, dates and members. Keep the motion and match bar in the full screen.
- `@v2026.49.0` Reply quotes provide no jump path in this build. Use the same scroll event as an event deep link. See the [prototype journal](../../journal/2026-12-09-reddit-chat-search-screen-and-details.md).

## Expectations

| ID | Must be true | Level | Evidence | Result |
|---|---|---|---|---|
| X1 | Experimental pin and opt-in default | L1–L2 | Compatibility, enabled and default results | Pass |
| X2 | Header opens the screen in all themes and preserves the draft | L3 | Full screen opened in a signed-in direct chat | Themes and populated draft pending |
| X3 | Correct highlights, rows, grouping, edits, redactions and session boundaries | L3 | Mixed-case match, no match, clear and retype on emulator | Partial, avatar fallback and boundary cases pending |
| X4 | Jump, flash, step, reopen with previous query | L3 | Selection, count and reopen on emulator | Partial, offscreen jump and stepping pending |
| X5 | Members tab in groups, profile opens | L3 | Bridges validated | Group device check pending |
| X6 | Offline, no persisted messages or search requests | L3 + review | In-memory worker, no network client | Pass for loaded text on emulator |
| X7 | Applying defaults leaves chat intact | L2–L3 | DEX comparison and stock header | Pass on emulator |
| X8 | All chats respects joined and hidden state, edits, account and coverage | L3 | Synthetic SQLite fixtures | Pending on device |
| X9 | Filters combine with text and cross-room navigation opens the right message | L3 | Query tests and bridge validation | Pending on device |
| X10 | Global starts on Chats home, with a working return path and no room dependency | L3 | Home and cross-room walkthrough | Proposed |
| X11 | Exactly one avatar or fallback, separate from buttons on recycled rows | L3 | Overlap reported on prototype | Open |
| X12 | Horizontal tabs reveal selection and preserve content and scroll on type, filter and clear | L3 | Direct and group walkthrough | Proposed |
| X13 | Anchored menu supports one-step selection, cancel, removal and fixed room scope | Unit + L3 | Filter matrix and walkthrough | Proposed |
| X14 | No idle scans, stale results or UI-thread indexing | Fixture + L3 | Timings and scroll checks | Proposed |

## Standing checks

| ID | Check | Evidence | Result |
|---|---|---|---|
| S1 | Unique fingerprint matches | Enabled run with `--validate` | Pass on universal APKM |
| S2 | Stable anchors and types | Kotlin and generated references reviewed | Pass |
| S3 | Disabled has no UI or work | Zero applied patches, identical DEX, stock header | Pass on emulator |
| S4 | Fail on missing matches | `match()` review and repo checks | Pass |
| S5 | Extension API 26 floor | `./gradlew buildAndroid check`, Android lint | Pass |
| S6 | Exception handling and private logs | Hook review and filtered logcat | Pass on tested prototype paths |
| S7 | Other patches for Reddit in this bundle | First Reddit patch | n/a |
| S8 | English resources and patch naming | Resource and metadata review | Pass |

## Verification record

- **2026-12-09** — The dropdown prototype ran on the signed-in Android 15 x86_64 emulator. See the [journal](../../journal/2026-12-09-reddit-chat-search-screen-and-details.md).
- **2026-12-12** — `./gradlew buildAndroid check` passed. Morphe Desktop 2.6.3 validated both builds from the universal `2026.49.0` APKM. Reproduce with the commands below. Evidence lives under `artifacts/patched/original/<run-id>/`.

```bash
scripts/patch-apk.sh --quiet analysis/com.reddit.frontpage/2026.49.0/original.apkm -- --striplibs=x86_64 -e "Search chat messages"
scripts/patch-apk.sh --quiet --no-build analysis/com.reddit.frontpage/2026.49.0/original.apkm -- --striplibs=x86_64
```

| Run ID | Selection | Result |
|---|---|---|
| `20261212-203356-0sgaIx` | Default | Stock header on the signed-in emulator, all 11 DEX hashes matched the base |
| `20261212-203412-ePyYc4` | Enabled | Reproduced an invisible result list after clear and retype |
| `20261212-203911-2nyOCJ` | Enabled after fix | Requested patch applied, zero failures. Passed the regression sequence online and offline |
| `20261212-204111-xRjEk4` | Final default | Zero applied, zero failures. All 11 DEX hashes matched the base again |

**L3 regression sequence** — Install with `adb -s emulator-5554 install -r <run-dir>/original-patched.apk` on `tweakbox-api35` (Android 15, x86_64). Open an already-read conversation, search for a visible word with changed case, verify the excerpt, append a nonmatching suffix, clear and retype. Tap the first row and check the selection count, reopen results and close. Repeat offline after loading the chat. Both runs passed with no `TweakboxChatSearch` warnings or crash entries. Connectivity was restored.

- **2026-12-13** — Full screen `20261213-134329-fEEU12` passed the signed-in direct chat sequence through mixed case, no match, clear, retype, select, reopen and clear recents on x86_64. Avatars were missing in manual review.
- **2026-12-13** — Batch `20261213-135800-v27jRI` passed Gradle check, patch validation, rebuild and signing for x86_64. Local fixtures passed 16 query checks on 20,000 synthetic rows (including a filter across OR and filter-only results) and all three SQL projections against mixed synthetic rooms. These checks exercise logic independently of the app schema.
- **Next build** — After R06, hand the [single manual pass](screens.md#one-manual-pass) to the user. Record results by run ID. Check visibility and account isolation with synthetic fixtures. Arm64-v8a needs its own build and separate evidence.

## Known limits

Prototype coverage varies by entry. Recheck the schema and Compose keys on every pin change. Verify links and mentions with bubble highlights active [note:chat-highlight]. The excerpt emphasizes the first positive search term. Cached avatars can miss and use the app's default image.
