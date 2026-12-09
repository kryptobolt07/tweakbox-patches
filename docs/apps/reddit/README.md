# Reddit

- **App:** `com.reddit.frontpage`
- **Updated:** `2026-12-09`
- **Summary:** Official Reddit Android app. Target 2026.49.0 (APKM). Chat search and chat details are the first features (specs written, proof of concept on a branch); 16 features are ranked by impact in the feature catalog.
- **Compatibility:** `COMPATIBILITY_REDDIT` (on branch `poc/reddit-chat-search` until its first patch lands)
- **Reference:** Reddit Tweaks browser extension (`../redditchat`), as a behaviour reference only ([ADR 0003](../../decisions/0003-reddit-tweaks-is-a-behaviour-reference.md))

The current, sanitized truth about the Reddit app. Evidence is in the journal. No decompiled code or obfuscated names ([ADR 0002](../../decisions/0002-sanitized-research-in-git.md)).

## Start here

- **What to build next:** [feature-catalog.md](feature-catalog.md) (the ranked backlog, plus what the app and Morphe already cover), one section of [feature-briefs.md](feature-briefs.md) for detail, and the master plan [reddit-tweaks-parity](../../plans/master/reddit-tweaks-parity.md).
- **Specs, decisions and journal:** filter the indexes in `docs/specs/`, `docs/decisions/` and `docs/journal/` by `reddit`.
- **New feature from the extension:** use the `reddit-feature-spec` skill (`.claude/skills/reddit-feature-spec/SKILL.md`).

## Targets & packaging

- Pin policy: follow Morphe's newest Reddit target ([ADR 0004](../../decisions/0004-reddit-version-policy.md)). Current: `2026.49.0`, version code `2649050`.
- APKMirror APKM bundles. The universal bundle (arm64-v8a, armeabi-v7a, x86_64) feeds the x86_64 emulator and decompiling; the arm64-v8a bundle is for phones. Their 11 DEX files are identical, so fingerprints validated on one hold for both. Keep patched outputs apart.
- The base APK declares `minSdk` 29 and `targetSdk` 36. Morphe and APKMirror use 32 as the minimum. Signing certificate SHA-256 `970b91143813b4c9d5f3634f672c9fcaa5621b4efaaedafd6c235cbbb869736f`, same as Morphe's pin.
- Local inputs: the user supplies APKMs in `analysis/downloads/`. `scripts/decompile.sh` writes to `analysis/com.reddit.frontpage/<version>/` (a symlink to `/opt/dev` on the main machine).

## Architecture

- UI is Jetpack Compose throughout the chat screens. Navigation uses screen classes with route arguments.
- R8 obfuscates most code, but Kotlin coroutine metadata keeps many original class names, which map roles quickly. Prefer anchors on unique strings and resource names.
- **Morphe overlap:** Morphe's Reddit bundle (84 user-facing patches at `49488bb`) already provides settings, a shared extension, feed hooks and many feed, comment and media tweaks. Its coverage is summarised in the [inventory journal](../../journal/2026-12-09-reddit-feature-inventory.md). Check the catalog's "Not in the backlog" table before speccing anything, and design our patches to coexist with it (standing check S7).

### Chat

