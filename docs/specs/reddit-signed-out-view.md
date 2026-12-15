# Reddit — Signed-Out View

- **Status:** `in-progress`
- **Updated:** `2026-12-15`
- **Verified:** `2026.49.0`
- **App:** `com.reddit.frontpage`
- **Summary:** Show mature posts the account cannot open by replacing Reddit's withheld reply with the public signed-out one, inside the normal Post Detail screen and limited to that post.
- **Patch(es):** `View posts signed out` (`patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/`)
- **Extension:** `extensions/reddit/src/main/java/app/tweakbox/extension/reddit/`
- **Compatibility:** `COMPATIBILITY_REDDIT`
- **Decisions:** [ADR 0009](../decisions/0009-reddit-screens-as-themed-views.md), [ADR 0013](../decisions/0013-reddit-signed-out-api-path.md)

---

# Part A — Product

## Summary

Reddit answers some signed-in requests for a mature post with "unavailable". When enabled, this feature asks for that post again without the account and gives Reddit the public reply instead. Post Detail loads it as any other post, so its error never appears.

## Behaviour

### When it acts

- **Must:** Act only with *Open mature posts signed out* enabled, the account signed in, and Post Detail open.
- **Must:** Replace a reply only when Reddit withheld the requested post for `UNAVAILABLE_AGE`, `UNVERIFIED_AGE` or `UNAVAILABLE_UNVERIFIED_AGE`, and the public reply contains it.
- **Must not:** Replace `UNDERAGE` or `UNDER_VERIFIED_AGE`, where Reddit has decided that the account belongs to a minor, or any reason unrelated to age.
- **Must:** Keep Reddit's own error when the public view withholds the post too, or the anonymous request fails.
- **Must:** Leave a post the account can open signed in and fully usable. Only its mature banner is hidden. Promoted posts keep the banner.

### While a post is shown signed out

- **Must:** Send later reads of that post with the anonymous token and without `Cookie`, `x-reddit-loid`, `x-reddit-session` and `x-reddit-user-id`. Comment reads count while its screen is in front.
- **Must:** Stop writes to that post and its comments, and joins, follows, blocks and awards from its screen, with *"Signed-out view is read-only"*.
- **Must:** Disable its "Join the conversation" bar: greyed out, no tap, no media buttons, labelled *"Signed-out view is read-only"*. Every other post keeps its bar.
- **Must not:** Change any other request. A batch that names several posts stays signed in.
- **Must:** Show the **"Signed-out view"** pill. It leaves with the screen and returns with it.
- **Must:** Keep the public reply out of the stored feed, until shortly after the screen closes.
- **Must:** Ship as an opt-in patch (`default = false`) pinned to `COMPATIBILITY_REDDIT`.

## Interaction contract

| ID | Action | Expected result | Resets | Keeps | Budget | Check |
|---|---|---|---|---|---|---|
| I01 | Open a withheld mature post (option on) | Post Detail shows the post and comments with the pill. No error frame first | — | Feed scroll and the signed-in account | Reddit's own load plus one request | X2 |
| I02 | Tap reply, vote, join or award on that post | Nothing is sent. A short notice says *"Signed-out view is read-only"* | — | The post as shown | Notice within one frame | X5 |
| I03 | Press Back from that post | The feed returns signed in. The next post opens signed in | Signed-out routing for that post | Feed scroll | Reddit's own Back | X3, X5 |
| I04 | Open a post the account can open | It stays signed in and fully usable, only the mature banner hidden | — | Everything | No extra request | X4 |
| I05 | Turn *Open mature posts signed out* off in Reddit's Settings › Extra features | Withheld posts show Reddit's own error again. No request goes signed out | Saved choice | Every other setting | Applies to the next post opened | X6, X7 |
| I06 | Reopen Extra features after a restart | The toggle shows the saved choice | — | The choice | — | X7 |

## Native integration

| Concern | Decision |
|---|---|
| Entry point | The GraphQL call factory. `SignedOutScope` reads the post id from the operation's printed variables and adds a route header. Navigation is untouched. |
| Reply swap | `SignedOutInterceptor` sits after Reddit's auth and before Cronet. It acts only on routed calls and removes the header. `SignedOutReply` reads the type and reason at the start of the reply. |
| Comments | A withheld comment reply has no reason. It waits up to 3 s for the post's own reply to settle it. Ordinary replies never wait. |
| Lifecycle | Post Detail creation, attach and detach bound the state. A screen that never attaches stops counting after 10 s. |
| Reply bar | `SignedOutSession.replyBarNotice` runs where Reddit builds the bar's state. It sets the disabled flag Reddit uses for promoted posts and the label, matched by post id. |
| Cache | Calls for a signed-out post use `NetworkOnly` and `doNotStore`. `updateCachedLink` is skipped for it. |
| Theming & accessibility | Reddit renders the post. The pill and toggle use Reddit's own Compose components through `RedditComposeView`. The toggle lives in Reddit's Settings › *Extra features*, a row of Reddit's own settings list shared with the chat features. |
| Morphe coexistence | Morphe's 84 Reddit patches do not route Post Detail through anonymous tokens (S7). |

