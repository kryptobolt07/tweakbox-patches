# Reddit Chat Search

- **Status:** `in-progress`
- **Progress:** `3 / 6` items complete
- **Last Updated:** `2026-12-09`
- **Related Spec:** `docs/specs/reddit-chat-search-spec.md`

## Goal

Add opt-in search for loaded text messages in the official Reddit Android app, with a Compose panel that uses the app's own design system.

## Non-goals

T-006 tracks full-history and cross-room search. The first slice searches text in the open conversation.

## Scaffold

- [x] **A01** Trace chat rendering, history paging, and session ownership on `2026.49.0`.
  - Evidence is in `analysis/com.reddit.frontpage/2026.49.0/chat-search-notes.md`.
- [x] **A02** Define the first slice and its observable expectations in the living spec.
- [x] **A03** Register an opt-in patch with an experimental target and a Reddit extension module.
  - `npm run check`, `./gradlew buildAndroid` and both universal APKM runs with `--validate` passed.

## Working patch

- [ ] **A04** Connect local text matching to the active visible timeline. Verify edit, redaction, account and room boundaries.
- [ ] **A05** Add the native-style search action and Compose panel to the existing conversation. Verify behaviour with light and dark themes and preserve draft and scroll state.
- [ ] **A06** Validate the working patch and its disabled behaviour on the universal x86_64 AVD and arm64-v8a phone. Record the ABI and evidence per run.

## Open decisions

- Confirm how to extend the conversation's Compose header and which existing search components can be reused without changing the New Chat username picker.
- Confirm at runtime that the visible message projection has the text and stable event ID needed for every supported chat row.
