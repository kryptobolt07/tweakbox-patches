# Reddit — Chat Search Spec

- **Status:** `in-progress`
- **Updated:** `2026-12-09`
- **App:** `com.reddit.frontpage`
- **Summary:** The chat header expands into a search field. Matches in loaded messages are listed newest first and highlighted in bubbles, and tapping or stepping jumps to each one. Offline and opt-in.
- **Reference:** Reddit Tweaks Chat Search (`docs/specs/chat-history-search-spec.md`, `docs/specs/search-syntax.md` in the extension repo)
- **Patch(es):** `Search chat messages` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/chat/ChatSearchPatch.kt`)
- **Extension:** `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/ChatSearch.java`
- **Compatibility:** `COMPATIBILITY_REDDIT`
- **Decisions:** [ADR 0005](../decisions/0005-reddit-chat-search-history-source.md) (history source, stage A here)
- **Plan:** [plan](../plans/active/reddit-chat-search.md)

Living spec: edit in place, bump `Updated:`, and keep it under ~12 KB. This spec covers stage A of ADR 0005 (master plan W04). Stages B and C (W05, W06) extend it once the ADR is accepted.

---

# Part A — Product

## Summary

Reddit's Android app has no way to find an old message in a chat: the only search in chat looks up usernames for a new chat. This feature adds a search action to an open direct or group conversation. It finds text in the messages the conversation has loaded, shows each match with its sender, time and a highlighted excerpt, and takes the user to the message when they tap it.

## Philosophy

- **Feels like Reddit's own feature.** It uses the app's icons, search field, sheet, typography and colours, in light and dark themes.
- **Never lose the user's place.** Closing search returns to the same conversation with the draft and scroll position intact. Jumping to a result is the only thing that scrolls.
- **Honest about coverage.** The panel says it searches loaded messages. It never implies it searched the whole history.
- **Local and private.** Search runs on the device over what the app already shows. It adds no network requests and stores nothing.
- **Off until chosen.** The patch is opt-in at patch time and does nothing when it is not applied.

## Behaviour

**Must (first slice):**

- A search icon appears in the conversation header of a joined direct, titled-direct or group chat. It does not appear for invites, channels or other room types.
- **Opening:** tapping it turns the header into search mode. The header background is revealed in a circle from the icon. A rounded search field grows out of the icon to fill the header, and the avatar and name slide out and fade. A back arrow takes the place of the app's own. The field takes focus and the keyboard opens. At the bottom, a match bar slides up over the message composer. The motion takes about 300 ms with an emphasized ease and follows the system animation scale.
- **Matching:** a trimmed, non-empty query matches plain-text message bodies by case-insensitive substring. Results update about 120 ms after the last keystroke.
- **Results list:** while the user types, a results card drops down under the header. Each row shows the sender, the date and time, and an excerpt of up to about 180 characters around the first match, with the matched text highlighted. Rows are newest first, and an event appears at most once. The list scrolls on its own when it is longer than about half the screen.
- **Match bar:** it shows "N results" while the list is open and "2 of 12" once the user has jumped. Up steps to the next older match and down to the next newer one. A list button reopens the results card. The keyboard's search key jumps to the newest match.
- **Jump:** tapping a row, or stepping with the arrows, closes the card and the keyboard, scrolls the conversation to that message, and gives the message the app's own highlight flash.
- **In-bubble highlight:** while search mode is open, every occurrence of the query in the visible text bubbles gets a highlight background, and the current match is drawn stronger. Links, mentions and long-press keep working. With search closed, rendering is untouched apart from one flag check.
- **States:** blank input shows no card. No match shows "No matching messages" in the card and "No results" in the bar. A failure shows "Couldn't search this chat" and logs nothing about the chat text or query.
- **Scope:** only the messages the conversation currently shows are searched. Edits show their latest text, and redacted, removed and non-text messages are skipped. The bar labels its count as loaded messages ("12 in loaded messages").
- **Live updates:** when new messages load, the results and counts refresh. Switching room or account leaves search mode and drops the query and results, including pending ones.
- **Closing:** back (arrow, gesture or key) first closes the results card if it is open, then leaves search mode with the reverse animation. The draft is kept, and the scroll position stays wherever the last jump left it.

**Could (later stages, see Out of scope):** search across rooms, filters, query syntax and older history.

## Native integration

| Concern | Decision |
|---|---|
| Entry point(s) | An icon button in the conversation's Compose header row next to the existing actions, using the app's `icon_search_24` and its navigation icon colour |
| Native components reused | The app's icons (`icon_arrow_back_24`, `icon_close_24`, `icon_chevron_up`, `icon_chevron_down`), its field and line colours (`rdt_field_color`, `rdt_line_color`), the `RedditBase` text appearances and the app's highlight colour (`rdt_ds_color_highlight`, to confirm on device). The header background is sampled from the rendered header, so the reveal matches light, dark and AMOLED themes exactly |
| Navigation & state | Search mode is an overlay on the chat's window, not a new screen. Back unwinds the card, then search mode. Jumps use the app's own scroll-to-message path (**to confirm**, plan A05). The draft and timeline are not touched |
| Theming & accessibility | Colours come from theme attributes or the sampled header. Icon targets are 48 dp, each with a content description. The count is a polite live region for TalkBack. Text follows the system font scale. Motion follows the system animation scale, so it is off when animations are off |
| Settings | Patch-time only (`default = false`). There is no runtime toggle until the settings home exists (master plan W02, T-009) |

Coexistence: Morphe's Reddit patches have no chat search (catalog, "Not in the backlog"), so the two do not overlap.

## Data, protocol & privacy

- **Source:** the open conversation's presentation snapshot, the same list the chat screen renders, read when the header recomposes. It already applies Reddit's edit, redaction and visibility rules and carries each message's event ID, sender, timestamp and room ID. See the dossier's chat section for the stack.
- **Storage:** none. The index lives in memory on one worker thread while search mode is open and is dropped when it closes.
- **Performance:** the index is rebuilt only when the snapshot changes, and refinements of the last query search the previous results. The bubble highlight reads a single volatile query, does nothing when it is null, and caches the highlighted text per message body and query.
- **Network:** none. Search works offline on a loaded timeline.
- **Accounts:** the snapshot belongs to the active session. A change of session or room closes the panel.

## Adaptation from the reference

| Reference behaviour | Here | Why |
|---|---|---|
| Global search across every room with People, Messages and All tabs | Later (stage B) | Needs a cross-room source; ADR 0005 stages it after the in-room hook is proven |
| Backfills history into a per-account index with coverage spans | Later (stage C) | Background network and storage need their own ADR |
| Highlighted matches; click jumps to the message | Kept | Core of the feature |
| `from:`, `has:`, `after:`/`before:` filters, phrase, `OR`, `NOT` | Later (W05, W06) | Little value over one loaded room |
| Floating panel over the page | Adapted: the header becomes the field, with a dropdown card and a match bar | The usual in-chat search pattern on Android (Telegram, WhatsApp, Google Messages) |
| Newest first, de-duplicated by event ID | Kept | Same expectation in a mobile chat |

## Acceptance

Referenced as `X1`… in Part B.

1. The patch is off by default and only targets the pinned version.
2. In a joined direct or group chat, the header shows the search icon. Tapping it animates the header into a search field in light, dark and AMOLED themes. Back reverses it and keeps the draft.
3. Mixed-case queries find loaded, visible text. Blank, no-match, edited and redacted messages, a room switch and an account switch behave as described.
4. Tapping a result or stepping with the arrows scrolls to that message and flashes it. Matched words are highlighted in the visible bubbles only while search is open.
5. Search works offline and adds no requests or stored data.
6. With the patch not applied, the app is unchanged.

## Out of scope / later

- Cross-room search, filters and coverage labels: master plan W05 (needs ADR 0005 accepted).
- Older-history backfill and the extension's query syntax: W06 and `T-006`.
- A runtime on/off switch: W02 (`T-009`).

---

# Part B — Implementation

## Target

| App | Package | APK type (APKMirror / Uptodown) | Pinned versions (validated) | Experimental | Minimum known |
|---|---|---|---|---|---|
| Reddit | `com.reddit.frontpage` | APKM | none yet | `2026.49.0` (version code `2649050`, min SDK 32) | `2026.49.0` |

The universal bundle is the x86_64 emulator input and the arm64-v8a bundle is the phone and release target. Their base DEX files and signing certificate match, so they share fingerprint research. Keep their patched outputs apart.

## Fingerprints

| Fingerprint | Method role | Anchors (strings, literals, resource ids, full types) | Unique on | Notes |
|---|---|---|---|---|
| `ChatHeaderActionsFingerprint` | Composable for the conversation header actions | literals `0x2968529c`, `-0x5cd57260` (Compose group keys), a one-`int` call right after the first, then an object field read | `2026.49.0` (to validate) | Group keys change between builds; re-check on every update |
| `ComposeAndroidViewFingerprint` | Compose `AndroidView` | parameters `(Function1, L, Function1, L, I, I)`, literal `-0x6a521d79` | `2026.49.0` (to validate) | Used to host the icon button |
| `ChatViewStateFingerprint` | Chat screen state `toString` | `"ChatViewState(session="`, `", room="`, `", content="` | `2026.49.0` (to validate) | Gives session, room and content fields |
| `RoomStateFingerprint` | Room summary state `toString` | `"RoomSummaryViewState(roomId="`, `", membership="`, `", roomType="`; Matrix `Membership`, Reddit `RoomType` | `2026.49.0` (to validate) | Filters to joined DM, titled DM and group |
| `ContentStateFingerprint` | Content state `toString` | `"ContentViewState(messages="`, `List` field | `2026.49.0` (to validate) | The rendered message list |
| `VisibleMessageFingerprint` | Visible message `toString` | `"Message(moderationStatus="`, `", timelineEvent="`, `", isRedactedContent="`; Matrix `TimelineEvent` | `2026.49.0` (to validate) | Redaction flag |
| `MessageBodyFingerprint` | Visible message constructor | `getBody()` call then a `String` field write | `2026.49.0` (to validate) | Displayed body (latest edit) |
| `MessageTypeFingerprint` | Visible message type getter | returns Reddit `MessageType`, reads `MessageType.TEXT` | `2026.49.0` (to validate) | Text messages only |
| `TimelineEventFingerprint` | Matrix `TimelineEvent.toString` | `"TimelineEvent(root="`, `", eventId="`, `", senderInfo="` | `2026.49.0` (to validate) | Event ID and sender |
| `EventMetadataFingerprint` | Matrix `Event.toString` | `", originServerTs="`, `", roomId="` | `2026.49.0` (to validate) | Timestamp and room check |
| `SenderInfoFingerprint` | Matrix `SenderInfo.toString` | `"SenderInfo(userId="` then a `String` field | `2026.49.0` (to validate) | Display name |
| Jump to message | **to confirm** | **to confirm** | | Research in progress (plan A05) |

## Hooks

| Fingerprint | Where | What the hook does | Extension call |
|---|---|---|---|
| `ChatHeaderActionsFingerprint` | before the first state field read after the skip check | renders the search icon for the current chat state | `ChatSearch.render(Object, Object)V` |
| Bridges (`ChatSearch.readSnapshot`, `ChatSearch.renderAndroidView`, `ChatSearchIndex.readMessage`) | extension method bodies replaced at patch time | read the matched fields and call Compose `AndroidView` without naming app classes in Java | — |

## Expectations

| ID | Must be true | Level | Evidence | Result |
|---|---|---|---|---|
| X1 | Off by default; advertises only the experimental `2026.49.0` target | L1/L2 | Bundle metadata; Morphe Desktop selection | pass (scaffold, 2026-12-09) |
| X2 | Icon and header search mode in DM and group chats, light, dark and AMOLED; Back keeps the draft | L3 | Screen recording on the emulator | not verified (functional patch not yet on device) |
| X3 | Query rules, edits, redactions, room and account switches | L3 | Controlled chats on device | not verified (needs a signed-in test account) |
| X4 | Tap or step scrolls to the message and flashes it; in-bubble highlight only while open | L3 | Screen recording | not verified (not built) |
| X5 | Offline, no requests, no storage | L3 + review | Airplane-mode test; code review | not verified |
| X6 | Not applied means unchanged | L2/L3 | DEX hashes of default run; launch | pass (scaffold: all 11 DEX hashes preserved) |

## Standing checks

| ID | Check | Evidence | Result |
|---|---|---|---|
| S1 | `--validate` passes on the experimental target; no multi-match fingerprints | `artifacts/patched/.../result.json` | pending (functional patch) |
| S2 | No obfuscated names in patch or extension code; anchors recorded above | `npm run check`, review | pass (review) |
| S3 | Not applied means no UI, threads, I/O or hook work | L2 default run | pass (scaffold) |
| S4 | No fail-silent matching | `npm run check`; every fingerprint uses `match()` | pass (review) |
| S5 | Extension runs on API 26+ | `./gradlew buildAndroid` (`checkAndroidApi`) | pass (2026-12-09) |
| S6 | Hooks catch and log failures without chat text or queries | review; `adb logcat` during L3 | review pass; L3 pending |
| S7 | Works with this source's other Reddit patches | first Reddit patch | n/a (no other Reddit patch yet) |
| S8 | English `values/` strings with positional placeholders; metadata follows conventions | `npm run check` | pass |

## Verification record

- **Latest run (`2026-12-09`):** L0 and L1 pass on the merged branch. The scaffold passed L2 on the universal APKM and an L3 signed-out launch on `tweakbox-api35` (Android 15, x86_64); see [journal](../journal/2026-12-09-reddit-preparation-and-chat-stack.md). Experimental `2026.49.0` only; no pinned stable version yet.
- **Not verified:** the functional patch at L2 and L3 (pending), the arm64-v8a phone run.

## Known limits

- Searches only messages loaded into the open conversation, which can be fewer than the app has cached.
- Compose group keys in `ChatHeaderActionsFingerprint` and `ComposeAndroidViewFingerprint` are build-specific; each app update needs a re-check.
