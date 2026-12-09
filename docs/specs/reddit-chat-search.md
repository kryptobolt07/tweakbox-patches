# Reddit — Chat Search

- **Status:** `brief`
- **Updated:** `2026-12-09`
- **App:** `com.reddit.frontpage`
- **Summary:** Search every message in Reddit chat (newest first, highlighted matches, jump to message), starting with in-conversation search over loaded messages.
- **Reference:** Reddit Tweaks C1 Chat search ([ADR 0003](../decisions/0003-reddit-tweaks-is-a-behaviour-reference.md))
- **Patch(es):** `poc/reddit-chat-search` (not on `main` yet)
- **Compatibility:** `COMPATIBILITY_REDDIT` (on `poc/reddit-chat-search`)
- **Decisions:** [ADR 0005](../decisions/0005-reddit-chat-search-history-source.md)

## Brief

- **What:** Search chat messages newest first, highlight matches, and jump straight to the matching message. Reddit Android has only New Chat username search, no message search (`docs/apps/reddit/README.md#chat`).
- **First slice (stage A, `T-007`):** Search inside the open conversation over loaded messages and jump to the message.
- **Then (stage B):** Search across rooms over the Matrix SDK Room cache (`People`, `Messages`, `All` tabs) with `from:` sender picker, `has:link|image|gif|video|audio|file`, `after:`/`before:` date picker, applied-filter row, recent searches, phrase/`OR`/`NOT`/grouping.
- **Last (stage C):** Opt-in backfill of older history into the per-account S2 store with coverage reporting.
- **Defaults & privacy:** On once applied; local-only per account, user-deletable.
- **Open:** Confirm conversation-header Compose hook and `event_id` route jump (`T-007`), and decide [ADR 0005](../decisions/0005-reddit-chat-search-history-source.md).
