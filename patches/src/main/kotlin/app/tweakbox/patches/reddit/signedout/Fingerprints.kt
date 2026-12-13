package app.tweakbox.patches.reddit.signedout

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.newInstance
import app.morphe.patcher.opcode
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

internal const val SESSION = "Lcom/reddit/session/Session;"
internal const val LINK = "Lcom/reddit/domain/model/Link;"
internal const val LINK_REQUEST_STRATEGY = "Lcom/reddit/link/repository/LinkRepository\$LinkRequestStrategy;"
internal const val POST_DETAIL_PAGER_SCREEN =
    "Lcom/reddit/frontpage/presentation/listing/linkpager/refactor/PostDetailPagerScreen;"
internal const val BASE_SCREEN = "Lcom/reddit/screen/BaseScreen;"
internal const val SCREEN_REFERRER = "Lcom/reddit/analytics/goodvisits/screenreferrer/AnalyticsScreenReferrer;"
internal const val LISTING_TYPE = "Lcom/reddit/listing/common/ListingType;"
internal const val NAVIGATION_SESSION = "Lcom/reddit/domain/model/post/NavigationSession;"
internal const val SCROLL_TARGET = "Lcom/reddit/postdetail/model/PostDetailScrollTarget;"

/** Builds every OkHttpClient across Reddit (Apollo GraphQL, Retrofit REST, and Cronet clients). */
internal object OkHttpClientBuildFingerprint : Fingerprint(
    definingClass = "Lokhttp3/OkHttpClient\$Builder;",
    name = "build",
    parameters = emptyList(),
    returnType = "Lokhttp3/OkHttpClient;",
)

/** Resolves Reddit's main Cronet transport interceptor class (`CronetProviderInterceptor`). */
internal object CronetProviderInterceptorFingerprint : Fingerprint(
    parameters = emptyList(),
    returnType = "Ljava/lang/String;",
    strings = listOf("CronetProviderInterceptor"),
)

/** Resolves Reddit's Matrix Cronet transport interceptor class from the OkHttpClient builder finalizer. */
internal object OkHttpClientFinalizeFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Lokhttp3/OkHttpClient\$Builder;"),
    filters = listOf(
        methodCall(definingClass = "Lokhttp3/OkHttpClient\$Builder;", name = "interceptors"),
        opcode(Opcode.INSTANCE_OF),
        methodCall(definingClass = "Ljava/util/List;", name = "removeAll"),
        methodCall(definingClass = "Lokhttp3/OkHttpClient\$Builder;", name = "addInterceptor"),
    ),
)

/** Central Apollo GraphQL call factory (`ApolloGraphQlCallFactory`) where `FetchPolicy` and `doNotStore` are applied. */
internal object ApolloCreateCallFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Lcom/apollographql/apollo/a;",
    strings = listOf("android_trace_seq_network_sample_rate", "memory-cache-only", "__REQUEST_TAG_"),
)

/** Streams a post by ID according to `LinkRequestStrategy` (`RedditLinkRepository.linkStreamByIdWithStrategy`). */
internal object LinkStreamByIdWithStrategyFingerprint : Fingerprint(
    parameters = listOf(
        "L",
        "Ljava/lang/String;",
        LINK_REQUEST_STRATEGY,
        "L",
        "Ljava/lang/String;",
        "Z",
        "Ljava/lang/String;",
        "Ljava/lang/String;",
        "Z",
    ),
    filters = listOf(
        newInstance("Lcom/reddit/link/impl/data/repository/RedditLinkRepository\$linkStreamByIdWithStrategy\$2;"),
    ),
)

/** Writes a fetched `Link` into the local Room cache (`RedditLinkRepository.updateCachedLink`). */
internal object UpdateCachedLinkFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf(LINK, "Lkotlin/coroutines/jvm/internal/ContinuationImpl;"),
    filters = listOf(
        newInstance("Lcom/reddit/link/impl/data/repository/RedditLinkRepository\$updateCachedLink\$1;"),
        newInstance("Lcom/reddit/link/impl/data/repository/RedditLinkRepository\$updateCachedLink\$2;"),
        opcode(Opcode.NEW_INSTANCE),
    ),
)

/** Native Post Detail screen Bundle constructor (`PostDetailPagerScreen.<init>(Bundle)`). */
internal object PostDetailPagerInitFingerprint : Fingerprint(
    definingClass = POST_DETAIL_PAGER_SCREEN,
    name = "<init>",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)

/** Native Post Detail screen attach callback (`PostDetailPagerScreen.onAttach(View)`). */
internal object PostDetailPagerAttachFingerprint : Fingerprint(
    definingClass = POST_DETAIL_PAGER_SCREEN,
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
    filters = listOf(
        string("achievementsNotificationsProxy"),
        literal(0x7f0b010b),
    ),
)

/** Native Post Detail screen detach callback (`PostDetailPagerScreen.onDetach(View)`). */
internal object PostDetailPagerDetachFingerprint : Fingerprint(
    definingClass = POST_DETAIL_PAGER_SCREEN,
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
    filters = listOf(
        string("achievementsNotificationsProxy"),
        methodCall(parameters = emptyList(), returnType = "V"),
    ),
)

/** Screen attach hook (`BaseScreen.onAttach`) for attaching the Tweakbox Settings button on `UserSettingsScreen`. */
internal object BaseScreenAttachFingerprint : Fingerprint(
    definingClass = BASE_SCREEN,
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
    strings = listOf("onAttach"),
)

