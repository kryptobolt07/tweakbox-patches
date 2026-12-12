# Tweakbox Patches

Third-party patch source for Morphe (never use "Morphe" in project branding). Follow the user's current instructions first.

## Invariants

- **No vendor code or secrets in Git:** Never commit APKs, decompiled sources, smali, obfuscated names, `.mpp` bundles, `morphe-signing.key`, or tokens. Raw RE goes only in git-ignored `analysis/` and `artifacts/`.
- **Git & releases:** Inspect status and stage explicit paths. Keep exploratory changes on `poc/<slug>` until the spec and plan are agreed. Patch work goes to `dev`. Safe docs/tooling changes may go to `main`. Get authorization before pushing, rewriting history or discarding work. Promote with `git switch main && git merge --no-ff dev`. Commits: `feat:`, `fix:`, `chore:`. Never edit generated release files (`patches-*.json`, `PATCHES.md`, `CHANGELOG.md`, README `PATCHES_START..END`).
- **Device testing:** User's emulator/device only, read-only (no credentials, CAPTCHAs, posting, or account changes).
- **Session wrap-up:** Update the feature spec (`docs/specs/<app>-<feature>.md`) and `docs/TODO.md`, then run `npm run verify`. If an approach was rejected, record it in the spec's `## Dead ends` (dossier `## Pitfalls` for app-level) with `@v<version>`.

## Loops

- **Start:** `npm run brief [feature]` (<30-line status brief).
- **Inner loop:** `scripts/patch-apk.sh --quiet <apk>` (+ `npm run apk:slice`). Skip `npm run check` between edits.
- **Commit gate:** `npm run verify` regenerates documentation, runs strict checks and tests the tooling.

## Routing

| Need | Path |
|---|---|
| Patch & fingerprint rules | `patches/AGENTS.md` |
| Extension `.mpe` & ProGuard rules | `extensions/AGENTS.md` |
| Node tooling & CLI scripts | `scripts/AGENTS.md` |
| App RE dossier & status table | `docs/apps/<app>/README.md` |
| Feature brief → living spec | `docs/specs/README.md` |
| Active backlog | `docs/TODO.md` |
| Architecture decisions (ADRs) | `docs/decisions/README.md` |
| Build & verify workflow | `docs/guides/verify-loop.md` |
| Spec a Reddit Tweaks feature | `.claude/skills/reddit-feature-spec/SKILL.md` |
| RE, toolchain & release guides | `docs/guides/{reverse-engineering,development,release-process}.md` |
