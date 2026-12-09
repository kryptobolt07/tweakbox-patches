# Active Backlog & Next Steps (`TODO.md`)

The single active backlog and "what's next" list (hard cap 120 lines). Ids (`T-NNN`) are never reused (`npm run check` rejects duplicates). Flip `- [ ]` → `- [x]` in the commit that finishes an item; prune completed items once ~15 accumulate.

---

## Active — Reddit Foundation & First Patches

- [ ] **T-001** `[patches]` Replace template example patch with the first real Tweakbox patch, then delete `patches/src/main/kotlin/app/tweakbox/patches/example/`, `extensions/extension/`, `docs/apps/example/`, and `COMPATIBILITY_EXAMPLE*` — *Done when:* first real patch passes L0–L2 and no example code remains.
- [ ] **T-007** `[reddit]` Ship Chat Search v1 (C1, stage A: in-conversation search + message jump) — bring `poc/reddit-chat-search` onto `docs/specs/reddit-chat-search.md`, pin `COMPATIBILITY_REDDIT` on `2026.49.0`, confirm conversation-header Compose hook & `event_id` jump, validate L2 + L3 on emulator & arm64 phone — *Spec:* [reddit-chat-search](specs/reddit-chat-search.md), [ADR 0005](decisions/0005-reddit-chat-search-history-source.md).
- [ ] **T-009** `[reddit]` ADR for Tweakbox Reddit settings home (S1): own row next to Morphe's Settings row (`2026.30.0+`), join Morphe's screen, or sidebar entry — *Output:* `docs/decisions/NNNN-reddit-settings-home.md` + shared settings helper in `extensions/reddit`.
- [ ] **T-011** `[reddit]` Ship Reverse Image Search (P4, quick win: S effort) — prove media-menu hook with 4-engine chooser (Lens, Bing, Yandex, TinEye) — *Spec:* [reddit-reverse-image-search](specs/reddit-reverse-image-search.md) (*Depends on:* `T-009`).
- [ ] **T-008** `[reddit]` Grow top non-chat briefs into `proposed` Part A specs (via `reddit-feature-spec`), in rank order: K1 [new-comment-tracking](specs/reddit-new-comment-tracking.md), F1 [muting-rules](specs/reddit-muting-rules.md), P5 [saved-search](specs/reddit-saved-search.md), then P1/P2 with their privacy/background ADRs.
- [ ] **T-010** `[reddit]` Confirm native-status questions on a device and update specs/backlog:
  - Is "Highlight new comments" Premium-gated (K1)?
  - What does the native "Comment jump button" do (K2)?
  - Does disabling auto-translate stop translated feed/search titles (F4)?
  - How many posts does History keep (P3)? Does the app remember video volume (V1)?

## Next Up (After First 2–3 Patches)

- [ ] **T-012** `[reddit]` Chat Search stages B & C (C1): cross-room SDK cache search (`from:`, `has:`, dates) after ADR 0005, then opt-in full-history backfill into S2 per-account store — *Spec:* [reddit-chat-search](specs/reddit-chat-search.md).
- [ ] **T-013** `[reddit]` Shared per-account local store (S2) + ship K1 New-comment tracking, F1 Muting rules, and P5 Saved search — *Specs:* `docs/specs/reddit-*.md`.
- [ ] **T-014** `[reddit]` ADR-gated features: P1 Restore deleted content (external archive + privacy ADR) and P2 Removal detection (signed-out path S4 + background budget ADR).

## Repo Hygiene & Release Setup

- [ ] **T-003** `[release]` Decide on release signing: `./gradlew generateSigningKey`, commit `morphe-signing.pub`, store `MORPHE_SIGNING_KEY` secret (or close as unsigned).
- [ ] **T-004** `[repo]` Add `patches-bundle.png` icon for Morphe Manager; add `OPENROUTER_API_KEY` secret or disable `.github/workflows/issue_triage.yml`.
- [x] **T-002** `[repo]` PR workflow permissions — retired `2026-12-09` (solo repo, direct pushes).
- [x] **T-005** `[dev-env]` Local Android SDK & GitHub Packages creds (`2026-12-09`, `./gradlew buildAndroid` passes locally).
