# Reddit — Search history, storage and performance

- **Parent:** [Chat Search](README.md)
- **Updated:** `2026-12-13`
- **Verified:** `2026.49.0`
- **Summary:** Proposed shared local reader, optional account store, gap scheduling, consistency rules and offline tests for stage C.

[ADR 0010](../../decisions/0010-reddit-chat-search-index-and-coverage.md) is proposed. The prototype is offline and memory-only.

## What the user sees

| Action | Immediate result | History traffic initiated by search |
|---|---|---|
| Open Chats home | Existing list and search launcher | None |
| Open search | Recents and locally available categories | None |
| Type, filter, clear, switch tabs or return | Read the same local snapshot, show coverage and update as local data arrives | None |
| Search a single room | Current visible messages and locally available older matches for that room | None |
| Search globally | Same rows across eligible conversations. Restricting to one chat has the same semantics as opening it directly. | None |
| Choose **Search older messages** | Explain save option if disabled. Show target, progress and Stop. Continue displaying results. | Only unresolved, safely bounded gaps in the selected scope |
| Repeat a covered search or switch entry | Reuse committed rows, coverage and ongoing work | None for covered or already reserved windows |

Keep scope, results and progress separate. Example labels include “47 matches in saved history”, “Checking older messages · 3 of 8 chats”, “No matches in available history” and “Paused · Continue”. Offer older history only where a real gap remains. Explain an unsafe gap as “Some history is unavailable”. Show a last-synced marker offline. Never label an incomplete search “No messages ever”. A list of known chats can itself be partial.

## One reader for both entry points

1. Capture the active session generation and the eligible joined room IDs. A room query intersects that set with one stable ID. Resolve names in pickers to IDs. Immediately remove hidden, left or inaccessible rooms. If scope cannot be established, fail closed.
2. Read the SDK locally in bounded batches. The presentation snapshot can paint the current room early. Reconcile it with SDK events, live changes and optional saved rows before reporting settled counts. Feed both screens through the same visibility, edit, ordering and matching functions. Coalesce updates per room. Cache the decoded projection across query edits. Never reload every room on a timeline object change.
3. Treat changed chunk revisions, edits, redactions, membership events and invalidations as targeted work. Reconcile changed or uncertain local ranges before considering network. A high timestamp alone misses out-of-order events and edits. A new head adds only a new gap. Preserve older verified ranges unless their generation is invalidated. If incremental markers are unreliable, rescan local metadata, then reproject changed rows. SDK eviction alone proves neither deletion nor visibility. Suppress unverifiable rows pending reconciliation.
4. Use one event identity per account and room. Attach thread membership independently, so a reply present in two streams appears once. A confirmed event replaces its pending echo. Resolve edits by validated version order. A redaction or removal wins over older pages and late edits. Remove body, links, media descriptors and search keys in the same transaction. Keep a minimal suppression marker while the parent could reappear.
5. Each result page and count belongs to one revision. Sort by original send time descending with stable room and event ID tie-breakers. Use the entire tuple as the continuation key. On changes invalidate affected pages, preserve the visible event anchor and recompute counts. Never append a page from an earlier query, account or revision.

## Storage proposal

Use one private, backup-excluded database per account. Bind ownership to the verified homeserver and stable account identity, with an opaque file name. Session changes invalidate all open handles and queued callbacks. One writer, short transactions and bounded reader batches. Without the store, query SDK data with the same semantics.

| Logical data | Contents and keys |
|---|---|
| Conversations and people | Stable IDs, display metadata references, eligibility revision and participant identities. Refresh labels separately from messages. |
| Messages | Unique room and event ID, sender ID, original time, latest version, text once, attachment flags and minimal jump metadata. Use integer local keys for repeated identities. |
| Relations | Thread membership, structured mention targets if available, pending edit identity and deletion markers. Keep no previous text versions. |
| Coverage | Room, stream, cursor family and generation, verified boundaries, head and end evidence, continuation and last successful local reconciliation. Keep disjoint intervals disjoint. |
| Work | Active interval reservation, owner generation, expiry, retry-after and stop reason. Never store the search query as part of a job. |

Index per-room chronological paging and global chronological paging with deterministic tie-breakers. Add sender or type indexes only when measured plans justify their write and storage cost. Avoid raw JSON, avatar bytes, thumbnails, result caches on disk and duplicate per-room/global bodies. Keep queries and recents in session memory only.

Show logical and actual disk usage including journals and indexes. Offer per-chat removal, delete-all and disable. Stop writers before deletion, detach readers, remove companion files and verify no callback can recreate the store. Exclude deliberately cleared scopes from automatic persistence until the user opts back in. Clearing this index leaves Reddit's cache intact. Purge on logout or loss of access. On account switch revoke the prior generation synchronously and never show its data to the new account. Pause ingestion at the storage budget or low free space. No silent eviction with intact coverage. An explicit trim invalidates the corresponding intervals atomically.

