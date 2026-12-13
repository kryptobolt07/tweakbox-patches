---
name: verify-loop
description: Spec-first build and verify loop for Tweakbox Morphe patches. Use when adding, fixing, updating (new app version), testing, verifying, or releasing patches, fingerprints, or extension code.
---

# Verify Loop

Follow the [repository rules](../../../AGENTS.md) and the [verification guide](../../../docs/guides/verify-loop.md).

1. **Startup:** `npm run brief <feature>` (pins, decompile status, TODO, spec, anchors, notes).
2. **Domain rules (load only what you touch):** `patches/AGENTS.md` (fingerprints/Smali), `extensions/AGENTS.md` (`.mpe`/ProGuard), `docs/guides/verify-loop.md` (L0–L3).
3. **Fast inner loop (edit → build → validate):**
   - Inspect a single target method with `npm run apk:slice -- <pkg> <ver> <target>` (includes inline anchor and `DEAD_END` annotations).
   - Iterate strictly with `scripts/patch-apk.sh --quiet <apk>` (`--validate`, add `--install` + `adb logcat` for L3). For an opt-in patch append `-- -e "<Patch name>"`. Use `--no-build` for a default control of the same bundle.
   - Do **not** run `npm run check` between inner-loop edits.
4. **Commit gate (once L1–L3 pass):**
   - Update the feature spec (`docs/specs/<app>-<feature>.md`) and `docs/TODO.md` (plus `docs/apps/<app>/README.md` only if adding a new patch/app file).
   - Run `npm run verify`. Report any unrun level as **not verified (reason)**.
