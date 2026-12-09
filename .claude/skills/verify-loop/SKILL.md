---
name: verify-loop
description: Spec-first build and verify loop for Tweakbox Morphe patches. Use when adding, fixing, updating (new app version), testing, verifying, or releasing patches, fingerprints, or extension code.
---

# Verify Loop (Shim)

The canonical, agent-agnostic workflow lives in `docs/`. Read and follow:

- Workflow & verification levels (L0–L3): `docs/guides/verify-loop.md`
- Patch, fingerprint, hook & extension rules: `docs/guides/patch-conventions.md`
- Finding stable anchors in a decompiled APK: `docs/guides/reverse-engineering.md`
- Toolchain, credentials & commands: `docs/guides/development.md`
- Docs knowledge base (dossiers, specs, ADRs, journal, tiered plans): `docs/README.md`; templates in `docs/templates/`
- Part A of a Reddit spec from the extension: `.claude/skills/reddit-feature-spec/SKILL.md`
- Guardrails & follow-up rules: `AGENTS.md`

Quick loop: `npm run docs:index && npm run check` → `./gradlew buildAndroid` → `npm run anchors:check -- <pkg> <ver>` → `scripts/patch-apk.sh <apk>` (`--validate`) → `scripts/patch-apk.sh --install <apk>` + `adb logcat`. Report every level you could not run as **not verified (reason)**. Finish with a journal entry, `npm run docs:find -- --stale` on pin bumps, and `npm run docs:index`.
