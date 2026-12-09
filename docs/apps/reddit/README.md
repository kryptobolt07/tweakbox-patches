# Reddit

- **App:** `com.reddit.frontpage`
- **Updated:** `2026-12-09`
- **Summary:** Official Reddit Android app. Target 2026.49.0 (APKM). Chat search is the first feature (proof of concept on a branch); the rest of the Reddit Tweaks catalog is assessed for native fit.
- **Compatibility:** `COMPATIBILITY_REDDIT` (on branch `poc/reddit-chat-search` until its first patch lands)
- **Reference:** Reddit Tweaks browser extension (`../redditchat`), as a behaviour reference only ([ADR 0003](../../decisions/0003-reddit-tweaks-is-a-behaviour-reference.md))

The current, sanitized truth about the Reddit app. Evidence is in the journal. No decompiled code or obfuscated names ([ADR 0002](../../decisions/0002-sanitized-research-in-git.md)).

## Start here

- **What to build next:** [feature-catalog.md](feature-catalog.md) (Reddit Tweaks features, their native fit and their overlap with Morphe's own Reddit patches) and the master plan [reddit-tweaks-parity](../../plans/master/reddit-tweaks-parity.md).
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
- **Morphe overlap:** Morphe's Reddit bundle (about 90 patches) already provides settings, a shared extension, feed hooks and many feed, comment and media tweaks. Check `feature-catalog.md` before speccing anything, and design our patches to coexist with it (standing check S7).

### Chat

- Chat runs on Element's **Matrix Android SDK** (minified) plus Reddit's own chat feature, data and repository layers. Homeserver: `matrix.redditspace.com`.
- **Storage:** a Room (SQLite) `RoomSessionDatabase` per session. Tables `event` and `timeline_event` (with a sequence id) join on room and event ids. `chunks` holds pagination tokens, and `room_summary` holds rooms. The cache covers only history the app has already fetched.
- **Paging:** standard Matrix token pagination, plus Reddit's custom v3 room-events API (sequence cursor, direction, window, scope, thread). Both persist to the session database. Route strings live only in the DEX string pool.
- **No server message search:** the SDK's search task ships, but nothing calls it and no route exists. Reddit Tweaks confirms the homeserver lacks `/search`. `user_directory` search is for people.
- **Auth:** the room service is session-scoped. Its HTTP client adds the session's Authorization header, so reuse it rather than handling tokens.
- **Conversation screen:** takes `room_id`, `thread_id` and `event_id` route arguments. A timeline listener maps SDK events into the presentation model, which already applies edits, redactions and visibility. Candidate anchors are the log strings `onTimelineUpdated: size : ` and `Timeline updated. Messages size: `.
- Open choice of history source: [ADR 0005](../../decisions/0005-reddit-chat-search-history-source.md).

## Data & protocol

Protocol facts from Reddit Tweaks (web, behaviour reference). They still need confirming against the app's own calls:

- Room history uses `GET /rooms/{id}/events` with `dir=b`, a window of about 100, `include=timeline,state`, a `seq` cursor and an optional `parent` (thread root). Reddit also has custom room-list and member endpoints.
- Search syntax users already know from the extension: words, `"phrase"`, `OR`, `NOT`, `-word`, parentheses, `from:`, `has:link|image|gif|video|audio|file`, `after:` and `before:` (`YYYY-MM-DD`).

## UI conventions

- Reuse the app's own components: the New Chat username search (`matrix_new_chat_search_*` resources) shows the search field and empty-state style. Never reuse its username-specific copy.
- Features follow the app's light and dark themes and its Compose typography. They must not look bolted on ([ADR 0003](../../decisions/0003-reddit-tweaks-is-a-behaviour-reference.md)).
- Settings: Morphe's Reddit bundle adds its own settings screen. Whether Tweakbox settings can join it or need their own entry is open (master plan W02).

## Pitfalls

- jadx fails on about 770 classes. Use apktool smali for those.
- Retrofit route annotations are not readable in jadx, so search DEX strings. Room `CREATE TABLE` statements for the Matrix tables do not exist as strings, so find the tables through their `INSERT`/`DELETE` SQL.
- Decompiling needs about 5 GB of heap. Run jadx and apktool one after another on machines with little free RAM.
- zsh expands `--include=*.java` in grep, so quote globs.

## Open questions

- Compose insertion point for a conversation-header action, and whether the `event_id` route can jump to a loaded message (plan on branch `poc/reddit-chat-search`, `T-007`).
- Settings integration alongside Morphe's Reddit settings (master plan W02).
- Whether the SDK cache holds most of a typical user's history ([ADR 0005](../../decisions/0005-reddit-chat-search-history-source.md)).