## Query cost

- Compile each expression once. Narrow by room, sender, type and local calendar bounds before testing bodies. Reuse prior hits only for proven subset queries at the same revision. For OR, a candidate restriction must cover every branch. Exact checks decide all hits, including short words, substrings, phrases, punctuation, emoji and negative-only searches.
- Start with a streaming scan over bounded batches of eligible rows, a warm cache of folded text and cancellation between batches. Use a stable case fold and original text offsets for highlighting. Benchmark an optional per-block trigram prefilter against that baseline for large accounts. Skip it for short or unsupported patterns. Require identical hits against a full scan, including after edits. Do not rely on word-token matching for arbitrary substrings.
- Render the first 50 hits, then page on demand. Compute full counts separately at lower priority. Distinguish pending counts from zero. Defer snippets, spans and avatar binding until rows are visible. Query changes cancel readers and obsolete UI deliveries. They do not restart a history download.
- Bound each batch and resident cache independently of searchable history. A rare match in an older quiet room must survive. No UI-thread disk work, JSON decoding or full-list sorting.

## Gap scheduler

The SDK has token pagination and a sequence-based room events path [note:chat-search]. Do not translate a token into a sequence number or assume contiguous dates. Verify direction, inclusivity, stream membership, maximum page size and terminal signals on the Android path. Reddit Tweaks' backward cursor rules are a test hypothesis. Treat main timelines and each thread independently.

1. Import validated SDK coverage and known individual event positions first. Distinguish a stored event from proof of continuity around it. Record complete page boundaries even when no message matches. A filtered result, minimum timestamp, empty local query or oldest cached event never proves the beginning of a room.
2. For the requested streams subtract committed spans, known exact positions and active reservations from the required domain. Split around holes. Reserve one bounded interval atomically. A global search and an open chat share this coordinator. Overlapping jobs subscribe to the existing result and queue only the remainder.
3. Immediately before dispatch, reconcile fresh SDK writes, native paging already in progress, account generation, visibility, cancellation and the reservation. Shrink or drop newly covered work. If a known event lacks a comparable position, the API cannot avoid a known span or the native request boundary is unknown, defer the affected window. No speculative refresh, directory poll or per-hit request.
4. Prefer the active room, then fairly rotate other eligible streams by most recent uncovered boundary. Start with one in-flight request per account and a small explicit budget of ten pages or 15 seconds per Continue action. Respect native throttling, retry-after and offline status. Stop on cancellation, scope loss, no progress, repeated cursor, storage pressure or budget. Never loop on a failed page.
5. Validate the response against the reserved stream. Commit visible events, tombstones, actual proven coverage and the next cursor together, then release the reservation. Merge only adjacent verified intervals of the same cursor family and generation. Never mark an entire requested range covered solely because the call succeeded. Unexpected duplicate events are idempotent. Reject stale owners.
6. On restart, reconcile expired work against SDK and durable progress before retry. Never replay committed windows. If a response could have been lost before commit, mark uncertain and require explicit resume after reconciliation. Completion requires a verified head, continuous coverage to a supported end marker and a known complete room and thread inventory. Never infer a stopping boundary from timestamps alone.

**Example using inclusive sequence positions** — Known ranges are 1–60 and 81–100. The SDK also has position 70. Global and room searches together can reserve only 71–80 and 61–69. If native paging supplies 76–80 before dispatch, the first request shrinks to 71–75. A server that cannot express these exact windows gets no request. After both gaps commit, changing words, switching screens and restarting require zero history requests for 1–100.

## Proof gates

| ID | Offline evidence required before rollout |
|---|---|
| H1 | Differential fixtures compare global limited to one room with room search, including quiet rooms beyond both old caps, edits, deleted content, duplicate thread replies, equal timestamps and date boundaries. |
| H2 | Fake pager records exact requested intervals. Assert zero for covered, offline, cancelled, unsupported, hidden and concurrent duplicate work. Cover split gaps, native updates before send, token mismatch, overlap, no progress and budget exhaustion. |
| H3 | Kill before and after commit, expire leases, swap accounts mid-read, delete during a write and simulate disk full. Verify coverage never outruns durable rows and no old session can repaint or recreate data. |
| H4 | Compare cold and warm runs at 20k and 100k rows. Record p50 and p95 first-page and count latency separately, peak heap, disk bytes per message, rows decoded and requests. Initial warm p95 target is 150 ms after debounce on the reference emulator. Measure before tuning. |
| H5 | Confirm S2 ownership, deletion, consent and bounded paging semantics before enabling storage or any history traffic. Validate against the pinned SDK and a controlled fixture. Keep unproven paths disabled. |
