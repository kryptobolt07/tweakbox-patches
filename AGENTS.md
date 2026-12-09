# Repository Guidelines

Operating manual for all contributors and coding agents working on **Tweakbox Patches**, a third-party patch source for [Morphe](https://github.com/MorpheApp). Follow the user's current instructions first.

## Guardrails

- **Git & branches (solo repo, no pull requests):** Inspect `git status` before editing; preserve unrelated changes; stage explicit paths only. Patch work goes to `dev` (pre-release channel) by default; exploratory or proof-of-concept work goes on its own `poc/<slug>` branch and reaches `dev` only once its spec and plan are agreed. Small, safe changes such as docs, tooling and `chore:` fixes may be committed straight to `main` when the user is fine with that. Promote `dev` to stable by merging locally, never through a PR: `git switch main && git merge --no-ff dev`, then push, never squash or rebase. After committing directly to `main`, bring `dev` up to date with `git switch dev && git merge main`. Never push, rewrite history, force push, or discard changes without the user's authorization. See `docs/guides/release-process.md`.
- **Commit types decide releases:** Use only `feat:` (new patch or option, minor pre-release), `fix:` (patch pre-release) and `chore:` (no release: docs, tooling, refactors). Write `feat:`/`fix:` subjects for users: they become the changelog.
- **Releases are automated:** Never create releases or tags by hand and never edit generated files: `patches-list.json`, `patches-bundle.json`, `PATCHES.md`, `CHANGELOG.md`, and the README section between `PATCHES_START` and `PATCHES_END`. `release.yml` and `.releaserc` own them; change those files instead of writing new release scripts.
- **No copyrighted or secret material in git:** Never commit APKs (`*.apk`, `*.apkm`, `*.xapk`, `*.apks`), decompiled sources, `.mpp` bundles, `morphe-signing.key`, or GitHub tokens. Decompiled code and captures go only in the git-ignored `analysis/` and `artifacts/` folders (see `docs/guides/reverse-engineering.md`).
- **Patch rules:** Never reference obfuscated class, method or field names; anchor fingerprints on strings, literals, resource ids and full framework types. Every fingerprint matches exactly one method under `--validate`. A disabled patch or setting does nothing at all. Pin the exact app versions you tested in `Compatibility`. Full rules: `docs/guides/patch-conventions.md`.
- **Device testing:** Install and test patched apps only on the user's emulator or test device via `adb`. Never type passwords or other credentials into a target app, never bypass CAPTCHAs or account checks, and keep in-app actions read-only (no posting, purchasing, messaging or account changes) unless the user does them.
- **Naming:** Do not use "Morphe" as part of this project's name or branding (see `NOTICE`); "for use with Morphe" is fine.

## Knowledge Base & Tracking

The docs are typed and indexed for cheap lookup (`docs/README.md`). **Read an index, then open one document.** Never load whole folders. Write each fact once, in the place for its kind:

| Kind | Where | Rule |
|---|---|---|
| Current truth about an app | `docs/apps/<app>/README.md` (dossier) | Living; edit in place, bump `Updated` |
| One feature: product (Part A) + patch & verification (Part B) | `docs/specs/<app>-<feature>-spec.md` | Living; never append diaries |
| Why X over Y | `docs/decisions/NNNN-<slug>.md` (ADR) | Write once; supersede, never rewrite |
| What a session found, tried, ruled out | `docs/journal/YYYY-MM-DD-<slug>.md` | Append-only; sanitized (no decompiled code or obfuscated names) |
| Programme of several features | `docs/plans/master/<slug>.md` | Workstreams; checked off when child plan is archived |
| One feature, 3+ coordinated tasks | `docs/plans/active/<slug>.md` | `Parent` → master plan when part of one |
| Single follow-up | `docs/TODO.md` (`T-NNN`) | Fix now if small and directly caused (<10 min); else log it |

- **Before finishing any change,** check downstream: the spec, `docs/FEATURE-MAP.md`, plan checkboxes and `Progress: X / Y`, `Compatibility` pins, the README and the app dossier.
- **End of a research or verification session:** add a journal entry, move durable facts into the dossier, turn choices into ADRs and run `npm run docs:index`.
- **Progress sync:** flip `- [ ]` → `- [x]` and update `Progress` in the same commit. When a plan is done, set `completed`, move it to `docs/plans/archive/` and check off its master workstream.
- Every indexed document starts with `- **Key:**` header bullets, including a one-line `Summary` (copied into its index). `npm run check` validates metadata, indexes, links, vendor-code hygiene, spec coverage and freshness, pinned versions and plan tiers.

## When to Read What

| Need | Read |
|---|---|
| How the docs are organized; which kind of doc to write | `docs/README.md` |
| Anything about an app (start here for Reddit) | `docs/apps/README.md` → the app's dossier |
| Which files, specs and app targets belong to a patch | `docs/FEATURE-MAP.md` |
| A feature's behaviour, hooks and verification | `docs/specs/README.md` → one spec |
| Why something was decided | `docs/decisions/README.md` → one ADR |
| What past sessions found or ruled out | `docs/journal/README.md` → one entry |
| Work in flight and its order | `docs/plans/README.md`, `docs/TODO.md` |
| Spec a Reddit Tweaks feature for the Android app | `.claude/skills/reddit-feature-spec/SKILL.md` |
| Building, testing or verifying a patch | `docs/guides/verify-loop.md` |
| Fingerprint, smali hook and extension rules | `docs/guides/patch-conventions.md` |
| Decompiling an APK and finding stable anchors | `docs/guides/reverse-engineering.md` |
| Toolchain, credentials, Morphe Desktop CLI | `docs/guides/development.md` |
| Branches, semantic release, signing | `docs/guides/release-process.md` |
| Upstream patcher API & fingerprint reference | [morphe-patcher docs](https://github.com/MorpheApp/morphe-patcher/tree/main/docs) |

## Standard Commands

- `npm run check` — fast repo-health checks: feature map, specs, docs metadata and indexes, links, vendor-code hygiene, plan progress and tiers, TODO ids, and no APKs, bundles or keys tracked in git
- `npm run docs:index` — regenerate the docs index tables after adding a document or changing its header bullets
- `scripts/decompile.sh <app.apk>` — jadx + apktool into `analysis/<package>/<version>/` (git-ignored)
- `./gradlew buildAndroid` — build patches and extensions into `patches/build/libs/patches-*.mpp` (also runs `checkAndroidApi`, which fails on JDK APIs missing on Android)
- `./gradlew check` — compile plus the Android API check and any extension unit tests
- `java -jar <morphe-desktop>-all.jar patch --patches patches/build/libs/patches-<version>.mpp --validate <app>.apk` — apply the bundle and fail on fingerprints that do not match exactly one method (`docs/guides/verify-loop.md`)
- `adb install -r <patched>.apk` / `adb logcat` — install on the test device and read extension logs
