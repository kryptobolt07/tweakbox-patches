# Reddit Tweaks parity for Reddit Android

- **Status:** `in-progress`
- **Tier:** `master`
- **Progress:** `0 / 9` workstreams complete
- **Updated:** `2026-12-09`
- **Summary:** Bring the Reddit Tweaks features that fit a native app, and that Morphe's Reddit bundle does not already cover, to the official Reddit app as native-feeling patches, starting with chat search.
- **Scope:** `reddit`

---

## Outcome

Users who apply Morphe's Reddit bundle and ours get the Reddit Tweaks features that make sense on Android: chat search first, then unread comments, muting gaps and media controls. Each one looks like part of the app and is off until turned on. Done means every `high` and `medium` row in the [feature catalog](../../apps/reddit/feature-catalog.md) is `shipped`, `won't do` or `covered by Morphe`.

## Principles

- Use the extension as a behaviour reference with native UI ([ADR 0003](../../decisions/0003-reddit-tweaks-is-a-behaviour-reference.md)).
- Pin the versions Morphe targets ([ADR 0004](../../decisions/0004-reddit-version-policy.md)), and coexist with Morphe's Reddit patches (standing check S7).
- Spec first: every workstream starts with a Part A spec from the `reddit-feature-spec` skill.
- Exploratory work goes on its own `poc/<slug>` branch until its spec and plan are agreed.

## Sequencing

The foundation comes first (W01–W03), because every feature needs settings and a spec. Chat search leads the features: it is the user's first priority, it has no Morphe overlap and it proves the extension and Compose hook patterns that later features reuse. Unread comments follows as the next high-fit gap. Medium-fit features come after specs show they are worth it.

---

## Workstreams

### Phase 1 — Foundation

- [ ] **W01** Reddit foundation: pinned `COMPATIBILITY_REDDIT`, the `extensions/reddit` module and the dossier, all on `dev` — [dossier](../../apps/reddit/README.md)
  - *Depends on:* none · *Exit:* the first Reddit patch merged to `dev` with its pin; the example template removed (`T-001`)
- [ ] **W02** Settings home for Tweakbox Reddit options (join Morphe's Reddit settings or add our own native entry) — needs an ADR
  - *Depends on:* W01 · *Exit:* an accepted ADR and a shared settings helper in `extensions/reddit`
- [ ] **W03** Part A specs for every `high` catalog row, plus the `medium` rows chosen for Phase 3 — [catalog](../../apps/reddit/feature-catalog.md)
  - *Depends on:* none · *Exit:* each chosen row has a `proposed` spec, or is marked `won't do` with a reason

### Phase 2 — Chat search (catalog C1)

- [ ] **W04** Chat search v1: in-conversation search over loaded messages (ADR 0005 stage A) — branch `poc/reddit-chat-search`, `T-007`
  - *Depends on:* W01 · *Exit:* spec `shipped` on `2026.49.0`, verified at L3 on the emulator and an arm64 phone
- [ ] **W05** Chat search across rooms over the SDK cache, with coverage labels (stage B)
  - *Depends on:* W04, ADR 0005 accepted · *Exit:* People, Messages and All results across rooms, offline
- [ ] **W06** Opt-in backfill of the full history (stage C), with a per-account index and the extension's query syntax
  - *Depends on:* W05, its own storage ADR · *Exit:* old messages found and coverage reported

### Phase 3 — Reading and media

- [ ] **W07** Unread comments (catalog K1)
  - *Depends on:* W02, W03 · *Exit:* `+N new` badges and a new-only filter shipped
- [ ] **W08** Muting gaps beyond Morphe's keyword and flair filters (catalog F1)
  - *Depends on:* W02, W03 · *Exit:* user and domain muting, expiry and the peek row shipped, or ruled out
- [ ] **W09** Media gaps: per-type playback, volume memory and reverse image search (catalog V1, P4)
  - *Depends on:* W02, W03 · *Exit:* chosen items shipped, or ruled out with reasons

---

## Shared infrastructure

- Settings helper and preference keys (owner: W02).
- Compose hook patterns for adding actions to app bars and menus (owner: W04).
- A local storage helper with per-account separation and user-visible deletion (owner: W06, reused by W07).

## Risks & open decisions

- Morphe may later ship a feature we are building. Re-check the catalog's overlap column at each phase start.
- Several features need local storage. Plan one shared, per-account design instead of one per feature.
- The settings integration (W02) may need a dependency between bundles, which may not be possible. The fallback is our own entry.
