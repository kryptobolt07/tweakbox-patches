# Reddit Tweaks parity for Reddit Android

- **Status:** `in-progress`
- **Tier:** `master`
- **Progress:** `0 / 18` workstreams complete
- **Updated:** `2026-12-09`
- **Summary:** Bring the Reddit Tweaks features that fit a native app, and that neither the app nor Morphe's Reddit bundle covers, to the official Reddit app as native-feeling patches, in order of impact, starting with chat search.
- **Scope:** `reddit`

---

## Outcome

Users who apply Morphe's Reddit bundle and ours get the Reddit Tweaks features that make sense on Android, most impactful first:

1. Chat search.
2. New-comment tracking.
3. Muting rules.
4. Saved search.
5. Deleted-content restore.
6. Removal detection.

Each feature looks like part of the app and stays off until turned on. Done means every row of the [ranked backlog](../../apps/reddit/feature-catalog.md#ranked-backlog) is `shipped` or retired with a reason.

## Principles

- Use the extension as a behaviour reference with native UI ([ADR 0003](../../decisions/0003-reddit-tweaks-is-a-behaviour-reference.md)).
- Pin the versions Morphe targets ([ADR 0004](../../decisions/0004-reddit-version-policy.md)), and coexist with Morphe's Reddit patches (standing check S7).
- Spec first: every workstream starts with a Part A spec from the `reddit-feature-spec` skill, which works from the feature's [brief](../../apps/reddit/feature-briefs.md).
- Ship only the gap. Never rebuild what the app or Morphe already does. Never unlock paid perks, and never work around other users' privacy choices.
- Exploratory work goes on its own `poc/<slug>` branch until its spec and plan are agreed.

## Sequencing

Workstreams follow the catalog's impact ranking, with three adjustments:

- **Foundation first** (W01–W03): every feature needs settings and a spec.
- **Reverse image search (W10) is a quick win.** It is ranked 7th but costs S, and it proves the media-menu hook, so it can start as soon as W02 lands. It is a good first non-chat patch.
- **ADR-gated work waits for its ADR.** Phase 4 (an external service, background checks) starts only after its ADR is accepted, even though it outranks Phase 5.

---

## Workstreams

### Phase 1 — Foundation

- [ ] **W01** Reddit foundation: pinned `COMPATIBILITY_REDDIT`, the `extensions/reddit` module and the dossier, all on `dev` — [dossier](../../apps/reddit/README.md)
  - *Depends on:* none · *Exit:* the first Reddit patch merged to `dev` with its pin; the example template removed (`T-001`)
- [ ] **W02** Settings home for Tweakbox Reddit options (catalog S1). Morphe adds a "Morphe" row to Reddit's Settings; decide between our own row next to it and joining its screen — `T-009`
  - *Depends on:* W01 · *Exit:* an accepted ADR and a shared settings helper in `extensions/reddit`
- [ ] **W03** Part A specs for the top of the backlog: K1, F1, P5 and P4 first (`T-008`), then P1 and P2 with their ADRs — [catalog](../../apps/reddit/feature-catalog.md)
  - *Depends on:* none · *Exit:* ranks 2–7 each have a `proposed` spec, or are retired with a reason; native-status questions answered on a device (`T-010`)

### Phase 2 — Chat search (rank 1, C1)

- [ ] **W04** Chat search v1: an in-conversation search screen over loaded messages, with avatars, a Members tab and jump to the message (ADR 0005 stage A, [spec](../../specs/reddit-chat-search-spec.md)). Branch `poc/reddit-chat-search`, `T-007`
  - *Depends on:* W01 · *Exit:* spec `shipped` on `2026.49.0`, verified at L3 on the emulator and an arm64 phone
- [ ] **W18** Chat details (C3): tapping the header opens identity, quick actions, and Members, Media, Links and Pins tabs ([spec](../../specs/reddit-chat-details-spec.md))
  - *Depends on:* W04 (UI kit, jump), ADR 0006 accepted · *Exit:* spec `shipped` on `2026.49.0`, L3 on the emulator and an arm64 phone
- [ ] **W05** Chat search across rooms over the SDK cache: People, Messages and All tabs; `from:`, `has:` and date filters; coverage labels (stage B)
  - *Depends on:* W04, ADR 0005 accepted · *Exit:* results across rooms, offline, with filters
- [ ] **W06** Opt-in backfill of the full history (stage C), with a per-account index and the extension's query syntax
  - *Depends on:* W05, its own storage ADR · *Exit:* old messages found and coverage reported

### Phase 3 — Top gaps (ranks 2–4, plus the rank-7 quick win)

- [ ] **W07** New-comment tracking (K1): visit record, highlight of new comments, `+N new` on feed cards
  - *Depends on:* W02, W03, S2 store · *Exit:* first slice shipped; the cutoff picker and previous/next stepping staged in the spec
- [ ] **W08** Muting rules (F1): user, domain and comment rules, exceptions, expiry, rule manager
  - *Depends on:* W02, W03 · *Exit:* first slice shipped alongside Morphe's keyword and flair filters; quick mute and the peek row staged
- [ ] **W09** Search your saved and lists (P5): Saved first, then Upvoted, Downvoted, Hidden and History
  - *Depends on:* W02, W03 · *Exit:* saved search shipped with on-device matching and paging
- [ ] **W10** Reverse image search (P4): a media-menu entry with a four-engine chooser — quick win
  - *Depends on:* W02 · *Exit:* shipped for images and gallery slides

### Phase 4 — Needs an external service or background work (ranks 5–6)

- [ ] **W11** Restore deleted content (P1): comments first, then post bodies and authors, through a public archive
  - *Depends on:* W03, an accepted ADR on the external service and privacy · *Exit:* comment restore shipped opt-in, or retired by the ADR
- [ ] **W12** Removal detection (P2): signed-out comparison, a Removed list, badges
  - *Depends on:* W03, an accepted ADR on background work and the signed-out path (S4) · *Exit:* first slice shipped within the reference's request budget, or retired by the ADR

### Phase 5 — Medium impact (ranks 8–11)

- [ ] **W13** Video and sound control (V1): volume memory, sound on direct open, hold for 2×, then tap and loop rules
  - *Depends on:* W02, player hook mapped · *Exit:* chosen items shipped as small specs, the rest retired with reasons
- [ ] **W14** Extended viewed history (P3), with optional NSFW entries
  - *Depends on:* W07 (shares the S2 store) · *Exit:* shipped, or retired if the History screen can't take injected rows
- [ ] **W15** Bulk redaction (A2), with preview, typed confirmation, backup and pacing
  - *Depends on:* W03, an accepted safeguards ADR · *Exit:* shipped behind every safeguard, or retired
- [ ] **W16** Advanced search syntax (P6): rewrite queries into Reddit's own syntax
  - *Depends on:* W02 · *Exit:* rewrite slice shipped; local result filtering decided

### Phase 6 — Small items (ranks 12–15)

- [ ] **W17** Close out K2, F4, F2 and A3: spec and ship each one, or retire it with a reason
  - *Depends on:* W02 · *Exit:* each of the four rows is `shipped` or in "Not in the backlog"

---

## Shared infrastructure

- **S1 Settings:** the settings helper and preference keys (owner: W02).
- **S2 Store:** a local store with per-account separation, user-visible stored data and deletion (owner: W07, the first user; reused by W06, W08, W12 and W14). Design it once, before W07's spec is accepted.
- **Compose hooks:** patterns for adding actions to app bars, overflow menus and the media menu (owner: W04, reused by W09 and W10).
- **S4 Signed-out path:** the request path for public views (owner: W12).

## Risks & open decisions

- Morphe may later ship a feature we are building. Re-check the catalog's "Not in the backlog" rows at each phase start.
- P1 and P2 depend on a third-party archive and on signed-out traffic. Their ADRs may retire them, which is an acceptable outcome.
- A2 is destructive. It ships only with every safeguard in its brief.
- The settings integration (W02) may need a dependency between bundles, which may not be possible. The fallback is our own entry.
