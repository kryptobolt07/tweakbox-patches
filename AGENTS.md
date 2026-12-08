# Repository Guidelines

Operating manual for all contributors and coding agents working on **Tweakbox Patches**, a third-party patch source for [Morphe](https://github.com/MorpheApp). Follow the user's current instructions first.

## Guardrails

- **Git & branches (solo repo, no pull requests):** Inspect `git status` before editing; preserve unrelated changes; stage explicit paths only. Patch work goes to `dev` (pre-release channel) by default. Small, safe changes such as docs, tooling and `chore:` fixes may be committed straight to `main` when the user is fine with that. Promote `dev` to stable by merging locally, never through a PR: `git switch main && git merge --no-ff dev`, then push, never squash or rebase. After committing directly to `main`, bring `dev` up to date with `git switch dev && git merge main`. Never push, rewrite history, force push, or discard changes without the user's authorization. See `docs/guides/release-process.md`.
- **Commit types decide releases:** Use only `feat:` (new patch or option, minor pre-release), `fix:` (patch pre-release) and `chore:` (no release: docs, tooling, refactors). Write `feat:`/`fix:` subjects for users: they become the changelog.
- **Releases are automated:** Never create releases or tags by hand and never edit generated files: `patches-list.json`, `patches-bundle.json`, `PATCHES.md`, `CHANGELOG.md`, and the README section between `PATCHES_START` and `PATCHES_END`. `release.yml` and `.releaserc` own them; change those files instead of writing new release scripts.
- **No copyrighted or secret material in git:** Never commit APKs (`*.apk`, `*.apkm`, `*.xapk`, `*.apks`), decompiled sources, `.mpp` bundles, `morphe-signing.key`, or GitHub tokens. Decompiled code and captures go only in the git-ignored `analysis/` and `artifacts/` folders (see `docs/guides/reverse-engineering.md`).
- **Patch rules:** Never reference obfuscated class, method or field names; anchor fingerprints on strings, literals, resource ids and full framework types. Every fingerprint matches exactly one method under `--validate`. A disabled patch or setting does nothing at all. Pin the exact app versions you tested in `Compatibility`. Full rules: `docs/guides/patch-conventions.md`.
- **Device testing:** Install and test patched apps only on the user's emulator or test device via `adb`. Never type passwords or other credentials into a target app, never bypass CAPTCHAs or account checks, and keep in-app actions read-only (no posting, purchasing, messaging or account changes) unless the user does them.
- **Naming:** Do not use "Morphe" as part of this project's name or branding (see `NOTICE`); "for use with Morphe" is fine.

## Follow-Up & Tracking ("Fix Now or Log It")

Before finishing any change, check downstream impact: the patch's living spec, `docs/FEATURE-MAP.md`, active plan checkboxes, `Compatibility` versions in `patches/.../shared/Constants.kt`, and the README.

- **Small & directly caused (<10 min):** Handle immediately in the same commit or turn.
- **Larger or out-of-scope follow-up:** Log a one-line item in `docs/TODO.md` with `T-NNN`, `[area]`, *Files*, *Why/Origin* and *Done when* (format in that file).
- **Multi-step work (3+ coordinated tasks):** Create a checklist plan in `docs/plans/active/<slug>.md` from `docs/templates/plan.md` and register it in `docs/plans/README.md`.
- **Progress sync:** When completing a plan or TODO item, flip `- [ ]` to `- [x]` and update `Progress: X / Y` in the same commit. When `X == Y`, move the plan to `docs/plans/archive/` and remove its row from `docs/plans/README.md`.
- **Living specs (`docs/specs/*.md`):** Edit in place and bump `Updated:`; never append dated diaries.

## When to Read What

| Need | Read |
|---|---|
| Which files, specs and app targets belong to a patch | `docs/FEATURE-MAP.md` |
| Rolling backlog & active plans | `docs/TODO.md`, `docs/plans/README.md` |
| Building, testing or verifying a patch | `docs/guides/verify-loop.md` |
| Fingerprint, smali hook and extension rules | `docs/guides/patch-conventions.md` |
| Decompiling an APK and finding stable anchors | `docs/guides/reverse-engineering.md` |
| Toolchain, credentials, Morphe Desktop CLI | `docs/guides/development.md` |
| Branches, semantic release, signing | `docs/guides/release-process.md` |
| Upstream patcher API & fingerprint reference | [morphe-patcher docs](https://github.com/MorpheApp/morphe-patcher/tree/main/docs) |

## Standard Commands

- `npm run check` — fast repo-health checks: feature map paths and coverage, plan progress parity, TODO ids, and no APKs, bundles or keys tracked in git
- `scripts/decompile.sh <app.apk>` — jadx + apktool into `analysis/<package>/<version>/` (git-ignored)
- `./gradlew buildAndroid` — build patches and extensions into `patches/build/libs/patches-*.mpp` (also runs `checkAndroidApi`, which fails on JDK APIs missing on Android)
- `./gradlew check` — compile plus the Android API check and any extension unit tests
- `java -jar <morphe-desktop>-all.jar patch --patches patches/build/libs/patches-<version>.mpp --validate <app>.apk` — apply the bundle and fail on fingerprints that do not match exactly one method (`docs/guides/verify-loop.md`)
- `adb install -r <patched>.apk` / `adb logcat` — install on the test device and read extension logs
