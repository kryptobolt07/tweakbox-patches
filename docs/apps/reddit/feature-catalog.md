# Reddit Tweaks → Reddit Android: Feature Catalog

The ranked backlog: every Reddit Tweaks feature that fits the Android app and that neither the app nor Morphe's Reddit bundle already gives. Read the ranked table to pick work. Read one section of [feature-briefs.md](feature-briefs.md) for detail. The `reddit-feature-spec` skill turns a brief into a spec. The master plan [reddit-tweaks-parity](../../plans/master/reddit-tweaks-parity.md) orders the work.

Last reviewed `2026-12-09`:

- Reddit Tweaks: README, `docs/FEATURE-MAP.md` (all 16 rows) and specs.
- Morphe: `MorpheApp/morphe-patches` at `49488bb` (84 user-facing Reddit patches).
- The app: Reddit `2026.49.0` string resources.

Method and evidence are in the [journal](../../journal/2026-12-09-reddit-feature-inventory.md).

## How rows are ranked

- **Impact (1–5)** = reach × pain, counting only the gap left after what the app and Morphe already do.
  - 5: most users, daily.
  - 4: large group, high pain, no workaround.
  - 3: regular users, real annoyance.
  - 2: a niche, or a small gain.
  - 1: rarely wanted.
- Rows sort by impact. Ties sort by effort.
- **Effort:** S is a menu or hook with no new storage. M is one hook plus a local store or a small screen. L is several hooks, a new screen, background work or an external service.
- **Fit:**
  - high: a clear gap, and hookable.
  - medium: needs design work or an ADR, or has unknowns.
  - low: the gain is small.
- **State:** `idea` → `spec proposed` → `planned` → `in-progress` → `shipped`.

## Ranked backlog

