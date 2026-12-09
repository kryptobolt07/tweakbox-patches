# Reddit Chat Search

- **Status:** `in-progress`
- **Updated:** `2026-12-09`
- **Patch:** `Search chat messages` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatSearchPatch.kt`)
- **Extension module:** `extensions/reddit/`

## Behaviour

The first working slice adds a **Search messages** action to an open direct or group conversation. It opens an in-chat Compose panel using Reddit's existing controls, typography, colours and result row styling. The username picker in New Chat is a reference for the search field and empty states. Back returns to the conversation and preserves the draft and timeline position.

Search is scoped to messages already loaded into the active account's visible room timeline. A trimmed, nonempty query matches plain-text message bodies by case-insensitive substring and returns a sender, timestamp and excerpt per event, newest first. A repeat event ID produces a single result. Use the same visible message projection as the conversation so edits, redactions and Reddit's visibility rules are reflected in search. Blank input shows a prompt and an unmatched query shows an empty state. The panel labels its scope as loaded messages. Switching account or room clears the query and results, including pending results.

The patch is opt-in at patch time (`default = false`). The current scaffold registers the experimental target and builds the extension module. The patch will merge the extension when the first runtime hook needs it. The action, Compose panel and search logic are planned for the next phase.

## Target

| App | Package | APK type | Experimental target | Minimum SDK |
|---|---|---|---|---|
| Reddit | `com.reddit.frontpage` | APKMirror APKM | `2026.49.0` (version code `2649050`) | 32 |

The universal bundle is the x86_64 AVD input. The arm64-v8a bundle is the phone input and release test target. Their base DEX hashes and original certificate match, so they share fingerprint research. Keep their patched outputs separate.

## Fingerprints and hooks

The scaffold has zero fingerprints and injection points. Candidate anchors for the functional patch are the unique room timeline update strings, the full `TimelineEvent` type and the native chat header resources. Record the final anchors and insertion points here after checking uniqueness on the pinned APKM. The existing `room_id` and `event_id` chat route can guide later navigation work.

## Expectations

| ID | Expected behaviour | Level | Evidence | Result |
|---|---|---|---|---|
| X1 | `Search chat messages` is off by default and advertises only the exact experimental Reddit target. | L1/L2 | Bundle metadata and Morphe Desktop patch selection | Passed for the scaffold |
| X2 | A direct or group chat opens a Reddit-styled search panel and Back restores the chat and draft. | L3 | Light and dark theme recordings on Android | Pending functional patch |
| X3 | Mixed-case input finds loaded, visible text from this room. Blank, no-match, edit, redaction, room switch and account switch cases behave as described. | L3 | Controlled chats and account switch on device | Pending functional patch |
| X4 | The query works offline and adds no network requests or persistent message storage. | L3 | Offline test of a loaded timeline and code review | Pending functional patch |
| X5 | The disabled patch adds no UI or runtime work. | L2/L3 | Default run skipped the patch. Both unsigned outputs preserve all 11 original DEX hashes. Both signed x86_64 outputs have the same SHA-256 hash and launch on the AVD. | Passed for the scaffold. Signed-in verification is pending. |

## Standing checks

| ID | Check | Result |
|---|---|---|
| S1 | Pinned or experimental targets pass `--validate` with unique fingerprints. | Universal APKM passed `--validate` with the scaffold enabled. Fingerprint validation begins with the functional patch. |
| S2 | Patch code uses no obfuscated names. | Scaffold has no app member references. |
| S3 | Disabled patch adds no UI, workers, storage or network work. | Scaffold has no injection points. Default and enabled builds passed the signed-out launch check. |
| S4 | Matching fails explicitly when anchors are absent. | No fingerprints in the scaffold. |
| S5 | Java extension code supports API 26 and later. | `buildAndroid` and `checkAndroidApi` passed. The extension module has no Java source yet. |
| S6 | Injection points catch and log failures without including chat text or queries. | No injection points in the scaffold. |
| S7 | Works alongside other applicable patches from this source. | First Reddit patch in this source. |
| S8 | User-facing strings use English `values/` resources and patch metadata follows conventions. | Scaffold metadata passed repo checks. App strings arrive with the first UI. |

## Verification record

- **Latest run (`2026-12-09`):** L0 `npm run check` and L1 `./gradlew buildAndroid` passed. At L2, Morphe Desktop 2.6.3 applied the scaffold when explicitly enabled and skipped it under default selection. Both unsigned universal outputs preserved all 11 original DEX hashes. The local reports are under `artifacts/reddit-chat-scaffold-universal.xEdxJp/`.
- **Device evidence (`2026-12-09`):** L3 smoke passed on `tweakbox-api35` (Android 15, x86_64). Morphe Desktop 2.6.3 produced byte-identical signed APKs with the scaffold disabled and explicitly enabled. Both installed as Reddit `2026.49.0` (version code `2649050`) and reached Reddit's signed-out flow without a Reddit fatal exception in logcat. See `artifacts/reddit-chat-avd.lKRyrz/` for the local reports. The signed-in chat checks and arm64-v8a release test are pending.

## Known limits

Search coverage follows the open timeline's loaded messages, which can be a subset of the SDK's disk cache. Backward history backfill, cross-room search, attachment filters and the browser extension's query syntax are deferred under T-006.
