# Reddit Tweaks → Reddit Android: Feature Catalog

The backlog of candidate features: every Reddit Tweaks feature area, how well it fits the native app, whether Morphe's own Reddit bundle already covers it, and where our work stands. The `reddit-feature-spec` skill reads and updates this table. The master plan [reddit-tweaks-parity](../../plans/master/reddit-tweaks-parity.md) orders the work.

Last reviewed `2026-12-09` against Reddit Tweaks' `docs/FEATURE-MAP.md` and README, and Morphe's Reddit patch list (`MorpheApp/morphe-patches`, `patches/.../reddit/`).

**Fit:**

- **high:** a clear gap in the app, and hookable.
- **medium:** valuable, but needs design work, has unknowns or partly overlaps.
- **low:** the app already covers it or the gain is small.
- **n/a:** web-only.

**State:** `idea` → `spec proposed` → `planned` → `in-progress` → `shipped`, or `won't do` / `covered by Morphe`.

| # | Feature (Reddit Tweaks area · their spec) | What it gives the user | Fit | Morphe overlap | State | Spec / notes |
|---|---|---|---|---|---|---|
| C1 | **Chat search** · `chat-history-search-spec.md`, `search-syntax.md` | Search every message in every chat, newest first, with filters (`from:`, `has:`, dates), People, Messages and All tabs, and jump to a result | high | none | in-progress (POC) | Branch `poc/reddit-chat-search`; history source in [ADR 0005](../../decisions/0005-reddit-chat-search-history-source.md) |
| C2 | Faster chat updates · `chat-startup-spec.md` | Keeps the web chat connection warm across tab switches | n/a | — | won't do | Web tab lifecycle; the app manages its own sync |
| C3 | Chat scroll and startup · `chat-scroll-spec.md` | Web chat scroll and startup fixes | n/a | — | won't do | Web-only rendering issues |
| F1 | **Content muting** · `unread-and-mute-spec.md` | Mute keywords, regex, users, communities, domains and flair, with exceptions, expiry and a "N muted · Show" peek | medium | `KeywordFiltersPatch`, `FlairFiltersPatch` | idea | Spec only the gaps: users and domains, expiry, the peek row and comment muting. Check what Morphe's filters cover first |
| F2 | Sort & filter feeds · `live-subreddit-filters-spec.md`, `custom-feed-filters-spec.md` | Filter by post type, flair, community and NSFW, and by date on profiles | low | `ContentTypeFilterPatch`, `FlairFiltersPatch`, `HomeFeedTabsPatch` | covered by Morphe | Revisit only for date filters on profiles |
| F3 | Clean shared links | Strips tracking parameters from shared links | low | `SanitizeSharingLinksPatch` | covered by Morphe | — |
| F4 | Stop auto-translation | Opens posts in their original language | medium | none found | idea | Confirm whether the app auto-translates and has a setting |
| F5 | Keep your place / smooth feeds · `smooth-feeds-sitewide-spec.md` | Back returns to the same posts | low | `KeepFeedPositionPatch`, `DisableRefreshOnBackPatch` | covered by Morphe | — |
| F6 | Mobile web header and app prompts · `mobile-home-header-spec.md`, `android-app-prompt-spec.md` | Hides "Open in app" prompts and the mobile web header | n/a | — | won't do | Web-only |
| F7 | Awaiting-approval filter · `unmoderated-filter-spec.md` | Shows posts held for review | low | none | idea | Niche; moderators only |
| K1 | **Unread comments** · `unread-and-mute-spec.md` | `+N new` badges per thread, a "previous visits" cutoff and a new-only filter | high | none | idea | Needs local per-thread visit history plus a comment-time hook; strong native fit |
| K2 | Comment ergonomics · `popup-settings-spec.md` | Colour-coded threadlines, jump buttons, bot collapse and Back to top | medium | `ColorizeCommentIndentLinesPatch`, `CollapseAllCommentsPatch`, `AutoModeratorCommentsPatch` | idea | Gaps: jump to the next or previous top-level comment, and Back to top. Check the app's own comment navigation |
| V1 | Video and GIF playback control · `video-control-spec.md` | Choose autoplay, tap and sound behaviour per media type; remember volume | medium | `VideoPlaybackSpeedPatch`, `DefaultVideoQualityPatch`, `VideoPipPatch` | idea | The app has an autoplay setting; the gaps are per-type choices and volume memory |
| V2 | Downloads | Download videos, GIFs, images and galleries | low | `DownloadAllFromGalleryPatch`, `DownloadLocationPatch` | covered by Morphe | Check whether Morphe covers video and GIF downloads |
| P1 | Profile discovery & archives · `subreddit-archive-spec.md`, `deleted-post-authors-spec.md` | Shows hidden profile activity and deleted comments or posts from public archives | medium | `SearchHiddenProfilesPatch` | idea | Gap: restoring deleted content from a third-party archive. Needs an ADR on the external service and privacy |
| P2 | Own removal detection · `own-removal-detection-spec.md` | Detects when your own posts or comments were silently removed | medium | none | idea | Needs paced signed-out checks; background-work and battery costs to design |
| P3 | Viewed history & recent posts · `viewed-history-spec.md` | A long local history of viewed posts | medium | none | idea | Confirm what the app's own history keeps |
| P4 | Visual & reverse image search · `visual-search-spec.md` | Reverse image search from any image | medium | none | idea | Native fit: a "Search image" action in the media viewer's menu that opens the chosen engine |
| A1 | Account switcher · `account-switcher-spec.md` | Multiple accounts without signing out | n/a | — | won't do | The app has native multi-account |
| A2 | Redaction · `redaction-spec.md` | Bulk overwrite or delete your own posts and comments | low | none | idea | Destructive account actions; defer |
| A3 | Raffles · `raffle-spec.md` | Draw winners from a post's commenters | low | none | idea | Niche |
| S1 | Popup & settings · `popup-settings-spec.md` | Per-feature switches and storage controls | n/a | `SettingsPatch` | — | Becomes shared infrastructure: where Tweakbox settings live (master plan W02) |

When a row gets a spec, link it in the last column and set State to `spec proposed`. Mark a row `covered by Morphe` only after checking that Morphe's patch actually gives the behaviour, and note any gap.
