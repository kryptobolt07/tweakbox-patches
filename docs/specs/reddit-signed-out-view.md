# Reddit — Signed-Out View

- **Status:** `in-progress`
- **Updated:** `2026-12-13`
- **Verified:** `2026.49.0`
- **App:** `com.reddit.frontpage`
- **Summary:** Open mature posts automatically in Reddit's own native Post Detail screen using a fresh anonymous OAuth token, without leaving your signed-in session and without the client-side mature overlay.
- **Patch(es):** `View posts signed out` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/`)
- **Extension:** `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/`
- **Compatibility:** `COMPATIBILITY_REDDIT`
- **Decisions:** [ADR 0009](../decisions/0009-reddit-screens-as-themed-views.md), [ADR 0013](../decisions/0013-reddit-signed-out-api-path.md)

---

# Part A — Product

## Summary

When enabled, Signed-Out View opens eligible posts in Reddit’s native Post Detail screen with a read-only anonymous session. Back returns to the signed-in screen. The final screen owns the response, including any errors or unavailable content.

## Behaviour

### Entry point

- **Must:** Engage automatically for 18+ non-promoted posts when *Open mature posts signed out* is enabled (feed taps, navigator pushes, and a Post Detail fallback when the post was opened without an up-front `Link`).
- **Must not:** Show a manual **View signed out** item in the three-dot menus; the action-driven entry point was removed on request.
- **Must:** Stay inert for promoted ads, when already signed out / in Anonymous Browsing, and while a signed-out Post Detail screen is already active.

### Native signed-out Post Detail

- **Must:** When a post is opened signed out, push a fresh native `PostDetailPagerScreen` for that post using `LinkRequestStrategy.ONLY_NETWORK` (skipping the signed-in cache).
- **Must:** While that screen is attached, intercept read-only Reddit API requests (`gql-fed.reddit.com` / `oauth.reddit.com`) in Reddit's own OkHttp chain, swap `Authorization: Bearer <anonymousToken>`, and strip signed-in user cookies/identity headers (`Cookie`, `x-reddit-loid`, `x-reddit-session`, `x-reddit-user-id`).
- **Must:** Report `MatureContentClassification` as not mature while signed-out routing is active, so the age-gate overlay/banner never covers the post.
- **Must:** Leave background signed-in traffic (chat, inbox, notifications, auth, telemetry) untouched, and skip `RedditLinkRepository.updateCachedLink` so signed-out responses never overwrite the signed-in feed cache.
- **Must:** Block accidental write mutations (vote, comment, save, hide, report, subscribe, award, block, edit, delete) while viewing signed out and show a brief *"Signed-out view is read-only"* notice.
- **Must:** Show a native-themed **"Signed-out view"** pill so the user knows they are inspecting the public view; Back pops the screen and deactivates signed-out routing.
- **Must:** Ship as an opt-in patch (`default = false`) pinned to `COMPATIBILITY_REDDIT`.

## Native integration

| Concern | Decision |
|---|---|
| Entry point(s) | Automatic: `FeedOpenPostDetail` / navigator push hooks arm signed-out routing for 18+ non-promoted `Link`s, with `Com/reddit/postdetail/refactor/agegating` classification as the fallback `@v2026.49.0` `[note:signed-out-view]`. |
| Native screen & lifecycle | The fallback replaces the attached `PostDetailPagerScreen` in place, carrying over its arguments, listing type and referrer. Attachment controls the badge. Detachment ends the temporary session. |
| Network & cache isolation | `SignedOutInterceptor` installs in Reddit's OkHttp finalizer after auth/header interceptors and before Cronet; `ONLY_NETWORK` is forced and `updateCachedLink` skipped while active. |
| Theming & accessibility | Native Reddit Post Detail screen handles light/dark/AMOLED themes, media, font scaling, and TalkBack; the status pill uses `rdt_ds_color_*` tokens and `icon_incognito`. |
| Morphe coexistence | Morphe's 84 Reddit patches do not add a signed-out post view or route Post Detail through anonymous tokens (S7). |

## Data, protocol & privacy

- **Anonymous token (`S4`):** `POST https://www.reddit.com/auth/v2/oauth/access-token/loid` using Reddit's own `R.string.oauth_client_id` (`Authorization: Basic <base64(clientId:)>`) and `{"scopes":["*","email","pii","adsread","adsedit"]}` on a separate cookie-free `OkHttpClient`, cached in memory until expiry (`expires_in - 60s`) ([ADR 0013](../decisions/0013-reddit-signed-out-api-path.md)).
- **Strict isolation:** Signed-out requests carry only the anonymous `Bearer` token and stripped identity headers; signed-in cookies, tokens, and caches are never touched, and the token plus active-screen state live only in memory.

