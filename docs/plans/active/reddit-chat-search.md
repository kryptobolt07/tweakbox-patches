# Reddit Chat Search (stage A)

- **Status:** `in-progress`
- **Tier:** `feature`
- **Progress:** `3 / 8` items complete
- **Updated:** `2026-12-09`
- **Summary:** Opt-in search in an open Reddit conversation: the header expands into a search field, with a results card, a match bar, in-bubble highlights and jump to the message.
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
- [ ] **A05** Header search mode: the field grows from the icon with a circular reveal, plus the dropdown results card and the match bar, replacing the POC dialog.
- [ ] **A06** Jump to a result and step between matches with the app's own scroll-to-message path and highlight flash.
- [ ] **A07** In-bubble highlight of matches while search is open, cached and inert when closed.
- [ ] **A08** Verify on the x86_64 emulator and an arm64-v8a phone (L3), including the not-applied case; record evidence in the spec and journal.

## Open decisions

- Which object in the header composable gives access to the chat's scroll-to-message action (research for A06).
- Where message body text can be highlighted without breaking links or recomposition caching (research for A07).
