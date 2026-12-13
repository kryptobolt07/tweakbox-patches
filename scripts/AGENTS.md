# Tooling & CLI Rules (`scripts/`)

Loaded when editing Node.js scripts under `scripts/` or tests under `tests/tooling/`.

## Responsibilities

Apply the [repository responsibility rule](../AGENTS.md#responsibilities-across-the-repository) to scripts and tests. Keep CLI parsing and output close to the command. Extract independently testable parsing, policy or external operations when they change separately. Group tests around the behaviour they verify.

## Constraints

- **Zero external dependencies:** Use Node.js built-ins (`node:fs`, `node:path`, `node:child_process`, `node:url`, `node:test`, `node:assert/strict`) only. Never add runtime or dev npm dependencies to `package.json`.
- **ESM + JSDoc types:** All `.mjs` scripts start with `// @ts-check` (and `#!/usr/bin/env node` for CLI entrypoints) and support `--root <dir>` where applicable so `tests/tooling/*.test.mjs` can test them against isolated temp fixtures.
- **Token-efficient output:** CLIs default to compact, scannable plain text (`<30 lines` for `brief.mjs`, `path:line` for `docs-find.mjs`) with optional `--json` for scripting.

## Script Map

- `scripts/brief.mjs` (`npm run brief [feature]`) — single-call <30-line startup brief.
- `scripts/apk-slice.mjs` (`npm run apk:slice`) — slices one method + callers/callees from local `analysis/` with inline `anchors.mjs` and `local-note.mjs` (`DEAD_END`) annotations.
- `scripts/anchors-lib.mjs` / `scripts/anchors.mjs` (`npm run anchors`, `npm run anchors:check`) — parses Kotlin fingerprints/hooks and verifies anchor counts against local decompiles.
- `scripts/docs-lib.mjs` / `scripts/docs-index.mjs` (`npm run docs:index`) — 5-bucket doc model, README indexes, hub `parts` tables, and spec Kotlin `code-ref` sync.
- `scripts/docs-find.mjs` (`npm run docs:find`) — sub-document search, `--stale` freshness audit, `--notes` pointer resolver.
- `scripts/local-note.mjs` (`npm run analysis:note`) — scaffolds git-ignored `analysis/<pkg>/<ver>/notes/<topic>.md`.
- `scripts/check-repo-health.mjs` (`npm run check`) — commit-time / CI L0 validator. Keep advisory checks in `scripts/review-boundaries.mjs`. Review prompts never fail strict mode.
- `scripts/decompile.sh` / `scripts/patch-apk.sh` — APK unpack and inner-loop build/patch/validate helpers.

## Verification

After changing any script, run `npm run test:tooling && npm run check:strict`.
