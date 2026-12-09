# Verify Loop (Tweakbox Patches)

The workflow for building, fixing and verifying a patch, written for any agent or contributor.

**Goal:** ship patches that apply cleanly to the pinned app versions, change exactly what they say, and leave the app untouched when disabled, without the user having to check every change by hand. Every "pass" needs a command and a result. Anything you could not check is reported as **not verified (reason)**, never as passed.

**Companion references:** `docs/guides/patch-conventions.md` (rules), `docs/guides/reverse-engineering.md` (finding anchors), `docs/guides/development.md` (toolchain), `docs/templates/spec.md`.

---

## Verification levels

| Level | What it proves | Command | Needs |
|---|---|---|---|
| **L0** static | Repo rules, conventions, docs drift | `npm run check` | Node |
| **L1** build | Patches and extensions compile; no Android-missing JDK APIs; extension unit tests | `./gradlew buildAndroid` (+ `./gradlew check` when tests exist) | JDK 21+, Android SDK, GitHub Packages token |
| **L2** apply | Every fingerprint matches exactly one method on the pinned versions | `scripts/patch-apk.sh <apk>` (runs `--validate`) | L1 + Morphe Desktop jar + the original APK |
| **L3** device | The patched app installs, starts, shows the change, and does nothing when the patch's settings are off | `scripts/patch-apk.sh --install <apk>`, `adb logcat` | L2 + emulator or test device |

CI runs L0 (`checks.yml`) and L1 (`release.yml`) on every push. L2 and L3 need the APK and device and run locally only.

## 0. Start

- `git status`; work on `dev` (or a `poc/<slug>` branch for exploratory work) (small, safe non-patch changes may go straight to `main`, see `docs/guides/release-process.md`); preserve unrelated changes; stage explicit paths.
- Scratch, decompiles and captures go to `analysis/<app>/` and `artifacts/` (both git-ignored).
- If the user asks for less than the full loop, run what is cheap (L0–L1, L2 if the APK is present) and state clearly what was not verified.

## 1. Spec first

Open the patch's living spec in `docs/specs/` or start one from `docs/templates/spec.md`. Part A (product) must exist first. For a Reddit Tweaks feature, write it with the `reddit-feature-spec` skill. Read the app dossier (`docs/apps/<app>/README.md`) and the relevant ADRs and journal entries before decompiling anything again. Before writing code, set the spec to `planned` and define in Part B:

1. **Target:** app, package, APK type on APKMirror or Uptodown, exact versions to pin, and any experimental targets.
2. **Expectations (`X1`…):** what must be observably true after patching, each with its level (L1–L3) and evidence (a validate run, a logcat line, a UI state).
3. **Standing checks (`S1`–`S8` in the template):** mark one `n/a` only with a reason.
4. **Out of scope:** issues you noticed but are not fixing. Log real follow-ups in `docs/TODO.md`.

## 2. Find the code (reverse engineering)

Decompile the pinned version into `analysis/<package>/<version>/` and scaffold a local topic note (`npm run analysis:note -- <package> <version> <topic>`). Find the method's stable anchors (`docs/guides/reverse-engineering.md`) and verify uniqueness with `npm run anchors:check -- <package> <version>` (add `--compare <old-ver>` when updating a pin).

## 3. Build it

- Keep the patch minimal: fingerprint plus one hook, with logic in the extension.
- Declare or extend the app's `Compatibility` in `shared/Constants.kt` with the exact versions you will test.
- Add the files to `docs/FEATURE-MAP.md`, include `<!-- code-ref:start -->` / `<!-- code-ref:end -->` in the spec's Part B, and run `npm run docs:index` to populate its Fingerprints & hooks tables from Kotlin.

## 4. L0 / L1: loop here first

```bash
npm run check
./gradlew buildAndroid
```

Fix every error. `checkAndroidApi` failures mean a JDK API that does not exist on Android: use an Android-available alternative, do not suppress the check.

## 5. L2: apply with validation

```bash
scripts/patch-apk.sh analysis/<app>/<version>/original.apk
```

- Run on the **latest pinned stable** target and the **latest experimental** target if one is declared. Validation must finish with no errors and no fingerprint matching more than one method.
- To find a patch's minimum version, run older APKs with `--force` and the patch's version gate removed. A gated patch reports success even where it silently does nothing.
- Keep each run's `result.json` and `patch.log` (under `artifacts/patched/`) as evidence.

**Fix-loop discipline:** fix the real cause (a better anchor, a `Legacy` fingerprint, a version gate). Never loosen a fingerprint until it "matches something", and never add `matchOrNull`. Make **at most 3 attempts per failing expectation**, then stop and report with the log.

## 6. L3: on device (read-only)

1. `scripts/patch-apk.sh --install[=SERIAL] <apk>` on the user's emulator or test device. If the stock app is installed with another signature, ask the user before uninstalling it.
2. `adb logcat` filtered to the extension's tag. Confirm the hook runs and no exceptions are logged.
3. Check each expectation in the UI. Then turn the patch's setting off (or patch with `-d "<Patch name>"`) and confirm the original behaviour returns with no extension log activity.
4. Keep in-app actions read-only. The user signs in; never enter credentials, post, buy, message or change account settings.

## 7. Record, follow up & commit

- Update the spec in place: versions verified (name every pinned version), expectation results, *Verification record* (date, levels run, what is not verified), and `Status` (`in-progress`, then `shipped`).
- Write a journal entry for the session (`docs/templates/journal.md`): findings, dead ends and evidence, sanitized. Move durable app facts into the dossier and record any choice between options as an ADR. Run `npm run docs:index`.
- Run the follow-up check from `AGENTS.md` (feature map, plan checkboxes, `Compatibility`, README). Fix small items now and log larger ones in `docs/TODO.md`.
- Commit on `dev` (pre-release first) with explicit paths: `feat:` for a new patch or option, `fix:` for a repair. Never commit APKs, decompiles or `artifacts/`.

## 8. Report to the user

Lead with the outcome. Then list each expectation with its level and evidence, the app versions validated, anything **not verified** (and why), and items logged in `docs/TODO.md` or needing a decision.
