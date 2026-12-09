# <Plan Title>

- **Status:** `draft` | `in-progress` | `blocked` | `completed`
- **Tier:** `feature`
- **Progress:** `0 / 3` items complete
- **Updated:** `YYYY-MM-DD`
- **Summary:** One sentence (at most 220 characters) on what this plan delivers. It is copied into `docs/plans/README.md`.
- **Parent:** [master plan](../master/<slug>.md) | none
- **Related specs:** [spec](../../specs/<app>-<feature>-spec.md)

---

## Goal

Two to four lines: what this plan delivers and why.

## Non-Goals

- What is out of scope, so the work stays bounded. Log follow-ups outside scope in `docs/TODO.md` instead of growing this plan.

---

## Progress Sync Rule

- Every commit that finishes an item flips `- [ ]` → `- [x]` and updates `Progress: X / Y` in the same commit (`npm run check` enforces exact parity).
- Keep stable IDs (`A01`, `A02`, …) so commits, specs and journal entries can cite them.
- When `X == Y`: set `Status` to `completed`, move this file to `docs/plans/archive/`, run `npm run docs:index`, and check off and relink its item in the parent master plan.

---

## Phase 1 — <Phase Name>

- [ ] **A01** Short imperative task.
  - *Files:* `patches/src/main/kotlin/app/tweakbox/patches/<app>/...`, `docs/specs/<app>-<feature>-spec.md`
  - *Verify:* exact command or observable proof (e.g. `scripts/patch-apk.sh analysis/<app>/<version>/original.apk`).
- [ ] **A02** Next task.
  - *Files:* `...`
  - *Verify:* `...`

## Phase 2 — Verification

- [ ] **A03** Full verify loop on the pinned versions.
  - *Verify:* `npm run check && ./gradlew buildAndroid`, then L2 `--validate` on latest stable + experimental, then L3 on device.

---

## Open Decisions / Risks

- Unresolved questions. When one is settled, record it as an ADR in `docs/decisions/` and link it here.