## Data, protocol & privacy

- **Anonymous token (`S4`):** `SignedOutToken` posts to `https://www.reddit.com/auth/v2/oauth/access-token/loid` with Reddit's own `R.string.oauth_client_id` on a separate cookie-free client and keeps the token in memory until a minute before expiry ([ADR 0013](../decisions/0013-reddit-signed-out-api-path.md)).
- **Cost:** One repeated request per withheld reply. A post the account can open costs nothing extra.
- **Isolation:** Signed-in credentials are never sent in place of a missing anonymous token. State lives only in memory.

## Out of scope / later

- Automatic background removal polling and profile Removed tab ([reddit-removal-detection.md](reddit-removal-detection.md), `T-014` — can reuse `SignedOutToken` `S4`).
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
| `OkHttpClientBuildFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:21` | `class(Lokhttp3/OkHttpClient$Builder;)`, `name(build)`; returns `Lokhttp3/OkHttpClient;` |
| `CronetProviderInterceptorFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:29` | `string("CronetProviderInterceptor")`; returns `Ljava/lang/String;` |
| `OkHttpClientFinalizeFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:36` | `call(okhttp3.OkHttpClient$Builder.interceptors)`, `call(java.util.List.removeAll)`, `call(okhttp3.OkHttpClient$Builder.addInterceptor)`; returns `V` |
| `ApolloCreateCallFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:49` | `string("android_trace_seq_network_sample_rate")`, `string("memory-cache-only")`, `string("__REQUEST_TAG_")`; returns `Lcom/apollographql/apollo/a;` |
| `UpdateCachedLinkFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:56` | `op(NEW_INSTANCE)`; returns `Ljava/lang/Object;` |
| `PostDetailPagerInitFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:67` | `class(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;)`, `name(<init>)`; returns `V` |
| `PostDetailPagerAttachFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:75` | `class(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;)`, `string("achievementsNotificationsProxy")`, `literal(0x7f0b010b)`; returns `V` |
| `PostDetailPagerDetachFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:86` | `class(Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;)`, `string("achievementsNotificationsProxy")`; returns `V` |
| `OAuthHeaderHelperFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:97` | `string("Bearer ")`, `string("Authorization")`; returns `Lokhttp3/Request;` |
| `PostDetailMatureInputFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:105` | `call(com.reddit.domain.model.Link.getOver18)`, `field(Lcom/reddit/agegating/domain/model/v2/MatureContentClassification;:MATURE)` |
| `PostDetailScreenArgumentsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:118` | `name(toString)`, `string("PostDetailScreenArguments(analyticsScreenData=")`, `string(", linkKindWithId=")` |
| `CommentComposerUiStateFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:124` | `name(toString)`, `string("CommentComposerElementUiState(isLocked=")`, `string(", promotedComposerDisabled=")` |
| `CommentComposerParamsFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/Fingerprints.kt:130` | `name(toString)`, `string("CommentComposerParams(subredditId=")`, `string(", postId=")` |
| `paramsField` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:226` | `class(Lcom/reddit/comments/elements/composer/CommentComposerElementViewModel;)`, `name(<init>)` |
| `build` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:237` | `call(<init>)` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:273` | — |

### Hooks & extension bridges (from Kotlin)

| Fingerprint | Source | Extension calls |
|---|---|---|
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:78` | `SignedOutSession.installInterceptor(Lokhttp3/OkHttpClient\$Builder;)V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:86` | `SignedOutSession.routeFor(Ljava/lang/Object;)Ljava/lang/String`, `SignedOutSession.withRoute(Ljava/util/Map;Ljava/lang/String;)Ljava/util/Map`, `SignedOutSession.isSignedOutRoute(Ljava/lang/String;)Z` |
| `UpdateCachedLinkFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:118` | `SignedOutSession.skipsCache(Ljava/lang/Object;)Z` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:144` | `SignedOutSession.onScreenAttached(Ljava/lang/Object;Landroid/view/View;)V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:149` | `SignedOutSession.onScreenDetached(Ljava/lang/Object;Landroid/view/View;)V` |
| `match` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:157` | `SignedOutEntry.observeSession(Ljava/lang/Object;)V` |
| `PostDetailMatureInputFingerprint` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:209` | `SignedOutSession.hidesMatureBanner(Ljava/lang/Object;)Z` |
| `build` | `patches/src/main/kotlin/app/tweakbox/patches/reddit/signedout/SignedOutPatch.kt:251` | `SignedOutSession.replyBarNotice(Ljava/lang/Object;)Ljava/lang/String` |
<!-- code-ref:end -->

## Expectations

| ID | Must be true | Level | Evidence | Result |
|---|---|---|---|---|
| X1 | Opt-in (`default = false`) pinned to `COMPATIBILITY_REDDIT` | L1–L2 | `--validate` build `20261213-235111-6bmgRc` | Pass |
| X2 | A withheld mature post opens with its comments and no Oops frame | L3 | `Withheld post` then `Signed-out API` log lines | Pass (`20261214-032701-Tvrp3R`) |
| X3 | Feed, inbox, profile and other posts stay signed in, also right after Back | L3 | No `Signed-out API` line for them | Pending |
| X4 | A mature post the account can open stays signed in, without the banner | L3 | Vote state and reply box present | Pending |
| X5 | Writes on a signed-out post are stopped. Back restores them elsewhere | L3 | `Blocked signed-out write` log line | Pending |
| X6 | A post the public view also withholds keeps Reddit's own error. Option off changes nothing | L3 | Device pass | Pending |
| X7 | Settings › Extra features opens, and the toggle works and persists | L3 | Device pass | Pending |
| X8 | The reply bar is disabled on a signed-out post only, and works again elsewhere | L3 | Device pass | Pending |

## Dead ends

- **Second signed-out Post Detail screen (`@v2026.49.0`)** — Needed a cover, shimmer, timers and request routing by screen. The outgoing screen kept drawing its error for up to 1.3 s. Findings: [journal](../journal/2026-12-13-reddit-signed-out-screen-swap.md).
- **One active-screen flag for all traffic (`@v2026.49.0`)** — Anonymized and blocked unrelated requests, including the next screen's. Decide per operation and post id.
- **Reading a private app field from a bridge (`@v2026.49.0`)** — Patches and validates, then fails with `IllegalAccessError` when it runs. Check the field's access in the patch.
- **Java lambdas as Compose callbacks without a keep rule (`@v2026.49.0`)** — R8 dropped `invoke`, and Settings crashed with `AbstractMethodError`. The rule is in `extensions/proguard-rules.pro`.
- **Signed-in write passthrough (`@v2026.49.0`)** returned `THING_NOT_FOUND` for restricted posts. Keep the feature read-only.
- **Hand-rolled Java `ListView` overlay (`@v2026.49.0`):** Re-implementing post cards, media, markdown, and comment trees in custom views looked non-native and duplicated Reddit's own Post Detail UI. Replaced by launching Reddit's native `PostDetailPagerScreen` with an OkHttp auth-swapping interceptor and `ONLY_NETWORK` cache isolation.
- **Calling `RedditAccessTokenOrchestrator.getLoIdAccessToken` via custom `ContinuationImpl` (`@v2026.49.0`):** Hooking `RedditAccessTokenOrchestrator.<init>` at `lastIndex` hit R8's `p0` reuse (`const/4 p0, 0x1`) causing ART `VerifyError` app-wide; even after fixing the hook and extending `ContinuationImpl`, invoking the orchestrator from a raw Java thread timed out after 15s waiting on coroutine/attestation machinery. Calling Reddit's own `POST https://www.reddit.com/auth/v2/oauth/access-token/loid` directly with `R.string.oauth_client_id` returns a fresh 24-hour `loid` JWT in ~180ms with zero session or coroutine side effects.

## Verification record

- **2026-12-14 (`20261214-033515-6GnRYL`)** — Adds the disabled reply bar. Built together with "Search chat messages". `--validate` passed and the injected code was read back from the patched app. X8 waits for the device pass.
- **2026-12-14 (`20261214-032701-Tvrp3R`)** — First build with the reply swap. `--validate` passed, all 50 app members the extension calls are present and public, and a throwaway check of the scope and reply rules passed. Installed on `emulator-5554`. The user then opened withheld posts and confirmed X2: three opens logged `Withheld post … reply=AGE` followed by the public post and comments.
- **2026-12-13 (`20261213-235111-6bmgRc`)** — The interceptor moved to `OkHttpClient.Builder.build()`, directly before Cronet on every client except the token client, so GraphQL calls are covered too.
