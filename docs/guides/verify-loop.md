# Verify Loop (Tweakbox Patches)

The workflow for building, fixing and verifying a patch, written for any agent or contributor.

**Goal:** ship patches that apply cleanly to the pinned app versions, change exactly what they say, and leave the app untouched when disabled. Every "pass" needs a command and a result. Anything you could not check is reported as **not verified (reason)**, never as passed.

**Companion references:** `patches/AGENTS.md`, `extensions/AGENTS.md`, `docs/guides/patch-conventions.md` (rules), `docs/guides/reverse-engineering.md` (finding anchors), `docs/guides/development.md` (toolchain), `docs/templates/spec.md`.

---

## Two loops: Inner Loop vs Commit Gate

Keep edit-build-patch iterations fast and focused, and defer full repo/doc hygiene until commit or PR time:

| Loop | When | Commands | Signal returned |
|---|---|---|---|
| **Inner loop** (fast) | While writing Kotlin/Smali/Java | `./gradlew buildAndroid` + `scripts/patch-apk.sh --quiet <apk>` (+ `npm run apk:slice` as needed) | Build errors, matched/missed fingerprints, patch/runtime crash traces only |
| **Device verify (L3)** | Once L2 passes | `scripts/patch-apk.sh --install <apk>`, `adb logcat` | Hook execution, UI check, disabled-does-nothing check |
| **Commit / PR gate** (strict) | Right before committing or in CI | `npm run docs:index && npm run check` (and `./gradlew check`) | Code-ref sync, dossier mapping, doc links, hygiene, Android API check |

---

## Verification levels

| Level | What it proves | Command | Needs |
|---|---|---|---|
| **L0** static (commit gate) | Repo rules, conventions, code-ref sync, docs drift | `npm run check` | Node |
| **L1** build (inner loop) | Patches and extensions compile; no Android-missing JDK APIs; extension unit tests | `./gradlew buildAndroid` (+ `./gradlew check` when tests exist) | JDK 21+, Android SDK, GitHub Packages token |
| **L2** apply (inner loop) | Every fingerprint matches exactly one method on the pinned versions | `scripts/patch-apk.sh <apk>` (runs `--validate`) | L1 + Morphe Desktop jar + the original APK |
| **L3** device | Patched app installs, starts, shows the change, and does nothing when disabled | `scripts/patch-apk.sh --install <apk>`, `adb logcat` | L2 + emulator or test device |

CI runs L0 (`checks.yml`) and L1 (`release.yml`) on every push. L2 and L3 need the APK and device and run locally only.

## 0. Start (single call)

1. Run `npm run brief -- <feature>` (or `npm run brief`) for pinned targets, decompile status, active `TODO.md` item, spec path, matching anchors, and local notes / `DEAD_END`s.
2. Inspect `git status`; work on `dev` (or a `poc/<slug>` branch for exploratory work; see `docs/guides/release-process.md`). Preserve unrelated changes; stage explicit paths.
3. Scratch, decompiles and captures go to `analysis/<package>/<version>/` and `artifacts/` (both git-ignored).

## 1. Spec first

Open the feature's living spec in `docs/specs/<app>-<feature>.md` (or create one from `docs/templates/spec.md`). Part A (product) must exist first. For a Reddit Tweaks feature, write it with the `reddit-feature-spec` skill. Before writing code, advance the spec from `brief` to `proposed` / `in-progress` and define in Part B:

1. **Target:** app, package, APK type on APKMirror or Uptodown, exact versions to pin, and any experimental targets.
2. **Expectations (`X1`…):** what must be observably true after patching, each with its level (L1–L3) and evidence (a validate run, a logcat line, a UI state).
3. **Standing checks (`S1`–`S8` in the template):** mark one `n/a` only with a reason.
4. **Out of scope:** issues you noticed but are not fixing. Log real follow-ups in `docs/TODO.md`.

## 2. Find the code (reverse engineering)

Decompile the pinned version into `analysis/<package>/<version>/` (`scripts/decompile.sh`) and scaffold a local topic note (`npm run analysis:note -- <package> <version> <topic>`). Slice target methods + callers/callees with `npm run apk:slice -- <package> <version> <Class#method>` so known anchors and `DEAD_END:` warnings appear inline. Verify anchor uniqueness with `npm run anchors:check -- <package> <version>` (add `--compare <old-ver>` on version bumps).

## 3. Fast inner loop (L1 → L2)

Stay strictly inside build + patch while iterating on Kotlin/Smali/Java — do **not** run `npm run check` between edits:

```bash
./gradlew buildAndroid
scripts/patch-apk.sh --quiet analysis/<package>/<version>/original.apk
```

- Keep patches minimal: fingerprint + one hook, with logic in the extension (`patches/AGENTS.md`, `extensions/AGENTS.md`).
- Declare or extend the app's `Compatibility` in `shared/Constants.kt` with the exact versions you will test.
- `checkAndroidApi` failures mean a JDK API missing on Android: use an Android-available alternative, never suppress the check.
- Run L2 on the **latest pinned stable** target (and latest experimental if declared). Validation must finish with zero errors and every fingerprint matching exactly one method.
- To find a patch's minimum version, run older APKs with `--force` and the version gate removed.
- Keep each run's `result.json` and `patch.log` (under `artifacts/patched/`) as evidence.

**Fix-loop discipline:** fix the real cause (a better anchor, a `Legacy` fingerprint, a version gate). Never loosen a fingerprint until it "matches something", and never add `matchOrNull`. Make **at most 3 attempts per failing expectation**, then stop and report with the log.

## 4. L3: on device (read-only)

1. `scripts/patch-apk.sh --install[=SERIAL] <apk>` on the user's emulator or test device. If the stock app is installed with another signature, ask the user before uninstalling it.
2. `adb logcat` filtered to the extension's tag. Confirm the hook runs and no exceptions are logged.
3. Check each expectation in the UI. Then turn the patch's setting off (or patch with `-d "<Patch name>"`) and confirm original behaviour returns with no extension log activity.
4. Keep in-app actions read-only. The user signs in; never enter credentials, post, buy, message or change account settings.

## 5. Commit / PR gate (L0 + minimal doc updates)

At the end of a session — right before committing — update only what changed:

1. **Feature spec (`docs/specs/<app>-<feature>.md`):** record versions verified (name every pinned version), expectation results, *Verification record*, and `Status` (`in-progress` or `shipped`). Include `<!-- code-ref:start -->` / `<!-- code-ref:end -->` in Part B so Kotlin fingerprints/hooks stay auto-synced.
2. **Backlog (`docs/TODO.md`):** check off or add any `T-NNN` follow-ups.
3. **App dossier (`docs/apps/<app>/README.md`):** update the feature's row only when adding new patch/extension source paths or changing state, or when durable app-level RE facts changed.
4. **Optional:** add a `docs/journal/` entry only for messy multi-session RE scratch notes; add a `docs/decisions/` ADR only for lasting architectural choices.
5. Run the commit gate:
   ```bash
   npm run docs:index && npm run check
   ```
6. Commit on `dev` (pre-release first) with explicit paths: `feat:` for a new patch or option, `fix:` for a repair. Never commit APKs, decompiles or `artifacts/`.

## 6. Report to the user

Lead with the outcome. Then list each expectation with its level and evidence, the app versions validated, anything **not verified** (and why), and items logged in `docs/TODO.md` or needing a decision.
