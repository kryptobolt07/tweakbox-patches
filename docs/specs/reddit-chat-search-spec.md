# Reddit — Chat Search Spec

- **Status:** `in-progress`
- **Updated:** `2026-12-09`
- **App:** `com.reddit.frontpage`
- **Summary:** A search screen grows out of the chat header. It lists matches in loaded messages with avatars under day headings, has a Members tab in groups, and jumps to the message on tap. Offline and opt-in.
- **Reference:** Reddit Tweaks Chat Search (`docs/specs/chat-history-search-spec.md`, `docs/specs/search-syntax.md` in the extension repo)
- **Patch(es):** `Search chat messages` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatSearchPatch.kt`)
- **Extension:** `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatSearch.java`
- **Compatibility:** `COMPATIBILITY_REDDIT`
- **Decisions:** [ADR 0005](../decisions/0005-reddit-chat-search-history-source.md) (history source, stage A here)
- **Plan:** [plan](../plans/active/reddit-chat-search.md)

Stage A of ADR 0005 (W04); stages B and C (W05, W06) extend it.

---

# Part A — Product

## Summary

The Android app has no way to find an old message in a chat: its only chat search looks up usernames for a new chat. This feature adds a search screen to every direct and group conversation. The header grows into a search field. Matches appear as rows with the sender's avatar, name, time and a highlighted excerpt, grouped by day. Tapping a row takes the user to the message in the conversation.

## Philosophy

- **Native:** the app's icons, colours, type and avatars, with motion tied to the header.
- **Keep the user's place:** the draft survives, only a chosen result scrolls, and results reopen without retyping.
- **Honest coverage:** it always says what was searched.
- **Local and private:** no requests and no stored message text.
- **Opt-in:** it does nothing unless applied.

## Behaviour

**Must (stage A, loaded messages of the open conversation):**

- **Entry:** a search icon in the header of joined direct, titled-direct and group chats, and the Search action in [chat details](reddit-chat-details-spec.md). Other room types get none.
- **Opening:** the header becomes the search bar:
  - Its background is revealed in a circle from the icon.
  - A rounded field grows from the icon, and a back arrow appears.
  - The results area rises over the conversation and the keyboard opens.
  - It takes about 300 ms with an emphasized ease and follows the animation scale.
- **Before typing:** a scope line ("Search loaded messages in this chat") and this session's recent searches for the room, with Clear.
- **Matching:** a trimmed query matches text bodies by case-insensitive substring, about 120 ms after the last keystroke.
- **Status line:** "12 matches · loaded messages".
- **Rows:**
  - The sender's avatar (40 dp, as the chat shows it), then the name and the time.
  - Up to three lines of excerpt around the first match, with every occurrence highlighted.
  - Time format: time only today; weekday and time within six days; "Oct 5" this year; "Oct 5, 2025" in other years.
  - Rows are newest first under day headings ("Today", "Yesterday", weekday, date), and each message appears once.
- **Groups:** "Messages" and "Members" tabs with counts. Members matches display names and usernames. Each member row shows the avatar, the name, `u/username` and a Host badge, and tapping it opens the app's profile. Direct chats have no tabs.
- **Jump:** tapping a row reverses the motion, scrolls the conversation to the message and gives it the app's highlight flash. Matched words stay highlighted in visible bubbles while search is active.
- **Match bar:** after a jump, a slim bar over the composer shows "2 of 12" with older and newer arrows. A results button reopens the screen with the same query and position, and a close button ends search. Ending search restores the composer and draft.
- **Scope:** only loaded, visible messages are searched. Edits show their latest text. Redacted, removed and non-text messages are skipped. The list ends with "Searched 240 loaded messages".
- **States:**
  - No match: "No messages match", with "Try another word. Only loaded messages are searched."
  - Failure: "Couldn't search this chat". The log never includes text or queries.
  - No loading state is needed.
- **Live updates:** new messages refresh the results in place. A room or account switch closes search and drops its query, results and recents.
- **Back:** first closes the keyboard, then the screen. From the match bar, back ends search.

**Should:**

- Media rows with a thumbnail and a type label when a caption matches.
- A long press on a row shows the app's message actions.

**Later** (stages B and C, [ADR 0005](../decisions/0005-reddit-chat-search-history-source.md)):

- Search across all chats with People, Messages and All tabs.
- Filter pills: `from:` with a sender picker, `has:` and a date sheet (On, Before, After, Between, quick ranges).
- Relevance sort, persisted recents, and "Search older messages".

## Native integration

| Concern | Decision |
|---|---|
| Entry point(s) | The header icon (the app's `icon_search_24`) and Search in chat details |
| Native components reused | The app's icons, `rdt_*` colours, `RedditBase` text styles, its primary colour for highlights, and `AvatarView` for avatars. The header colour is sampled so the reveal matches every theme |
| Navigation & state | An overlay above the conversation, which keeps its state. The jump uses the app's scroll-to-message event (its `event_id` deep-link path). The query and list position survive between the screen and the match bar |
| Theming & accessibility | Light, dark and AMOLED. Targets are 48 dp or larger, with descriptions. Day headings are TalkBack headings and the status line is a live region. Font scale and animation scale apply |
| Settings | Patch-time (`default = false`). No runtime toggle until W02 (`T-009`) |
| Built with | Themed Android Views ([ADR 0006](../decisions/0006-reddit-screens-as-themed-views.md)) |

Morphe has no chat search, so the two do not overlap.

## Data, protocol & privacy

- **Source:** the conversation's presentation snapshot (edits, redactions, visibility; event ID, sender, time, room). Members and power levels come from the room repository state the chat view model already holds; the group-members screen reads the same state, so no extra query is needed. Avatars are `mxc://` URLs resolved through the app's content-URL resolver.
- **Storage:** memory only. The index goes when search closes, and recents go on a room or account change or at process end.
- **Work and network:** one background thread, and the index is rebuilt only on a new snapshot. There are no requests; avatars come from the app's image cache.
- **Accounts:** a session or room change closes search.

