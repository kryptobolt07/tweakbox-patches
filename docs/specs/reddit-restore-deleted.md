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

Use the existing [Extra features](../decisions/0018-reddit-settings-home.md) list and Reddit's own rendered rows. The Android profile destinations at @v2026.49.0 contain Posts, Comments, About and Saved. The profile search button opens a scoped activity view with Posts and Comments only. Keep original Reddit search one tap away. No web overlay, external viewer or new sign-in. The profile and archive switches are independent of [Signed-Out View](reddit-signed-out-view.md).

## Data, protocol & privacy

Only the chosen read operations may change. Filter activity on the device. The separate Reddit search action keeps Reddit’s normal filters and login. Arctic Shift receives item IDs, a queried profile name, opted-in community name and time boundaries over a separate cookie-free client after opt-in. Limit requests to 100 IDs, responses to 4 MiB and calls to 12 seconds. Respect cooldowns. Never infer an author from a neighbouring row. Archive recovery excludes admin removals and legal or age restrictions. No automatic actions on a user's behalf.

# Part B — Implementation

## Target

[Reddit Android](../apps/reddit/README.md) @v2026.49.0, version code 2649050. Experimental, separate universal and arm64 bundles.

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
| `SearchPostsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:5` | `name(name)`, `string("SearchPosts")`; returns `Ljava/lang/String;` |
| `SearchCommentsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:12` | `name(name)`, `string("SearchComments")`; returns `Ljava/lang/String;` |
| `ProfileSearchClickFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/Fingerprints.kt:22` | `class(Lcom/reddit/profile/model/detailspage/handler/OnSearchClickEventHandler$handleEvent$2$1;)`, `name(invokeSuspend)` |

### Hooks & extension bridges (from Kotlin)

| Fingerprint | Source | Extension calls |
|---|---|---|
| `ProfileSearchClickFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/recovery/ProfileSearch.kt:18` | `ProfileActivity.open(Ljava/lang/Object;Landroid/content/Context;Ljava/lang/Object;Ljava/lang/Object;)V` |
<!-- code-ref:end -->

## Sources and ordering

- @v2026.49.0 `UserProfileDetails` reports profile filtering. `SubmittedPostsFeedSdui` may carry a visitor visibility banner. `SubmittedComments` returns comment edges. Preserve live rows and native cursors. When a profile is filtered, supplement it through exact-author `SearchPosts` or `SearchComments`. An empty first page arriving before the header can also trigger this lookup. Read the operation IDs from the target at patch time. General Reddit searches never change identity.
- Profile search is an Android dialog styled with Reddit resources. It starts on Posts. Switching to Comments loads that tab. Each tab shares public pages with the feed and can query Arctic Shift when enabled. Local text filtering covers loaded rows. **Load older** advances the unfinished source with the newest boundary. Native Reddit search remains available separately.
- Keep four recent indexes per session with up to 1,200 items each. Share in-flight requests and retain up to eight recent page responses per index. Use fullnames for identity, including the post or comment prefix. A late native row replaces a public or archive copy. Label hidden results only when there is a filtered empty tab. Archive-only rows do not establish a deletion. Explicit removal metadata supplies the removal label.
- Missing account and closed community headers require a typed unavailable result, a valid ID and matching archived records. These are experimental reconstructions. Their date and contribution counts refer to the retrieved sample. Verify Reddit’s mapping, disabled controls and SDUI title and preview cells on the phone. Community lookups require both archive and community switches. Unknown, age and legal restrictions stay untouched. No general deleted post detail replacement.

## Expectations

- Shared OkHttp integration installs each interceptor once. A separately built archive client skips both. No replay of mutations.
- Compare real reply shapes with the packaged Apollo selections and parser checks for missing profiles and communities. Check read-only controls, archive attribution and cache isolation before release.
- Phone checks follow I01–I13. Use read-only navigation. Inspect only structure logs for normal and unavailable variants, never dump reply contents.

## Dead ends

- @v2026.49.0 Replacing every search with a signed-out read lost normal search identity and did unnecessary work. Limit public author reads to scoped activity and missing profile feeds. A banner can occupy the only row of a hidden Posts feed.

- @v2026.49.0 A deleted comment may lack an ID. Taking the first comment at a matching timestamp can name the wrong person. Require a unique parent and timestamp within the post or keep the placeholder.

## Verification record

2026-12-15 · Arm64 `20261215-232056-VBibhh` combined all three patches. Fingerprints and APK v2 signature passed. The APK contains the profile click and original search bridges and the chat zoom path. Gradle check and buildAndroid passed with 84 Reddit JVM tests, including arrival order, shared page reads, cursor safety, archive scope, inactive tab paging, and motion samples at 60–165 Hz. I01–I13 need live testing. No device attached.

2026-12-15 · `./gradlew -q check buildAndroid` passed with 77 Reddit JVM tests. The tests cover labelled text, ambiguous deletions, excluded records, cursor ownership, defaults and preservation of unmodified HTTP responses. The mock transport never contacts Reddit or Arctic Shift.

Combined builds `20261215-223657-RGRo8k` (arm64), `20261215-223743-dNlh7R` (x86_64) and x86_64 recovery alone `20261215-223716-AJJ9Kc` passed patch validation and APK v2 verification. DEX inspection confirmed the shared client hook, recovery flag and independent signed-out post flag. Phone checks I01–I07 pending. No device attached.
