# Reddit Chat Search (stage A)

- **Status:** `in-progress`
- **Tier:** `feature`
- **Progress:** `3 / 9` items complete
- **Updated:** `2026-12-09`
- **Summary:** Opt-in in-conversation search: a screen grown from the header with avatar rows, day headings, a Members tab, jump to the message and a match bar.
- **Parent:** [master plan](../master/reddit-tweaks-parity.md) (W04)
- **Related specs:** [spec](../../specs/reddit-chat-search-spec.md)

---

## Goal

Ship stage A of [ADR 0005](../../decisions/0005-reddit-chat-search-history-source.md): a header action in a direct or group chat that searches the loaded timeline, shows results the app's way and jumps to the tapped message. It proves the Compose header hook and result navigation that stages B and C reuse.

## Non-Goals

- Cross-room search, filters and coverage labels (master plan W05).
- History backfill and query syntax (W06, `T-006`).
- A runtime toggle (W02, `T-009`).

---

## Progress Sync Rule

- Every commit that finishes an item flips `- [ ]` → `- [x]` and updates `Progress: X / Y` in the same commit (`npm run check` enforces exact parity).

## Scaffold

- [x] **A01** Trace chat rendering, history paging and session ownership on `2026.49.0` (local notes in `analysis/`, summary in the journal).
- [x] **A02** Define the slice and its expectations in the living spec.
- [x] **A03** Register the opt-in patch, its experimental target and the Reddit extension module (L0–L2 passed for the scaffold).

## Working patch

- [ ] **A04** Read the visible timeline: text, sender, time and event ID, with edit, redaction, room and account boundaries (L2 validate).
- [ ] **A05** Search screen: the header grows into the search bar, then the scope line, recent searches, avatar rows under day headings with highlighted excerpts, and the status and coverage lines. It replaces the header-morph prototype's dropdown.
- [ ] **A06** Jump to a result with the app's scroll-to-message event, plus the match bar (step, reopen results, close).
- [ ] **A07** Members tab for group chats, from the room's member list, opening the app's profile.
- [ ] **A08** In-bubble highlight of matches while search is active, cached and inert when closed.
- [ ] **A09** Verify on the x86_64 emulator and an arm64-v8a phone (L3), including the not-applied case; record evidence in the spec and journal.

## Open decisions

- [ADR 0006](../../decisions/0006-reddit-screens-as-themed-views.md): build the screens as themed Views (proposed).
- Where message text can be highlighted without breaking links or recomposition (research for A08; leads in the journal).

Resolved for A07 in the [journal](../../journal/2026-12-09-reddit-chat-search-screen-and-details.md) and the [app dossier](../../apps/reddit/README.md#chat): the Members tab reads the joined-member and power-level flows already held by the chat view model, and profile taps use the chat navigator's `(roomId, userId)` method.