## Adaptation from the reference

The in-room result list, jump, status line and coverage line are kept, with the app's own flash and a screen grown from the header. Global People, Messages and All tabs, filters, operators and backfill are later (W05, W06). The Members tab is new: the extension's People tab lists chats, meaningless inside one room.

## Acceptance

1. Off by default, and it targets the pinned version only.
2. The icon opens the screen with the header motion in all themes. Back keeps the draft.
3. Rows, day headings and highlights are correct. Edited and redacted messages, no-match, and room or account switches behave as described.
4. Tapping a row jumps to the message and flashes it. The match bar steps through matches and reopens the results.
5. The Members tab works in groups.
6. Search works offline with no stored data.
7. Not applied means the app is unchanged.

## Out of scope / later

The Later items above (W05, W06, `T-006`) and a runtime toggle (W02, `T-009`).

---

# Part B — Implementation

## Target

| App | Package | APK type (APKMirror / Uptodown) | Pinned versions (validated) | Experimental | Minimum known |
|---|---|---|---|---|---|
| Reddit | `com.reddit.frontpage` | APKM | none yet | `2026.49.0` (version code `2649050`, min SDK 32) | `2026.49.0` |

Universal APKM for the x86_64 emulator, arm64-v8a for phones; identical DEX.

## Fingerprints

All matched exactly once on `2026.49.0` under `--validate` (2026-12-09). Anchors only:

- **Header:** `ChatHeaderActionsFingerprint`, with Compose group keys `0x2968529c` and `-0x5cd57260` (build-specific).
- **AndroidView:** `ComposeAndroidViewFingerprint`, with `(Function1, L, Function1, L, I, I)` and literal `-0x6a521d79`.
- **State:** the `toString` strings `"ChatViewState(session="`, `"RoomSummaryViewState(roomId="` (with Matrix `Membership` and Reddit `RoomType`) and `"ContentViewState(messages="`.
- **Message:** `"Message(moderationStatus="` (timeline event, redaction flag), the `getBody()` write, and the `MessageType.TEXT` getter.
- **Matrix:** `"TimelineEvent(root="`, `", originServerTs="` and `"SenderInfo(userId="`.
- **Jump:** `"ScrollToMessage(eventId="`, and the `ChatViewModel` method that constructs and returns the chat state.
- **Members, avatars and profile** (static read, 2026-12-09): the chat view model's room repository state (joined-member flow and power levels, read by runtime shape); the power-levels helper for Host (level 100); the `mxc://` content-URL resolver; `AvatarView`'s constructor and loader; the chat navigator's `(roomId, userId)` profile push.
- **Planned:** the in-bubble text accessor, Compose key `0x77d9905f` then the last `return-object`.

## Hooks

| Where | What it does | Extension call |
|---|---|---|
| Header actions composable, before the first state read | Renders the search icon | `ChatSearch.render(Object, Object)` |
| View state builder, before its return | Records which view model owns the session and room | `ChatSearch.bindViewModel(Object, Object)` |
| Extension bridges, bodies replaced at patch time | Read the snapshot, host `AndroidView`, build the scroll event and send it with `CompositionViewModel.onEvent`; resolve `mxc://` avatars and open the app's profile screen | `readSnapshot`, `renderAndroidView`, `readMessage`, `newScrollToMessage`, `dispatch`, `mediaUrl`, `openProfile`, `newAvatar`, `loadAvatar` |

## Expectations

| ID | Must be true | Level | Result |
|---|---|---|---|
| X1 | Off by default; experimental `2026.49.0` only | L1/L2 | pass (2026-12-09) |
| X2 | Icon opens the screen with the header motion; all themes; draft kept | L3 | not verified (screen not built; header-morph prototype ran) |
| X3 | Matching, rows, day headings, edits, redactions, switches | L3 | not verified (not built) |
| X4 | Jump and flash; match bar steps and reopens results | L3 | partial: prototype jump dispatched, no logcat errors |
| X5 | Members tab in groups | L3 | not verified (not built) |
| X6 | Offline, no requests or storage | L3 + review | not verified |
| X7 | Not applied means unchanged | L2 | pass (scaffold: 11 DEX hashes kept) |

## Standing checks

| ID | Check | Result |
|---|---|---|
| S1 | `--validate`, no multi-match | pass for the prototype (universal APKM) |
| S2 | No obfuscated names in code; anchors above | pass (review) |
| S3 | Not applied means no UI or work | pass (scaffold) |
| S4 | No fail-silent matching (`match()` only) | pass (review) |
| S5 | API 26+ (`checkAndroidApi`) | pass |
| S6 | Hooks catch and log without text or queries | review pass; L3 pending |
| S7 | Works with other Reddit patches here | n/a (first Reddit patch) |
| S8 | English `values/` strings and conventions | pass |

## Verification record

- **2026-12-09:** the header-morph prototype passed L0–L2 (universal APKM, `--validate`) and ran signed in on `tweakbox-api35` (Android 15, x86_64); the jump dispatched with no logcat warnings. Experimental `2026.49.0` only. See the [journal](../journal/2026-12-09-reddit-chat-search-screen-and-details.md).
- **Not verified:** the screen above (not built) and the arm64-v8a phone.

## Known limits

- Searches only loaded messages, sometimes fewer than the app's cache.
- Group keys need a re-check each update.
