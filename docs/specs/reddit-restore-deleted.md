# Reddit — Restore Deleted Content

- **Status:** `in-progress`
- **Updated:** `2026-12-15`
- **Verified:** `2026.49.0`
- **App:** `com.reddit.frontpage`
- **Summary:** Find public profile activity through Reddit search and optionally show archived profiles, community posts and comments in Reddit’s screens.
- **Reference:** Reddit Tweaks P1, P8 and public author search
- **Patch(es):** `Recover hidden and deleted content` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/`, `patches/src/main/kotlin/app/tweakbox/patches/reddit/network/`)
- **Extension:** `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/`
- **Compatibility:** `COMPATIBILITY_REDDIT`
- **Decisions:** [ADR 0019](../decisions/0019-reddit-archive-recovery-in-native-screens.md), [ADR 0018](../decisions/0018-reddit-settings-home.md)

# Part A — Product

## Interaction contract

| ID | Action | Expected result | Resets | Keeps | Budget | Check |
|---|---|---|---|---|---|---|
| I01 | Open Extra features after applying the patch | Hidden profile activity starts on. Use the archive starts off and explains which data leaves Reddit. No archive traffic while off. | — | Other switches | First frame | Phone, fresh settings |
| I02 | Search Reddit normally | Keep the original request and identity, including Reddit filters. No automatic anonymous retry. | — | Login and unrelated traffic | No second search | Interceptor fixture and phone |
| I03 | Open a thread with gaps and archive recovery enabled | Label replacements in the original rows. Preserve live rows, takedowns and ambiguous gaps. Leave navigation to Reddit. | — | Tree order and depth | Wait up to 2.5 s | ThreadRecoveryTest and phone |
| I04 | Open an empty profile Comments tab with archive recovery enabled | Label archived comments. Leave live comments and ordinary pagination alone. Scroll for older archived rows. | Cursor on profile change | Reddit tab and Back | Wait up to 6 s | ProfileRecoveryTest and phone |
| I05 | Disable recovery or switch accounts during a lookup | Discard stale results. Reload shows Reddit's own rows when off. | Archive cache on master off or session change | Already drawn screen | Next read | Phone, switch during load |
| I06 | Slow, missing, restricted or unreadable reply | Keep the original response. Never replay a completed Reddit request on a parsing failure. | — | Original screen | I03/I04 limits | Fixtures and phone |
| I07 | Visit a missing profile, closed community or profile Posts tab | Keep ordinary profiles and communities intact. Diagnostics record field shapes independently of recovery. | — | Native restrictions | No lookup on ordinary headers | Phone, compare each case |
| I08 | Open filtered Posts or Comments | With profile recovery on, use Reddit author search. Check the exact author. Keep existing rows and their cursor. Fall back to opted-in archive for empty tabs. | Local cursor on scope change | Reddit tabs, live order and controls | ≤6 s per read | ActivityRecoveryTest and phone, empty, banner and mixed |
| I09 | Open a deleted or suspended account | Only show a labelled archive view with matching evidence. Keep original unavailable screen on no match. Do not invent a live account or offer chat. | Scope on account change | Reddit navigation | ≤6 s | Fixtures and phone, Posts and Comments |
| I10 | Visit a banned or private community | Separate opt-in for community names. Show only historical public post previews with an archive label and no vote or join actions on the cards. Keep every other restriction, including age and legal blocks. | Scope on community change | Native Back | ≤6 s | Fixtures and phone, both reasons and restricted control |
| I11 | Scroll recovered feeds or turn recovery off | Bind local cursors to operation, scope and session. Expired or disabled cursors end locally. | Session cache on switch | Native paging for live feeds | No first-page replay | Fixture, scroll then disable |
| I12 | Tap profile search | Show Posts and Comments, loading each only when selected, and a way to run original Reddit search. Reuse the same pages when typing and changing tabs. | Tab scroll on new query | Profile, query on tab change | Local filter, no network per keystroke | Phone and ActivityIndexTest |
| I13 | Native, search and archive pages arrive in any order | One row per fullname. Native beats public search, then archive. Sort newest first and break ties by ID. Distinguish hidden public activity, confirmed removals and archive-only results. Missing from one page alone never proves deletion. | Session switch drops results | Source labels | One concurrent read per page key | ActivityIndexTest and phone |

## Native integration

Use the existing [Extra features](../decisions/0018-reddit-settings-home.md) list and Reddit's own rendered rows, SDUI cards, native Search screen, and native `Feed Options` bottom sheet. The Android profile destinations at @v2026.49.0 contain Posts, Comments, About and Saved.

**Target UX direction (updated 2026-12-15 from live testing):**
- **No custom search dialog:** Do not replace Reddit's native profile/community search with a custom `ProfileActivity` modal. Let Reddit open its own native Search screen and project recovered/archived posts and comments directly into Reddit's native search responses for hidden/curated profiles, deleted/suspended accounts, and banned/private communities.
- **Native card fidelity & post detail:** Recovered posts must match Reddit's native SDUI `CellGroup` cards (`MetadataCell`, `TitleCell`, `FlairCell`, `IndicatorsCell`, media/link cells, `PreviewTextCell`, action/metric footer). Tapping an archived post in a banned community must also open natively (reconstructing unavailable `PostsByIds` / post detail replies from Arctic Shift).
- **Compact native icons (no verbose text prefixes):** Indicate hidden/archived/removed state with native Reddit vector icons (`icon_hide`, `icon_archive`, `icon_remove`, `icon_delete`) and no `"Blocked"` / `"From Reddit search · "` / `"Recovered from the archive · "` text labels. Note from live testing: inline metadata placement (icon-only beside the post timestamp) was preferred over trailing-right placement on posts; review post vs comment icon placement before finalizing.
- **Native `Feed Options` filters:** Inject Activity (`All`, `Hidden only`, `Archive only`), Date, Post type, and `Oldest (Archive)` sort directly into Reddit's native `SubredditFeedOptionsBottomSheetScreen` (`SubredditFeedOptionsBottomSheetViewModel`) using native icons and submenus.

No web overlay, external viewer or new sign-in. The profile and archive switches are independent of [Signed-Out View](reddit-signed-out-view.md).

## Data, protocol & privacy

Only the chosen read operations may change. Filter activity on the device. The separate Reddit search action keeps Reddit’s normal filters and login. Arctic Shift receives item IDs, a queried profile name, opted-in community name and time boundaries over a separate cookie-free client after opt-in. Limit requests to 100 IDs, responses to 4 MiB and calls to 12 seconds. Respect cooldowns. Never infer an author from a neighbouring row. Archive recovery excludes admin removals and legal or age restrictions. No automatic actions on a user's behalf.

# Part B — Implementation

## Target

[Reddit Android](../apps/reddit/README.md) @v2026.49.0, version codes 2649050 (Android 12L+) and 2649001 (Android 10+, arm64). Experimental, separate universal and arm64 bundles.

## Fingerprints & hooks

<!-- code-ref:start (generated by `npm run docs:index`; do not edit) -->
### Fingerprints (from Kotlin)

| Fingerprint | Source | Anchors |
|---|---|---|
| `OkHttpClientBuildFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/network/Fingerprints.kt:10` | `class(Lokhttp3/OkHttpClient$Builder;)`, `name(build)`; returns `Lokhttp3/OkHttpClient;` |
| `CronetProviderInterceptorFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/network/Fingerprints.kt:18` | `string("CronetProviderInterceptor")`; returns `Ljava/lang/String;` |
| `OkHttpClientFinalizeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/network/Fingerprints.kt:25` | `call(okhttp3.OkHttpClient$Builder.interceptors)`, `call(java.util.List.removeAll)`, `call(okhttp3.OkHttpClient$Builder.addInterceptor)`; returns `V` |
| `OAuthHeaderHelperFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/network/Fingerprints.kt:40` | `string("Bearer ")`, `string("Authorization")`; returns `Lokhttp3/Request;` |
| `ApolloCreateCallFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/network/Fingerprints.kt:48` | `string("android_trace_seq_network_sample_rate")`, `string("memory-cache-only")`, `string("__REQUEST_TAG_")`; returns `Lcom/apollographql/apollo/a;` |
| `RequestBodyWriteToFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/network/Fingerprints.kt:55` | `class(Lokhttp3/RequestBody;)`, `name(writeTo)`; returns `V` |
| `ResponseBodyCreateStringFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/network/Fingerprints.kt:63` | `class(Lokhttp3/ResponseBody$Companion;)`, `name(create)`, `call(okhttp3.ResponseBody$Companion.create)`; returns `Lokhttp3/ResponseBody;` |
| `menuCtorMatch` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/FeedOptionsPatch.kt:138` | `name(<init>)` |
| `groupCtorMatch` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/FeedOptionsPatch.kt:151` | `name(<init>)` |
| `itemCtorMatch` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/FeedOptionsPatch.kt:163` | `name(<init>)` |
| `SearchPostsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:8` | `name(name)`, `string("SearchPosts")`; returns `Ljava/lang/String;` |
| `SearchCommentsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:15` | `name(name)`, `string("SearchComments")`; returns `Ljava/lang/String;` |
| `ProfileSearchClickFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:25` | `class(Lcom/reddit/profile/model/detailspage/handler/OnSearchClickEventHandler$handleEvent$2$1;)`, `name(invokeSuspend)` |
| `SavedCommentMetadataRowFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:47` | `string("saved_comment_metadata_row")`; returns `V` |
| `SavedCommentSectionFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:60` | `string("saved_comment_section_layout")` |
| `CreditBarComposableFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:65` | `string("Credit Bar")`; returns `V` |
| `FeedCreditBarWrapperFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:84` | `field(Lcom/reddit/feeds/impl/ui/converters/FeedCreditBarSurface;:Profile)`, `field(Lcom/reddit/ui/compose/ds/CreditBarActionPlacement;:Trailing)`; returns `V` |
| `CreditBarModerationTintFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:94` | returns `J` |
| `FeedOptionsViewModelInitFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:101` | `class(Lcom/reddit/screens/feedoptions/SubredditFeedOptionsBottomSheetViewModel;)`, `name(<init>)`; returns `V` |
| `FeedOptionsTapHandlerFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:109` | `name(emit)`, `field(Lcom/reddit/listing/model/sort/SortType;:BEST)`, `field(Lcom/reddit/listing/model/sort/SortType;:HOT)`, `field(Lcom/reddit/listing/model/sort/SortType;:NEW)`, `field(Lcom/reddit/listing/common/ListingViewMode;:CARD)`; returns `Ljava/lang/Object;` |
| `MetadataCellMapperFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:127` | `field(Lcom/reddit/feeds/model/PostMetadataModActionIndicator;:PINNED)`, `field(Lcom/reddit/feeds/model/PostMetadataModActionIndicator;:LOCKED)`, `field(Lcom/reddit/feeds/model/PostMetadataModActionIndicator;:REMOVED)` |
| `weightThenMethod` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/RecoveryBadges.kt:64` | — |
| `getLinkId` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/RecoveryBadges.kt:236` | `name(getLinkId)`; returns `Ljava/lang/String;` |
| `constructors` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/RecoveryIndicators.kt:26` | `name(<init>)`; `custom` |

### Hooks & extension bridges (from Kotlin)

| Fingerprint | Source | Extension calls |
|---|---|---|
| `ProfileSearchClickFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/ProfileSearch.kt:18` | `ProfileActivity.open(Ljava/lang/Object;Landroid/content/Context;Ljava/lang/Object;Ljava/lang/Object;)V` |
<!-- code-ref:end -->

## Sources and ordering

- @v2026.49.0 Reddit routes GraphQL traffic to both `gql-fed.reddit.com` and `cf.gql-fed.reddit.com` and obfuscates Okio (`RequestBody.writeTo` / `ResponseBody.source`), so `TweakboxNetwork` bridges request buffering at patch time and reads response bodies through `ResponseBody.byteStream()`.
- @v2026.49.0 `UserProfileDetails` reports profile filtering (`isProfileContentFiltered`) or `UnavailableProfile` (`VIEWER_BLOCKED`, retried via anonymous signed-out token). `SubmittedPostsFeedSdui` may carry `ProfilesNoContentBannerUnit` with a non-null `endCursor` even when `hasNextPage` is `false`; gate empty-tab recovery on `hasNextPage` only. Timestamps use `+0000` (no colon), parsed via `ThreadRecovery.epochSeconds`.
- @v2026.49.0 `SubredditInfoByName` for banned communities (`UnavailableSubreddit`) requires non-null `taxonomy: {taxonomyTopics: []}` and `communityLeaderboard: {isEnabled: false}` in reconstructed `Subreddit` headers; `SubredditFeedSdui` returns recommended filler edges alongside a leading `SortCell`, so archived community feeds preserve the leading `SortCell` and replace filler edges. Historical posts in banned communities may carry `quarantine: true` and `over_18: true`.
- @v2026.49.0 Arctic Shift answers HTTP 422 ("Timeout. Maybe slow down a bit") when a query runs past about 2 s, which happens under its own load as well as under bursts. `Archive` paces requests (`350 ms` spacing), honours `Retry-After` / `X-RateLimit-Reset`, retries a 422 twice with growing backoff, keeps answers by URL for 10 minutes in memory, and keeps them for a day in the app's private cache (`ArchiveStore`, at most 400 answers, wiped when the archive is turned off) so a page that opened once keeps opening while the archive is busy or after a restart. Threads come from `comments/search?link_id=…&sort=asc` in pages of 100, falling back to pages of 25; `sort=desc` and `comments/tree` time out on large threads. `/api/subreddits/search?subreddit=<name>` has no record for some banned communities (e.g. the_donald); their headers then take the name's capitalisation and member count from the community's archived posts.
- @v2026.49.0 **Converter and router.** `RecoveryInterceptor` routes by `X-APOLLO-OPERATION-NAME`; `ArchivePages` fills `PostsByIds`/`HomeFeedPostsByIds` nulls, a null `AdaptivePDP` page and a null `PostComments` forest; `ArchiveModel` turns archive records into Reddit's exact reply shapes (feed `CellGroup` with `MetadataCell`/`TitleCell`/`FlairCell`/`IndicatorsCell`/media cells/`ActionCell`/`MarginCell` and base64 cell ids, `SubredditPost` with `isArchived: true`, `Comment` nodes and the comment forest); `RichText` turns markdown into Reddit's RTJSON (bodies render nothing without it); `AuthorIcons` asks Reddit's own `ProfileDetailsByNames` for author avatars, batched, through the same chain and headers as the request it serves. Native posts also send a plain-text `html`. `ArchiveMedia` resolves archived media to Reddit's shapes: feed cells (`ImageCell`, `GalleryCell`, `LegacyVideoCell`, `YoutubeCell`, `LinkCell`), the post's `Media`/`gallery`/`thumbnail`, crosspost media, `.gifv` to mp4, rebuilt `v.redd.it` stream URLs, and `media_metadata` images and gifs in bodies as RTJSON `img`/`gif` blocks with their `richtextMedia` assets. Comments the archive only has as `[deleted]`/`[removed]` send Reddit's `removedByCategory` (`DELETED`/`MODERATOR`), so Reddit shows its own "Comment deleted by user" / "Comment removed by moderator" line.
- @v2026.49.0 **Status icons.** Reddit maps a card header's `statusIndicators` to its own action indicators (pinned, locked, removed, reported; its model also has archived). The patch hooks each card header model's constructor and `ActivityBadges.indicators` adds Reddit's archived or removed indicator for recovered posts, so Reddit draws the icon beside the timestamp itself. Archive cards also send `REMOVED` for removed posts. The trailing credit-bar icon remains only for hidden posts.
- @v2026.49.0 `ActivityRecovery` merges multi-page `SearchPosts`/`SearchComments` streams across native pages on selectively hidden profiles (with `250 ms` spacing and HTTP 429 cooldown in `ProfileSearch`) and continues via local `tbx_` cursors when native pages end. `ActivityCards` builds native SDUI `CellGroup` cards; `ActivityBadges` renders native Compose icons; `ActivityFilters` + `FeedOptionsPatch.kt` inject `Activity`, `Date`, `Post type`, and `Oldest (Archive)` into `SubredditFeedOptionsBottomSheetViewModel`.
- Keep four recent indexes per session with up to 1,200 items each. Share in-flight requests and retain up to eight recent page responses per index. Use fullnames for identity, including the post or comment prefix. A late native row replaces a public or archive copy. Only mark genuinely recovered/hidden items in `ActivityBadges` (after deduplicating against native rows).

## Open handoff items (2026-12-16)

1. **Replace custom `ProfileActivity` dialog with native Search projection:** Remove the custom search overlay override (`ProfileSearchClickFingerprint` -> `ProfileActivity`) and instead project hidden/archived profile and community results directly into Reddit's native Search screen responses.
2. **Investigate missing native Home feed items** reported on build `20261216-005048-5VWc6e`; not reproduced at the top of Home since.
3. **Archived media on device:** images, a YouTube embed and a GIF post (Reddit's GIF badge) render; check that a GIF animates, and check a `v.redd.it` video, a gallery and a comment with an image or giphy.
4. **Read-only controls:** grey out Join and other actions on banned communities and deleted accounts. Findings so far: the community header's join control has three states (Join, Leave and a no-action state with no label); the header watches Reddit's saved-communities table by `t5_` id through Reddit's join-state use case, and starts in the no-action state. Making that lookup miss (a name with no row) still showed Join, so a missing row seems to resolve to "not joined" somewhere after the lookup; the next step is to find where the header's state turns a missing row into Join. The post page's Join button is a separate component.
5. **Feed Options:** when Reddit's flair chips already sit under a `Filter` title, the added rows join that section without a second title (verified on `u/chuggingdeemer`). A filter tap reloads the feed by sending New with the time frame switching between none and All time, so Top and Controversial show "all time" under them afterwards.
6. **Native converter elsewhere:** profile feeds and headers of deleted or suspended accounts still use the older card and label code (`ActivityCards`, `ActivityHeaders.account`).
7. **Long threads:** the thread fetch stops at 300 comments with no "more comments" row; a 1,190-comment thread shows its first 300.

## Expectations

- Shared OkHttp integration installs each interceptor once. A separately built archive client skips both. No replay of mutations.
- Compare real reply shapes with the packaged Apollo selections and parser checks for missing profiles and communities. Check read-only controls, archive attribution and cache isolation before release.
- Phone checks follow I01–I13. Use read-only navigation. Inspect only structure logs for normal and unavailable variants, never dump reply contents.

## Dead ends

- @v2026.49.0 Replacing every search with a signed-out read lost normal search identity and did unnecessary work. Limit public author reads to scoped activity and missing profile feeds. A banner can occupy the only row of a hidden Posts feed.
- @v2026.49.0 A deleted comment may lack an ID. Taking the first comment at a matching timestamp can name the wrong person. Require a unique parent and timestamp within the post or keep the placeholder.
- @v2026.49.0 Calling `okio.Buffer` or `ResponseBody.source()` directly from extension code throws `NoClassDefFoundError` / `NoSuchMethodError` because R8 obfuscates Okio in the target APK. Always use `TweakboxNetwork.requestBytes(RequestBody)` and `ResponseBody.byteStream()`.
- @v2026.49.0 `Instant.parse` rejects Reddit's `+0000` (no colon) ISO offsets, silently dropping all `SearchPosts`/`SearchComments` rows. Always parse via `ThreadRecovery.epochSeconds`.
- @v2026.49.0 Overriding the profile search click with a standalone `ProfileActivity` dialog feels non-native; project recovered/archived content directly into Reddit's native Search responses instead.
- @v2026.49.0 Hijacking `CreditBarModerationStatus.Blocked` without suppressing the text label renders the word `"Blocked"` beside the icon; use icon-only rendering (forcing the `showLabel` flag off or drawing the icon directly).

## Verification record

2026-12-16 · Android 10+ arm64 build on the emulator, build `20261216-163240-0UA4hQ`: posts with a post flair (r/The_Donald `fkille`, "HIGH ENERGY") showed Reddit's "Oops" page. Reddit's post query reads post flair through a fragment, so it needs `__typename: "PostFlair"` and the flair kind (`type`, `text` or `richtext`). Found by blanking one reply field at a time: blanking the post flair alone made the page open. With both fields the post opens natively with its flair, body, link, author flair, archived and lock icons and the pinned AutoModerator comment, which also confirms a fresh `PostsByIds` body. Feed flair cards still render. Reddit's own API answered 429 after many rapid reopens during this check; space out device runs.

2026-12-16 · Android 10+ arm64 build `2649001` (the phone's) on the emulator, build `20261216-160610-7jQX8g`; both `2649001` and `2649050` patched with fingerprint validation. All three patches failed on the phone with dev.18 and dev.19: in this build the Feed Options tap handler shares a method with the community post-channel sort code, whose `SortType.BEST` read comes first. The hook now picks the `BEST` read guarded by an item-id comparison and followed by the sort change, and sits after the id constant: Reddit jumps straight to that constant, so the hook placed before it never ran, and taps on the added items did nothing in either build. Reddit reloads only when the sort changes, so a filter tap alternates New's time frame. On `u/chuggingdeemer`, Oldest reloads the feed with the account's oldest posts, checks Oldest instead of New, and turning it off brings back the newest posts. A scan of both patched apps found no other inserted call that Reddit's code can't reach.

2026-12-16 · Emulator, build `20261216-020032-MXcrnN`: r/The_Donald image post `favo60` opens on Reddit's post page with its image, author flair, archived and lock icons, OP badges, real avatars and nested replies several levels deep; comments the archive only has as placeholders show Reddit's own "Comment removed by moderator" (greyed votes) and "Comment deleted by user". Arctic Shift answered many requests with 422 during testing, which left some opens without comments until a retry. `./gradlew -q check` passed with 108 Reddit JVM tests, including 16 `ArchiveMediaTest` and 2 `ArchiveStoreTest`.

2026-12-16 · Emulator `tweakbox-api35`, universal builds `20261216-012744-G5dq4r` and later (uncommitted at the time, on `dev`): r/The_Donald shows native cards with author avatars, flair, preview text, native `ActionCell` and Reddit's own "Locked" indicator; a post opens on Reddit's own post page with Reddit's archived and lock icons beside the timestamp, greyed votes, and the AutoModerator comment rendered from RTJSON (bold, links, rules, italics) with the real avatar, Mod badge and Pinned. Fingerprints validated. `./gradlew -q check` passed. Not yet re-checked because Arctic Shift was answering 422: a post body from a fresh `PostsByIds` (the tested post came from Reddit's on-device cache of an earlier build) and the community header's member count.

2026-12-15 · Live emulator verification (`tweakbox-api35`, `-no-snapshot -feature -Vulkan`, universal build `20261216-005048-5VWc6e`, uncommitted changes on `dev`):
- Verified `r/totalkalesh` (banned unmoderated, 100% NSFW) and `r/the_donald` (banned, `quarantine: true` historical posts): both open natively with SDUI cards (flairs, images, NSFW indicators, `SortCell` bar, native `icon_archive` badges) and zero timeouts after raising `PROFILE_WAIT_MS` to 12 s and running community metadata concurrently.
- Verified `u/montumentalll` (all-hidden profile) and `u/chuggingdeemer` (`VIEWER_BLOCKED` + selectively hidden profile): anonymous retry bypassed `VIEWER_BLOCKED`, native SDUI cards rendered with subreddit icons, flairs, images, and `ActionCell`, and `icon_hide` appeared only on hidden posts/comments with no `"Blocked"` text.
- Verified native `Feed Options` bottom sheet on `u/chuggingdeemer`: renders `Oldest (Archive)` in Sort and `Activity`, `Date`, `Post type` rows with native icons; remaining polish and handoff items listed in `## Open handoff items`.
- JVM unit tests have NOT yet been re-run after the uncommitted card/badge/filter rework (existing assertions checking old text prefixes need updating).

2026-12-15 · Arm64 `20261215-232056-VBibhh` combined all three patches. Fingerprints and APK v2 signature passed. The APK contains the profile click and original search bridges and the chat zoom path. Gradle check and buildAndroid passed with 84 Reddit JVM tests, including arrival order, shared page reads, cursor safety, archive scope, inactive tab paging, and motion samples at 60–165 Hz.

2026-12-15 · `./gradlew -q check buildAndroid` passed with 77 Reddit JVM tests. The tests cover labelled text, ambiguous deletions, excluded records, cursor ownership, defaults and preservation of unmodified HTTP responses. The mock transport never contacts Reddit or Arctic Shift.
