# Feature Map

One-page lookup from each app and patch area to its patch sources, extension sources, specs and pinned compatibility. Update it in the same commit whenever files are added, renamed or removed. `npm run check` verifies every listed path exists and every patch and extension source is listed (by path or glob).

## Patches by app

| App (package) | Patches | Patch sources | Extension sources | Specs | Compatibility |
|---|---|---|---|---|---|
| **Example (template)** *(`com.example.app`; remove with T-001)* | Example Patch, internal patch | `patches/src/main/kotlin/app/tweakbox/patches/example/*.kt` | `extensions/extension/src/main/java/app/tweakbox/extension/ExamplePatch.java` | — | `COMPATIBILITY_EXAMPLE*` in `patches/src/main/kotlin/app/tweakbox/patches/shared/Constants.kt` |
| **Reddit** (`com.reddit.frontpage`) | Search chat messages (opt-in) | `patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/*.kt`, `patches/src/main/resources/reddit/chat/values/strings.xml` | `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/*.java` | `docs/specs/reddit-chat-search-spec.md` | `COMPATIBILITY_REDDIT` in `patches/src/main/kotlin/app/tweakbox/patches/shared/Constants.kt` (experimental `2026.49.0`) |

## Shared & tooling

| Area | Files | Notes |
|---|---|---|
| Shared constants | `patches/src/main/kotlin/app/tweakbox/patches/shared/Constants.kt` | One `Compatibility` per app with pinned versions |
| Patch list generator | `patches/src/main/kotlin/util/PatchListGenerator.kt` | Writes `patches-list.json` during release (template-owned) |
| Bundle metadata & build | `patches/build.gradle.kts`, `extensions/extension/build.gradle.kts`, `extensions/reddit/build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml` | `about` block, Android API check, extension `.mpe` names |
| Repo health checks | `scripts/check-repo-health.mjs`, `scripts/docs-lib.mjs`, `scripts/docs-index.mjs`, `tests/tooling/check-repo-health.test.mjs` | `npm run check`, `npm run docs:index`, `npm run test:tooling` |
| Patch helper | `scripts/patch-apk.sh` | Build, patch with `--validate`, install; evidence in `artifacts/` |
| Decompile helper | `scripts/decompile.sh` | jadx + apktool into `analysis/<package>/<version>/` |
| CI | `.github/workflows/checks.yml`, `.github/workflows/release.yml` | L0 checks on every push; build and semantic release |
| Knowledge base | `docs/README.md`, `docs/apps/README.md`, `docs/apps/reddit/README.md`, `docs/apps/reddit/feature-catalog.md`, `docs/decisions/README.md`, `docs/journal/README.md`, `docs/specs/README.md`, `docs/plans/README.md`, `docs/plans/master/reddit-tweaks-parity.md` | Dossiers, ADRs, journal, specs and tiered plans; indexes generated (`docs/README.md`) |
| Agent & contributor docs | `AGENTS.md`, `CLAUDE.md`, `.claude/skills/verify-loop/SKILL.md`, `.claude/skills/reddit-feature-spec/SKILL.md`, `docs/guides/verify-loop.md`, `docs/guides/patch-conventions.md`, `docs/guides/reverse-engineering.md`, `docs/guides/development.md`, `docs/guides/release-process.md`, `docs/templates/*.md` | |
