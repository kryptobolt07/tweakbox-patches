# <App> — <Patch name> Spec

- **Status:** `draft` | `in-progress` | `shipped`
- **Updated:** `YYYY-MM-DD`
- **Patch(es):** `<Patch name>` (`patches/src/main/kotlin/app/tweakbox/patches/<app>/<feature>/<Name>Patch.kt`)
- **Extension:** `extensions/<app>/src/main/java/app/tweakbox/extension/<app>/<Class>.java` | none

Living spec: edit in place, bump `Updated:`, never append dated diaries. Keep it under ~10 KB.

## Behaviour

What the user gets, in two to four sentences, and every option the patch exposes (name, default, effect).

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

- **Latest run (`YYYY-MM-DD`):** levels run, app versions, device or emulator (Android version, ABI), and the result.
- **Not verified:** `<what and why>`.

## Known limits

- Versions where the patch is gated off, behaviours it cannot change, ABI or split-APK caveats.