## Compose rendering @v2026.49.0

`RedditPostDetailViewModel` produces distinct loading, error and loaded states. In `AdaptivePdpScreen`, the full-post error branch passes a reason, an action handler and a modifier into a Compose error layout. The nested message composable resolves `post_load_error_message_age`. Removing its text would leave the rest of the layout. The observed error has no independent Android View to detach.

The loading branch returns from this content function before loaded content renders. No standalone post skeleton was identified in this path or the layout resources. This does not rule out a loader in another host. Calling the error composable outside its composition or skipping its body would not restore the previous loading state.

Keep the existing themed `SignedOutPostSkeleton` during replacement. It draws placeholders in one View and respects disabled animations. A future native integration should first identify the host that owns loading and verify cancellation, Back and terminal errors. Switching this option off must leave ordinary errors intact.

## Out of scope / later

- Automatic background removal polling and profile Removed tab ([reddit-removal-detection.md](reddit-removal-detection.md), `T-014` — can reuse `SignedOutSession.fetchAnonymousToken` `S4`).
- External archive recovery for hard-deleted/purged content ([reddit-restore-deleted.md](reddit-restore-deleted.md), `T-014`).

---

# Part B — Implementation

## Target

| App | Package | APK type | Experimental pin | Device targets |
|---|---|---|---|---|
| Reddit | `com.reddit.frontpage` | APKMirror APKM | `2026.49.0` (2649050), min SDK 32 | Universal input for x86_64, arm64-v8a input for the phone |

## Fingerprints & hooks

<!-- code-ref:start (generated by `npm run docs:index`; do not edit) -->
### Fingerprints (from Kotlin)

| Fingerprint | Source | Anchors |
|---|---|---|
| `OkHttpClientBuildFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:25` | `class(Lokhttp3/OkHttpClient$Builder;)`, `name(build)`; returns `Lokhttp3/OkHttpClient;` |
| `CronetProviderInterceptorFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:33` | `string("CronetProviderInterceptor")`; returns `Ljava/lang/String;` |
| `OkHttpClientFinalizeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:40` | `call(okhttp3.OkHttpClient$Builder.interceptors)`, `call(java.util.List.removeAll)`, `call(okhttp3.OkHttpClient$Builder.addInterceptor)`; returns `V` |
| `ApolloCreateCallFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:53` | `string("android_trace_seq_network_sample_rate")`, `string("memory-cache-only")`, `string("__REQUEST_TAG_")`; returns `Lcom/apollographql/apollo/a;` |
| `LinkStreamByIdWithStrategyFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:60` | — |
| `UpdateCachedLinkFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:78` | `op(NEW_INSTANCE)`; returns `Ljava/lang/Object;` |
| `PostDetailPagerInitFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:89` | `class(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;)`, `name(<init>)`; returns `V` |
| `PostDetailPagerAttachFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:97` | `class(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;)`, `string("achievementsNotificationsProxy")`, `literal(0x7f0b010b)`; returns `V` |
| `PostDetailPagerDetachFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:108` | `class(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;)`, `string("achievementsNotificationsProxy")`; returns `V` |
| `BaseScreenAttachFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:119` | `class(Lcom/reddit/screen/BaseScreen;)`, `string("onAttach")`; returns `V` |
| `BaseScreenDetachFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:127` | `class(Lcom/reddit/screen/BaseScreen;)`, `string("onDetach")`; returns `V` |
| `OAuthHeaderHelperFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:135` | `string("Bearer ")`, `string("Authorization")`; returns `Lokhttp3/Request;` |
| `FeedOpenPostDetailFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:143` | returns `V` |
| `NavigatorCreatePostDetailFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:174` | returns `Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;` |
| `NavigatorPushLinkPostDetailFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:196` | returns `V` |
| `PostDetailLoadFailedAgeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:210` | `class(Lcom/reddit/postdetail/refactor/events/handlers/PostDetailLoadFailedEventHandler;)`, `call(com.reddit.post.common.UnavailablePostException.getReason)`, `field(Lcom/reddit/postdetail/refactor/events/handlers/PostDetailLoadFailedEventHandler;:matureContentAdmission)` |
| `PostLoadErrorAgeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:225` | `literal(0x7f131f3a)` |
| `PostDetailMatureInputFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:232` | `call(com.reddit.domain.model.Link.getOver18)`, `field(Lcom/reddit/agegating/domain/model/v2/MatureContentClassification;:MATURE)` |
| `PostDetailReplaceInPlaceFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:245` | `call(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;)`, `call(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;)`, `field(Lcom/reddit/agegating/data/AgeRepository$RoadBlockType;:AgeGating)`, `field(Landroid/os/Bundle;)`, `field(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;:Lcom/reddit/listing/common/ListingType;)`; returns `V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:309` | — |

