# Reddit — Search history, storage and performance

- **Parent:** [Chat Search](README.md)
- **Updated:** `2026-12-14`
- **Verified:** `2026.49.0`
- **Summary:** Private per-account SQLite history, backward paging, restart coverage and performance checks.

[ADR 0010](../../decisions/0010-reddit-chat-search-index-and-coverage.md) covers opt-in persistence. Session-only mode retains the same search and paging behavior until the current session ends.

## Session paging contract

At `@v2026.49.0` use Reddit Android’s v3 rooms with state and timeline, account data for pinned room IDs, and room events with before, after, seq, include and optional parent. Keep one writer per session. Deduplicate room IDs and page cursors. Reserve one history job at a time. Do not repeat completed reads on query edits, navigation, pause or a change of search scope. Prefer SDK events, then consume received timeline chunks before requesting older pages. Use distinct cursor ranges for threads. Never infer that the gap between two isolated events is covered.

Restart restores saved positions and recomputes SDK-only coverage from current local rows. A failed response, overlapping server page or Reddit’s own requests can still produce overlap. Make no claim of complete history from the directory, a short response, a stalled cursor or an exhausted memory budget. Keep search usable on partial data. Separate pins on conversations from pinned events in each room.

## What the user sees

| Action | Immediate result | History traffic initiated by search |
|---|---|---|
| Open Chats home | Prepare search and discover rooms | Refresh directory and pins if stale or missing local rooms |
| Open search | Recents and locally available categories | None |
| Type, filter, clear, switch tabs or return | Read the same local snapshot, show coverage and update as local data arrives | None |
| Search a single room | Current visible messages and locally available older matches for that room | None |
| Search globally | Same rows across eligible conversations. Restricting to one chat has the same semantics as opening it directly. | None |
| Choose **Search older messages** | Offer Save and search or This session. Show progress, Pause and Continue. | Only unresolved, safely bounded gaps in the selected scope |
| Repeat a covered search or switch entry | Reuse committed rows, coverage and ongoing work | None for covered or already reserved windows |

Limit each session backfill action to ten requests or 15 seconds between dispatches. Rotate through the remaining conversations. Pause after the current request, on closing search, on rate limits or at an estimated memory budget. Continue from the next uncovered position. Keep raw pages, tokens and queries out of the index.

## One reader for both entry points

1. Intersect the active account’s joined rooms with the requested IDs. Resolve picker labels to IDs. Exclude hidden, left and inaccessible rooms. Fail closed when scope is unknown.
2. Reconcile SDK events, live presentation and optional saved history with shared visibility, edit and ordering rules. Coalesce changes by room. Reuse decoded messages across query edits.
3. Reconcile changed chunks, edits, redactions and membership before considering network. Timestamps alone miss out-of-order events. A new head opens only a new gap. Preserve older verified ranges. SDK eviction proves neither deletion nor visibility. Suppress uncertain rows until verified.
4. Identify events by account, room and event ID. Track thread membership separately. Confirmed messages replace pending echoes. Validate edit sender and version. Deletions beat stale pages and edits. Erase content and search keys together and keep a suppression marker while a parent could reappear.
5. Use one revision for rows and counts. Order by descending original time with stable room and event ID ties. Use the full tuple for continuation. Invalidate changed pages, preserve the visible event anchor and discard stale callbacks.

## Persistent storage

Choose **Save and search** once, or enable saving from **Filters → Search storage**. After a restart, restore rows only for rooms confirmed accessible by the SDK or fresh directory. Publish locally verified results before waiting on the network. Reuse directory freshness for ten minutes when all stored rooms are still known and visible locally. A missing or stale roster needs a new membership check. Directory responses may include overlapping timeline heads.

The account file lives in Android’s private no-backup directory. Its name hashes the fixed homeserver and Matrix ID. Android sandboxing applies. There is no separate database encryption. Session replacement revokes the old writer and callbacks. Saved rows remain for that account across logout until explicitly cleared. A hidden, departed or inaccessible room loses its rows and coverage on reconciliation.

| SQLite table | Purpose |
|---|---|
| room | Integer key per room and per-chat opt-out |
| message | One row per room and event including the current body, minimal media references, sender, time, edit and thread metadata or a deletion marker |
| stream | Highest observed position and compact disjoint intervals per room and parent thread. Only positions observed by the extension survive. |
| metadata | Last successful discovery time |

One writer saves changed rows and coverage together per page. A failed transaction preserves the previous checkpoint. Rebuild the in-memory search index on a worker and reuse it for typing and tabs. No avatar bytes, downloaded media or duplicate global message bodies. Limit the file to 64 MiB and check for 16 MiB free on open. The session ingestion budget still applies. Storage errors pause paging and expose recovery.