/** Screen detach hook (`BaseScreen.onDetach`) for cleaning up the Tweakbox Settings button. */
internal object BaseScreenDetachFingerprint : Fingerprint(
    definingClass = BASE_SCREEN,
    parameters = listOf("Landroid/view/View;"),
    returnType = "V",
    strings = listOf("onDetach"),
)

/** Adds `Authorization: Bearer <token>` from the active `Session` so logged-out state is tracked from startup. */
internal object OAuthHeaderHelperFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf("Lokhttp3/Request;", SESSION, "Z"),
    returnType = "Lokhttp3/Request;",
    strings = listOf("Bearer ", "Authorization"),
)

/** Feed-to-PostDetail navigator that receives the tapped `Link` wrapper before creating `PostDetailPagerScreen`. */
internal object FeedOpenPostDetailFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(
        "Landroid/content/Context;",
        BASE_SCREEN,
        "Ljava/lang/String;",
        LISTING_TYPE,
        "Lcom/reddit/listing/model/sort/LinkSortType;",
        "Lcom/reddit/listing/model/sort/SortTimeFrame;",
        "Ljava/lang/String;",
        "Ljava/lang/String;",
        SCREEN_REFERRER,
        "Lcom/reddit/listing/model/link/LinkListingActionType;",
        NAVIGATION_SESSION,
        SCROLL_TARGET,
        "Ljava/lang/Integer;",
        "L",
        "Z",
        "Ljava/lang/String;",
        "Ljava/lang/Integer;",
        "Z",
        "Z",
        "Lcom/reddit/postdetail/model/PostDetailInitialTab;",
    ),
    filters = listOf(
        methodCall(returnType = LINK),
        newInstance(POST_DETAIL_PAGER_SCREEN),
    ),
)

/** PostDetail navigator factory creating `PostDetailPagerScreen` from a `Link`. */
internal object NavigatorCreatePostDetailFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = POST_DETAIL_PAGER_SCREEN,
    parameters = listOf(
        "L",
        LINK,
        LISTING_TYPE,
        SCREEN_REFERRER,
        "Z",
        NAVIGATION_SESSION,
        "Z",
        SCROLL_TARGET,
        "Z",
        "Ljava/lang/String;",
        "I",
    ),
    filters = listOf(
        newInstance(POST_DETAIL_PAGER_SCREEN),
    ),
)

/** PostDetail navigator pushing `PostDetailPagerScreen` from a `Link` (comments, fullbleed). */
internal object NavigatorPushLinkPostDetailFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "V",
    parameters = listOf(
        "L",
        "Landroid/content/Context;",
        LINK,
        "Ljava/lang/String;",
        NAVIGATION_SESSION,
        "I",
    ),
)

/** Post Detail load-failure handler branch when the post fails with an age/mature `UnavailablePostException`. */
internal object PostDetailLoadFailedAgeFingerprint : Fingerprint(
    definingClass = "Lcom/reddit/postdetail/refactor/events/handlers/PostDetailLoadFailedEventHandler;",
    filters = listOf(
        methodCall(definingClass = "Lcom/reddit/post/common/UnavailablePostException;", name = "getReason"),
        opcode(Opcode.INSTANCE_OF),
        opcode(Opcode.IF_EQZ),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            definingClass = "Lcom/reddit/postdetail/refactor/events/handlers/PostDetailLoadFailedEventHandler;",
            name = "matureContentAdmission",
        ),
    ),
)

/** Compose error screen loading `R.string.post_load_error_message_age` ("This page may contain mature content."). */
internal object PostLoadErrorAgeFingerprint : Fingerprint(
    filters = listOf(
        literal(0x7f131f3a),
    ),
)

/** Emits `MatureContentClassification.MATURE` inside Post Detail when a loaded post is 18+. */
internal object PostDetailMatureInputFingerprint : Fingerprint(
    parameters = emptyList(),
    filters = listOf(
        methodCall(definingClass = LINK, name = "getOver18"),
        fieldAccess(
            opcode = Opcode.SGET_OBJECT,
            definingClass = "Lcom/reddit/agegating/domain/model/v2/MatureContentClassification;",
            name = "MATURE",
        ),
    ),
)

/** Post Detail age-gating delegate that reloads `PostDetailPagerScreen` in-place via `replaceScreen`. */
internal object PostDetailReplaceInPlaceFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(
        fieldAccess(
            opcode = Opcode.SGET_OBJECT,
            definingClass = "Lcom/reddit/agegating/data/AgeRepository\$RoadBlockType;",
            name = "AgeGating",
        ),
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Landroid/os/Bundle;"),
        fieldAccess(opcode = Opcode.IGET_OBJECT, definingClass = POST_DETAIL_PAGER_SCREEN, type = LISTING_TYPE),
        methodCall(definingClass = POST_DETAIL_PAGER_SCREEN, returnType = SCREEN_REFERRER),
        newInstance(POST_DETAIL_PAGER_SCREEN),
        methodCall(definingClass = POST_DETAIL_PAGER_SCREEN, parameters = listOf(SCREEN_REFERRER), returnType = "V"),
        methodCall(parameters = listOf("Landroid/content/Context;", BASE_SCREEN), returnType = "V"),
    ),
)