| Rank | ID | Feature | Impact | Effort | Fit | What's left after the app and Morphe | State |
|---|---|---|---|---|---|---|---|
| 1 | C1 | [Chat search](feature-briefs.md#c1-chat-search): find any message in any chat, with filters, and jump to it | 5 | L (sliced) | high | All of it. The app has no message search, only username search | in-progress (spec rewritten 2026-12-09) |
| 2 | K1 | [New-comment tracking](feature-briefs.md#k1-new-comment-tracking): highlight comments since your last visit, `+N new` on feed cards | 4 | M | high | The app's version is a Premium perk and has no feed counts. Morphe has nothing | idea |
| 3 | F1 | [Muting rules](feature-briefs.md#f1-muting-rules): mute users, domains and comment text, with exceptions, expiry and quick-mute | 4 | M | high | Morphe filters only post titles and bodies (regex) and flair. Expiry, users, domains, comments and the peek row are missing | idea |
| 4 | P5 | [Search your saved and lists](feature-briefs.md#p5-search-your-saved-and-lists): search inside Saved, Upvoted, Hidden and History | 4 | M | high | Reddit has never had saved search. Morphe has nothing | idea |
| 5 | P1 | [Restore deleted content](feature-briefs.md#p1-restore-deleted-content): show deleted comments, post bodies and authors from a public archive | 4 | M–L | medium | All of it. Needs a third-party service and privacy ADR | idea |
| 6 | P2 | [Removal detection](feature-briefs.md#p2-removal-detection): find out when your own posts or comments were silently removed | 4 | L | medium | The app shows only some moderator notices. Needs signed-out checks and background work | idea |
| 7 | P4 | [Reverse image search](feature-briefs.md#p4-reverse-image-search): search an image on Google Lens, Bing, Yandex or TinEye | 3 | S | high | All of it. Quick win: a menu item that opens a URL | idea |
| 8 | C3 | [Chat details](feature-briefs.md#c3-chat-details): tap a chat's name for its members, media, links, pins and quick actions | 3 | M | high | The app opens a plain settings page. Reddit Tweaks has no equivalent; inspired by Discord | spec proposed |
| 9 | V1 | [Video and sound control](feature-briefs.md#v1-video-and-sound-control): volume memory, sound on open, hold for 2×, loop policy, tap action | 3 | M | medium | The app has autoplay modes. Morphe has speed, quality and PiP. The gestures and sound rules are missing | idea |
| 10 | P3 | [Extended viewed history](feature-briefs.md#p3-extended-viewed-history): keep more than Reddit's ~10 recent posts, including NSFW | 3 | M–L | medium | The app's History tab is capped and leaves out NSFW posts | idea |
| 11 | A2 | [Bulk redaction](feature-briefs.md#a2-bulk-redaction): overwrite or delete your own posts and comments in bulk | 3 | L | medium | The app deletes one item at a time. Destructive, so it needs heavy safeguards | idea |
| 12 | P6 | [Advanced search syntax](feature-briefs.md#p6-advanced-search-syntax): `r/`, `u/`, `site:`, `flair:`, phrases, `OR` and `NOT` in Reddit search | 3 | L (slice S–M) | medium | The app sends queries as typed | idea |
| 13 | K2 | [Comment navigation gaps](feature-briefs.md#k2-comment-navigation-gaps): back to top, previous and sibling jumps, highlight your own comments | 2 | S | high | The app has a next-comment jump button. Morphe has collapse, AutoMod and threadline colours | idea |
| 14 | F4 | [Stop auto-translation](feature-briefs.md#f4-stop-auto-translation): always show posts in their original language | 2 | S–M | medium | The app has a translation toggle. Confirm whether it fully stops auto-translation | idea |
| 15 | F2 | [Feed filter gaps](feature-briefs.md#f2-feed-filter-gaps): several post types at once, filters in communities and custom feeds | 2 | M | medium | Morphe's content-type filter takes one type, on Home and Popular only | idea |
| 16 | A3 | [Raffles](feature-briefs.md#a3-raffles): draw random winners from a post's commenters | 1 | M | low | All of it, but niche | idea |

## Shared infrastructure (not features)

| ID | What | Needed by | Notes |
|---|---|---|---|
| S1 | Settings home for Tweakbox options | everything | Morphe adds a "Morphe" row to Reddit's Settings (Reddit `2026.30.0`+) and keeps its options in categories. We need our own row or a way to join Morphe's (master plan W02, `T-009`) |
| S2 | Local per-account store, with stored data you can see and delete | C1, K1, F1, P2, P3 | One design for all features. Reddit Tweaks keeps all data on the device and separates it by account |
| S3 | Export and import of settings and mute rules | F1 | Later. Reddit Tweaks also imports RES filters |
| S4 | Signed-out request path | P2 | Compares the public view with your own view. Budget and backoff rules are in the P2 brief |

## Not in the backlog

Excluded on purpose, so nobody re-investigates them. Re-check the Morphe rows at each phase start: Morphe may grow and the app may change.

| ID | Feature | Why excluded |
|---|---|---|
| F3 | Clean shared links | Morphe `Sanitize sharing links` (also lets you change the share domain) |
| F5 | Keep your place on Back | Morphe `Keep feed position` and `Disable refresh on back` |
| F8 | Single post-type filter, flair filter, title and body keyword filter | Morphe `Content type filter` (one type, Home and Popular), `Flair filters` and `Keyword filters` (regex). Gaps are F1 and F2 |
| K3 | Threadline colours, collapse all, AutoMod and bot collapse, remember collapsed, copy comment text | Morphe `Colorize comment indent lines`, `Collapse all comments`, `AutoModerator comments`, `Remember collapsed comments` and `Copy text` |
| V2 | Downloads (gallery, location, video and GIF) | The app downloads images, GIFs and media. Morphe `Download all from gallery` and `Download location` |
| V4 | Playback speed, default quality, PiP and background play | Morphe `Video playback speed`, `Default video quality` and `Video PiP` |
| V5 | Autoplay modes for video and GIF | The app has autoplay settings (Always, Wi-Fi only, Never) |
| P7 | Hidden profile activity | Morphe `Search hidden profiles` |
| A1 | Account switcher, anonymous browsing | The app has native multiple accounts and anonymous mode |
| F9 | Mute or hide a community, block a user, blur NSFW | The app does these natively. F1 adds only what is lighter or missing |
| C2 | Faster chat updates, chat startup and scroll fixes, room header pop-out | Web tab lifecycle and rendering; the app manages its own sync |
| F6 | Mobile web header, "Open in app" prompts, smooth scrolling, scrollbar, feed card text selection, Recent Posts column, page tools | Web-only |
| V3 | Visual similarity search, embed player controls, searching a paused video frame | Depends on a third-party index (infini.wtf), browser iframes or an upload host. Low fit, L effort |
| F7 | Awaiting-approval filter | Moderators already have the mod queue. The non-moderator mode depends on a third-party archive |
| P8 | Profiles that blocked you; archives of banned and private communities | Goes around other users' privacy choices, or shows content that was never public. Won't do |
| K4 | Unlock the app's Premium "Highlight new comments" | Unlocking a paid perk. K1 builds its own local version instead |
