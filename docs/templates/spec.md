# <App> — <Feature> Spec

- **Status:** `proposed` | `planned` | `in-progress` | `shipped` | `retired`
- **Updated:** `YYYY-MM-DD`
- **App:** `com.example.app`
- **Summary:** One sentence (at most 220 characters) saying what the user gets. It is copied into `docs/specs/README.md`.
- **Reference:** Reddit Tweaks `<feature area>` (`docs/specs/<their-spec>.md` in the extension repo) | none
- **Patch(es):** `<Patch name>` (`patches/src/main/kotlin/app/tweakbox/patches/<app>/<feature>/<Name>Patch.kt`) | not started
- **Extension:** `extensions/<app>/src/main/java/app/tweakbox/extension/<app>/<Class>.java` | none
- **Compatibility:** `COMPATIBILITY_<APP>` | not pinned yet
- **Decisions:** [ADR NNNN](../decisions/NNNN-slug.md) | none
- **Plan:** [plan](../plans/active/<slug>.md) | none

Living spec: edit in place, bump `Updated:`, and keep it under ~12 KB. Put history in `docs/journal/` and choices between options in `docs/decisions/`, then link them here. Write Part A before any code, and fill Part B as the patch is built. `in-progress` and `shipped` specs must be listed in `docs/FEATURE-MAP.md` and name existing patch paths.

---

# Part A — Product

## Summary

Two to four sentences: what the feature is, who it is for and the problem it solves.

## Philosophy

The principles that make this feature good, carried over from the reference and adapted to a native app. Examples: "never lose the user's place", "local-only data", "off until turned on", "feels like the app's own feature".

## Behaviour

What the user can do and see, written as rules. Cover defaults, ordering, limits, empty, loading and error states, and every option (name, default, effect). Use **Must**, **Should** and **Could** for priority.

## Native integration

How the feature lives in the app's own UI (no web UI patterns):

| Concern | Decision |
|---|---|
| Entry point(s) | Screen, toolbar, overflow menu or long-press; where the user expects it |
| Native components reused | The app's own search field, list rows, sheets, chips, typography and colours |
| Navigation & state | Back behaviour; what is preserved (scroll, draft, selection) |
| Theming & accessibility | Light and dark themes, font scale, TalkBack labels, touch targets |
| Settings | Where the toggle lives, its default and patch-time options |

Mark what still needs confirming in the decompile as **to confirm**. Do not guess.

## Data, protocol & privacy

Where data comes from (the app's own state, its local database, server endpoints), what is stored and where, and account separation. Network use, rate limits and what happens offline. Shared protocol facts belong in the app dossier; link to them instead of repeating.

## Adaptation from the reference

| Reference behaviour | Here | Why |
|---|---|---|
| `<what the extension does>` | kept / adapted / dropped | `<native reason>` |

## Acceptance

User-level checks that decide "done", referenced as `X1`… in Part B.

## Out of scope / later

Things deliberately left out, with TODO or plan links.

---

# Part B — Implementation

Fill in once the feature is `planned`. Until then, write "Not started."

## Target

| App | Package | APK type (APKMirror / Uptodown) | Pinned versions (validated) | Experimental | Minimum known |
|---|---|---|---|---|---|
| `<App name>` | `com.example.app` | APK / APKM / XAPK | `1.2.3` | `null` (any) / none | `1.0.0` (via `--force`) |

## Fingerprints

Anchors only, never obfuscated names. One row per fingerprint.

| Fingerprint | Method role | Anchors (strings, literals, resource ids, full types) | Unique on | Notes |
|---|---|---|---|---|
| `ExampleFingerprint` | Decides whether a feed item is an ad | `string("ad_slot")`, `literal(0x7f0a0123 ~ R.id.ad_container)`, returns `Z` | `1.2.3` ✅ | `Legacy` variant below `1.1.0` |

## Hooks

| Fingerprint | Where | What the hook does | Extension call |
|---|---|---|---|
| `ExampleFingerprint` | index of filter 2 | returns early when the setting is on | `ExamplePatch.hideAds()Z` |

## Expectations

| ID | Must be true | Level | Evidence | Result |
|---|---|---|---|---|
| X1 | `<observable outcome>` | L2 / L3 | `<validate run / logcat line / UI state>` | pass / fail / not verified (reason) |

## Standing checks

Mark `n/a` only with a reason.

| ID | Check | Evidence | Result |
|---|---|---|---|
| S1 | `--validate` passes on the latest pinned and latest experimental targets; no multi-match fingerprints | `artifacts/patched/.../result.json` | |
| S2 | No obfuscated names in patch or extension code; anchors recorded above | `npm run check` (obfuscated-name advisory clean), review | |
| S3 | Disabled does nothing: settings off means no UI change, no threads, I/O or extra hook work | L3 with the setting off, plus code review of every injection point | |
| S4 | No fail-silent matching; missing code is version-gated with a logged warning | `npm run check` | |
| S5 | Extension runs on the app's minimum SDK (API 26 floor) | `./gradlew buildAndroid` (`checkAndroidApi`) | |
| S6 | Injection points catch and log exceptions; no new exceptions in logcat during use | `adb logcat` during L3 | |
| S7 | Works together with this source's other patches for the same app (and declared `dependsOn`) | patch run with all default patches enabled | |
| S8 | Strings only in English `values/`, `%s` placeholders, patch name and description follow conventions | `npm run check`, review | |

## Verification record

Name every pinned version (`npm run check` → `spec-targets`).

- **Latest run (`YYYY-MM-DD`):** levels run, app versions, device or emulator (Android version, ABI), and the result. Link the journal entry for details.
- **Not verified:** `<what and why>`.

## Known limits

- Versions where the patch is gated off, behaviours it cannot change, ABI or split-APK caveats.