- Chat runs on Element's **Matrix Android SDK** (minified) plus Reddit's own chat feature, data and repository layers. Homeserver: `matrix.redditspace.com`.
- **Storage:** a Room (SQLite) `RoomSessionDatabase` per session. Tables `event` and `timeline_event` (with a sequence id) join on room and event ids. `chunks` holds pagination tokens, and `room_summary` holds rooms. The cache covers only history the app has already fetched.
- **Paging:** standard Matrix token pagination, plus Reddit's custom v3 room-events API (sequence cursor, direction, window, scope, thread). Both persist to the session database. Route strings live only in the DEX string pool.
- **No server message search:** the SDK's search task ships, but nothing calls it and no route exists. Reddit Tweaks confirms the homeserver lacks `/search`. `user_directory` search is for people.
- **Auth:** the room service is session-scoped. Its HTTP client adds the session's Authorization header, so reuse it rather than handling tokens.
- **Conversation screen:** takes `room_id`, `thread_id` and `event_id` route arguments. A timeline listener maps SDK events into the presentation model, which already applies edits, redactions and visibility. Candidate anchors are the log strings `onTimelineUpdated: size : ` and `Timeline updated. Messages size: `.
- **Jump to a message:** the app's own chat event `ScrollToMessage(eventId=…)`, sent to the chat view model's public `onEvent` (it extends `com.reddit.screen.presentation.CompositionViewModel`). It is the same path that `event_id` deep links use. It scrolls to the message and flashes it for about 1.5 s. If the message isn't loaded, it reloads the timeline around it.
- **Header tap:** the top bar sends one singleton `OpenSettings` event. The view model opens `com.reddit.matrix.feature.roomsettings.RoomSettingsScreen` (argument `room_id`), titled "Direct Chat Settings" or "Group Chat Settings". It offers mute, pin or unpin, hide or leave, persistent messaging, and invite, but no member list.
- **Members:** `com.reddit.matrix.feature.groupmembers.GroupMembersScreen` lists the joined members from the SDK room (display name and avatar). Hosts come from power levels and are labelled "Host" (`matrix_admin`). The chat UI shows no presence. The room repository state behind the chat view model already exposes the same joined-member flow and the power-levels content, so a screen inside the chat can read them without opening the members screen. A member is "Host" at power level 100; the power-levels helper's `(userId) -> int` applies the users map, then `users_default`, then 0.
- **Message types:** text, image, sticker, GIF and unknown. There are no file messages. Links are pre-detected per message, with ranges. Pins come from the `m.room.pinned_events` state, and a pinned-message tap uses the same jump.
- **Open a profile:** the chat navigator on the chat view model has a `(roomId, userId)` method that builds `UserActionsScreen` and pushes it. That is the path the members screen uses.
- **Avatars:** Compose in the chat. For Views, the unobfuscated `com.reddit.ui.AvatarView` loads profile icons and snoovatars through the app's Glide. Member and sender avatar fields are Matrix `mxc://` URLs; convert them with the app's content-URL resolver (the helper that checks the `mxc://` prefix and appends `&method=` and `&height=`) before handing the URL to `AvatarView`.
- Open choices: the history source ([ADR 0005](../../decisions/0005-reddit-chat-search-history-source.md)) and the UI technology for new screens ([ADR 0006](../../decisions/0006-reddit-screens-as-themed-views.md)).

## Data & protocol

Protocol facts from Reddit Tweaks (web, behaviour reference). They still need confirming against the app's own calls:

- Room history uses `GET /rooms/{id}/events` with `dir=b`, a window of about 100, `include=timeline,state`, a `seq` cursor and an optional `parent` (thread root). Reddit also has custom room-list and member endpoints.
- Search syntax users already know from the extension: words, `"phrase"`, `OR`, `NOT`, `-word`, parentheses, `from:`, `has:link|image|gif|video|audio|file`, `after:` and `before:` (`YYYY-MM-DD`).

## UI conventions

- Reuse the app's own components: the New Chat username search (`matrix_new_chat_search_*` resources) shows the search field and empty-state style. Never reuse its username-specific copy.
- Features follow the app's light and dark themes and its Compose typography. They must not look bolted on ([ADR 0003](../../decisions/0003-reddit-tweaks-is-a-behaviour-reference.md)).
- Settings: Morphe adds a "Morphe" row to Reddit's Settings (a copied Compose row on 2026.30.0+), and it opens Morphe's categorised options. Whether Tweakbox settings join it or get their own row next to it is open (master plan W02, `T-009`).

## Pitfalls

- jadx fails on about 770 classes. Use apktool smali for those.
- Retrofit route annotations are not readable in jadx, so search DEX strings. Room `CREATE TABLE` statements for the Matrix tables do not exist as strings, so find the tables through their `INSERT`/`DELETE` SQL.
- Decompiling needs about 5 GB of heap. Run jadx and apktool one after another on machines with little free RAM.
- zsh expands `--include=*.java` in grep, so quote globs.

## Open questions

- Compose insertion point for a conversation-header action, and whether the `event_id` route can jump to a loaded message (plan on branch `poc/reddit-chat-search`, `T-007`).
- Settings integration alongside Morphe's Reddit settings (master plan W02, `T-009`).
- Native-status questions that change feature scope, such as the Premium new-comment highlight, the comment jump button, auto-translate and the History cap (`T-010`).
- Whether the SDK cache holds most of a typical user's history ([ADR 0005](../../decisions/0005-reddit-chat-search-history-source.md)).
