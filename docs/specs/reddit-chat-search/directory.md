# Reddit — Complete chat directory

- **Parent:** [Chat Search](README.md)
- **Updated:** `2026-12-14`
- **Verified:** `2026.49.0`
- **Summary:** Account-wide room inventory with independent type, status and access, saved between restarts and reconciled by counts.

## Product behaviour

C04 replaces C01's joined-and-visible scope. Every room any source has shown this account gets one row, keyed by room ID, **before** filtering. Type, membership, visibility, pin, access and origin are separate fields. Unknown values stay unknown. Reddit's inbox and native stores are never changed.

| Room | Chats list | Messages and history |
|---|---|---|
| Joined direct, titled direct, group | Name, or **Group** | Searchable |
| Joined modmail or community | Type and subreddit when known | Searchable. Community history needs an explicit chat selection because those rooms can be very large. |
| Hidden | **Hidden** label. Never unhidden. | Found by a search or filter, absent from the untouched opening screen |
| Request | **Request** label. Opens natively and never accepts. | None read or requested |
| Left or banned | Status label. A tap explains why it cannot open. | None. Saved rows are purged. |
| Status unknown | **Status unknown** label with the best known name | None until membership is proven |
| Unfamiliar type, or no name | **Other type**, or a descriptive fallback name | Follows membership |

Default **Chats** lists all of them, pins first, then recent activity. A temporary native preview is counted but not listed. **Chat type or status** is a multi-select filter: choices of one sort widen, types and statuses together narrow. It also limits messages and history. **In chat** uses the same rows.

## Where rooms come from

Static findings `@v2026.49.0` [note:chat-room-directory]. Server behaviour is unverified.

- **The native cache cannot be a complete list.** Sync sends rooms the server calls inactive, and the SDK then deletes their rows. Absence is not evidence of departure. Sync still delivers every later new, changed or departed room.
- **Android never pages the room list.** Its one caller asks for a direct room with a given user. The paged request comes from the browser extension's behaviour. Whether it omits some types is unknown.
- **Past departures are not synced**, because the filter never asks for left rooms.
- **`m.direct` is stored for every account** and can name rooms that neither the list nor the cache contains. It proves a relationship, not membership.
- **Hidden state is room account data.** The room list does not include it, so a room missing from the cache has unknown visibility.

The sources are therefore a union: saved directory, native rows of every membership, `m.direct`, account pins and the paged list.

## Merge rules

1. Apply the saved directory first, then the native cache, then the server.
2. A missing field never erases a known one. A raw account ID or default portrait is a placeholder that anything better replaces.
3. Native membership applies only when the native value **changed** since it was last seen. An unchanged row can be older than the server list.
4. If a list entry and its own member event disagree, keep the one that grants less.
5. Messages need joined status, no refusal and no native row saying otherwise. A stale row can hide messages, never expose them.
6. Only confirmed loss of access purges messages and coverage. The room keeps its row and status.

## Requests

| Trigger | Traffic |
|---|---|
| First discovery, or explicit **Refresh chat list** | One paged traversal, about one request per 200 rooms, plus account pins |
| Restart with saving enabled | None while the saved list is under 7 days old. An interrupted list continues at its saved page. |
| Restart without saving | One traversal per app process |
| New, changed or left rooms | None. Native sync already reports them. |
| **Search older messages** | Up to 3 of the 10 requests read state, without messages, for rooms of unknown status. Each room is asked once. |

A missing name, type or portrait never triggers a request. An expired saved cursor restarts once. A repeated cursor, or three pages without a new room, stops the traversal, marks the list partial and waits a day unless refreshed. Short and empty pages are not treated as the end.

## Storage

The directory shares the account file and the saving choice in [ADR 0010](../../decisions/0010-reddit-chat-search-index-and-coverage.md). Each page's rooms commit with the position after it. Only changed rooms are rewritten. Raw responses, tokens and member lists are not stored. **This session** keeps everything in memory. **Disable and clear all** deletes it with the messages.

## Counts and diagnosis

User-reported fixture. Account changes can move it.

| Membership | Direct | Modmail | Total |
|---|---:|---:|---:|
| Joined | 1,856 | 18 | 1,874 |
| Pending | 3 | 0 | 3 |
| Left | 14 | 4 | 18 |
| Total | 1,873 | 22 | 1,895 |

Reported search total: 1,786, so 109 rooms are missing. The old reader dropped rooms in seven places: hidden, not joined, other types, missing type or membership, no display name, a conflicting native row, and server-only rooms when the list was skipped as fresh. Modmail, requests and departures explain at most 39. **The cause of the other 70 or more is unconfirmed.** The extension also counts an untyped room with one other person as direct, so type totals can differ slightly.

**Filters → Search storage** shows totals by type, status and source. Logcat tag `TweakboxChatSearch` prints one `directory` line with the full type and status table after each change. Both hold counts only. `unexplained` must be 0: every room belongs to a source and to one cell.

## Phone check

1. Open **Search storage** on the same account and at the same time as the extension. Compare total, type and status. Every difference must map to a count.
2. With saving enabled, force-stop and reopen. The total must stay, with `pages=0` in the log.
3. Open one Hidden, one Request, one Modmail and one Status unknown chat. Nothing may be unhidden, accepted, joined or marked read beyond what Reddit does itself when opening a chat.
4. Open a joined chat that Reddit has dropped from its cache. Native code should show a temporary preview. That is untested.