### Hooks & extension bridges (from Kotlin)

| Fingerprint | Source | Extension calls |
|---|---|---|
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:71` | `SignedOutSession.installInterceptor(Lokhttp3/OkHttpClient\$Builder;)V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:78` | `SignedOutSession.isActive()Z` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:101` | `SignedOutSession.isActive()Z` |
| `UpdateCachedLinkFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:115` | `SignedOutSession.isActive()Z` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:140` | `SignedOutSession.onScreenAttached(Ljava/lang/Object;Landroid/view/View;)V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:145` | `SignedOutSession.onScreenDetached(Ljava/lang/Object;Landroid/view/View;)V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:186` | `SignedOutSettings.onScreenAttached(Ljava/lang/Object;Landroid/view/View;)V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:190` | `SignedOutSettings.onScreenDetached(Ljava/lang/Object;Landroid/view/View;)V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:196` | `SignedOutEntry.observeSession(Ljava/lang/Object;)V` |
| `FeedOpenPostDetailFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:213` | `SignedOutSession.maybeArmForFeedLink(Landroid/content/Context;Ljava/lang/Object;)Z` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:227` | `SignedOutSession.maybeArmForMatureLink(Landroid/content/Context;Ljava/lang/Object;)Z` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:236` | `SignedOutSession.maybeArmForMatureLink(Landroid/content/Context;Ljava/lang/Object;)Z` |
| `PostDetailMatureInputFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:254` | `SignedOutSession.shouldSuppressMature()Z`, `SignedOutSession.onMatureContentDetectedInPostDetail()V` |
| `PostDetailLoadFailedAgeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:268` | `SignedOutSession.onMatureContentDetectedInPostDetail()V` |
| `PostLoadErrorAgeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:274` | `SignedOutSession.onPostErrorComposed()V` |
<!-- code-ref:end -->

## Expectations

| ID | Must be true | Level | Evidence | Result |
|---|---|---|---|---|
| X1 | Opt-in (`default = false`) pinned to `COMPATIBILITY_REDDIT` | L1–L2 | `--validate` build `20261213-235111-6bmgRc` | Pass |
| X2 | 18+ posts auto-open signed out when enabled; ordinary posts, ads, and already-signed-out sessions unaffected | L3 | `FeedOpenPostDetail`/navigator arm hooks + classification fallback | Pending |
| X3 | Native `PostDetailPagerScreen` routes read-only API calls via anonymous `loid` token with zero cache pollution and no mature overlay | L3 | `SignedOutInterceptor` + `ONLY_NETWORK` + `NOT_MATURE` classification + skipped `updateCachedLink` | Pending |
| X4 | Public, removed, blocked-author, and 18+ posts render natively without client-side login walls | L3 | Native `PostDetailPagerScreen` rendering | Pending |
| X5 | Write mutations blocked; Back restores signed-in session immediately | L3 | Mutation guard + `onDetach` cleanup | Pending |
| X6 | No intermediate Oops frame during a redirect. Back and final errors stay usable after a failed or cancelled transition. | L3 | Check fast and slow loads, immediate Back, and option off | Pending |

## Dead ends

- **Outgoing view overlay (`@v2026.49.0`)** — The user still saw the error with the source covered until detach. The trace confirmed composition before replacement, but could not identify which layer displayed the error.

- **Unconditional cover timeout (`@v2026.49.0`)** — The replacement attached 39 ms after the cover was added. The timer removed the cover at 1,201 ms, 73 ms before the departing screen detached.

- **Posting navigation alone (`@v2026.49.0`)** allowed the outgoing Compose load error to draw before the queued replacement. A worker could also claim the redirect before the UI callback.

- **Signed-in write passthrough (`@v2026.49.0`)** returned `THING_NOT_FOUND` for restricted posts. Keep the feature read-only.
- **Feed-tap arming via `FeedOpenPostDetail` (`@v2026.49.0`):** These hooks did not fire for ordinary taps during testing; the in-Post-Detail classification fallback is what reliably redirects.
- **Hand-rolled Java `ListView` overlay (`@v2026.49.0`):** Re-implementing post cards, media, markdown, and comment trees in custom views looked non-native and duplicated Reddit's own Post Detail UI. Replaced by launching Reddit's native `PostDetailPagerScreen` with an OkHttp auth-swapping interceptor and `ONLY_NETWORK` cache isolation.
- **Calling `RedditAccessTokenOrchestrator.getLoIdAccessToken` via custom `ContinuationImpl` (`@v2026.49.0`):** Hooking `RedditAccessTokenOrchestrator.<init>` at `lastIndex` hit R8's `p0` reuse (`const/4 p0, 0x1`) causing ART `VerifyError` app-wide; even after fixing the hook and extending `ContinuationImpl`, invoking the orchestrator from a raw Java thread timed out after 15s waiting on coroutine/attestation machinery. Calling Reddit's own `POST https://www.reddit.com/auth/v2/oauth/access-token/loid` directly with `R.string.oauth_client_id` returns a fresh 24-hour `loid` JWT in ~180ms with zero session or coroutine side effects.
- **Hooking `TopAppBarOnOverflowMenuClickedEventHandler.handleSelectedAction` (`@v2026.49.0`):** `handleEvent` caches `references` before `setupAndShowActionSheet`, so `handleAction(int referenceId)` never finds appended `ActionItem`s. Hook `handleAction(I)V` directly instead.
- **Inserting feed overflow hook with `addInstruction(arrayListRead.index, ...)` (`@v2026.49.0`):** The `ArrayList` read in `RedditOverflowMenuProvider` is a coroutine resume target; `addInstruction` places the hook before the branch label. Use `replaceInstruction` in place and re-emit `iget-object` immediately after. Also call `Session.isLoggedOut()Z` directly on `Lcom/reddit/session/Session;` (not a superinterface) to avoid `ClassCastException`.

## Verification record

- **2026-12-14** — The user reported the transient error disappeared with the activity overlay before the skeleton change. Clear on detach of either screen, cancellation, or failure. Time out after 1.2 s without attachment or 4 s after attachment if the router stalls. Check the placeholders in light and dark themes.

- **2026-12-14 (`20261214-012245-q5Z8FK`)** — Removed the manual three-dot entry point and the temporary "arm every post" test switch; mature classification is forced to `NOT_MATURE` while signed-out routing is active (built with `--validate`, installed on `emulator-5554`). Comment write passthrough reverted to the read-only guard after the `THING_NOT_FOUND` finding above.
- **2026-12-13 (`20261213-235111-6bmgRc`)** — Moved `SignedOutInterceptor` installation to `OkHttpClient.Builder.build()` (positioned immediately before Cronet on every Reddit OkHttpClient, skipping `TOKEN_HTTP`) so Apollo GraphQL requests are intercepted too; moved **"Signed-out view"** badge onto Activity `android.R.id.content`. Built with `--validate` and installed on `emulator-5554`.