Clearing one chat deletes its rows and intervals together. SQLite can reuse freed pages so file size need not fall. Automatic saves skip it until another explicit backfill. Disable and clear all closes the file and deletes the database for this account. Both actions leave Reddit’s cache intact.

## Query cost

- Compile each expression once. Narrow by room, sender, type and local calendar bounds before testing bodies. Reuse prior hits only for proven subset queries at the same revision. For OR, a candidate restriction must cover every branch. Exact checks decide all hits, including short words, substrings, phrases, punctuation, emoji and negative-only searches.
- Start with a streaming scan over bounded batches of eligible rows, a warm cache of folded text and cancellation between batches. Use a stable case fold and original text offsets for highlighting. Benchmark an optional per-block trigram prefilter against that baseline for large accounts. Skip it for short or unsupported patterns. Require identical hits against a full scan, including after edits. Do not rely on word-token matching for arbitrary substrings.
- Render the first 50 hits, then page on demand. Compute full counts separately at lower priority. Distinguish pending counts from zero. Defer snippets, spans and avatar binding until rows are visible. Query changes cancel readers and obsolete UI deliveries. They do not restart a history download.
- Bound each batch and resident cache independently of searchable history. A rare match in an older quiet room must survive. No UI-thread disk work, JSON decoding or full-list sorting.

## Gap scheduler

These are validation targets, including live checks still pending. The current implementation is described above.

The SDK has token pagination and a sequence-based room events path [note:chat-search]. Do not translate a token into a sequence number or assume contiguous dates. Verify direction, inclusivity, stream membership, maximum page size and terminal signals on the Android path. Reddit Tweaks' backward cursor rules are a test hypothesis. Treat main timelines and each thread independently.

1. Import validated SDK coverage and known individual event positions first. Distinguish a stored event from proof of continuity around it. Record complete page boundaries even when no message matches. A filtered result, minimum timestamp, empty local query or oldest cached event never proves the beginning of a room.
2. For the requested streams subtract committed spans, known exact positions and active reservations from the required domain. Split around holes. Reserve one bounded interval atomically. A global search and an open chat share this coordinator. Overlapping jobs subscribe to the existing result and queue only the remainder.
3. Immediately before dispatch, reconcile fresh SDK writes, native paging already in progress, account generation, visibility, cancellation and the reservation. Shrink or drop newly covered work. If a known event lacks a comparable position, the API cannot avoid a known span or the native request boundary is unknown, defer the affected window. No speculative refresh, directory poll or per-hit request.
4. Prefer the active room, then fairly rotate other eligible streams by most recent uncovered boundary. Start with one in-flight request per account and a small explicit budget of ten pages or 15 seconds per Continue action. Respect native throttling, retry-after and offline status. Stop on cancellation, scope loss, no progress, repeated cursor, storage pressure or budget. Never loop on a failed page.
5. Validate the response against the reserved stream. Commit visible events, tombstones, actual proven coverage and the next cursor together, then release the reservation. Merge only adjacent verified intervals of the same cursor family and generation. Never mark an entire requested range covered solely because the call succeeded. Unexpected duplicate events are idempotent. Reject stale owners.
6. On restart, reconcile expired work against SDK and durable progress before retry. Never replay committed windows. If a response could have been lost before commit, mark uncertain and require explicit resume after reconciliation. Completion requires a verified head, continuous coverage to a supported end marker and a known complete room and thread inventory. Never infer a stopping boundary from timestamps alone.

**Gap fixture** — With 0–60, 70 and 81–100 present, request 71–80 and 61–69. Receiving 76–80 before dispatch shrinks the first window to 71–75.

## Proof gates

| ID | Offline evidence required before rollout |
|---|---|
| H1 | Differential fixtures compare global limited to one room with room search, including quiet rooms beyond both old caps, edits, deleted content, duplicate thread replies, equal timestamps and date boundaries. |
| H2 | Fake pager records exact requested intervals. Assert zero for covered, offline, cancelled, unsupported, hidden and concurrent duplicate work. Cover split gaps, native updates before send, token mismatch, overlap, no progress and budget exhaustion. |
| H3 | Kill before and after commit, expire leases, swap accounts mid-read, delete during a write and simulate disk full. Verify coverage never outruns durable rows and no old session can repaint or recreate data. |
| H4 | Compare cold and warm runs at 20k and 100k rows. Record p50 and p95 first-page and count latency separately, peak heap, disk bytes per message, rows decoded and requests. Initial warm p95 target is 150 ms after debounce on the reference emulator. Measure before tuning. |
| H5 | Check storage consent, ownership, deletion, restart behavior and live paging boundaries. Validate against the pinned SDK and a controlled fixture. Keep unproven paths disabled. |
